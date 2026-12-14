
package com.mdpgroup08.scpd.data.repository

import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import com.google.firebase.auth.FirebaseAuth
import com.mdpgroup08.scpd.data.attendance.CheckInCodes
import com.mdpgroup08.scpd.data.attendance.ReviewRules
import com.mdpgroup08.scpd.data.model.Attendance
import com.mdpgroup08.scpd.data.model.AttendanceMethod
import com.mdpgroup08.scpd.data.model.AttendanceStatus
import com.mdpgroup08.scpd.data.model.Event
import com.mdpgroup08.scpd.data.model.OrganiserFlagAlert
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.tasks.await

/** R4-S18 EX1: someone else already decided this check-in. [decidedBy] is their user id. */
class CheckInAlreadyDecidedException(val decidedBy: String?) :
    Exception("This check-in was already decided.")

/** R4-S18 EX2: approving or rejecting needs a connection. */
class ReviewNeedsConnectionException :
    Exception("You need a connection to approve or reject. Try again when you're online.")

/** A student's registered check-in key: deviceKeys/{studentId}. */
data class DeviceKey(val publicKey: String, val keyId: String, val deviceId: String)

/** Firebase refused access, so this account can't run check-in for the event. */
class CheckInNotAllowedException :
    Exception("You don't have permission to run check-in for this event. Make sure you're signed in as its club.")

/** The event was never opened online, so its secret isn't on this phone. */
class CheckInNotLoadedException :
    Exception("Open this event while online before the event starts, then you can show the code offline.")

/** One Show code ... Hide code period from the session log. */
data class CodeDisplay(
    val id: String,
    val startedAt: Long,
    val endedAt: Long?,
    val firstCounter: Long,
    val lastCounter: Long
)

/**
 * Secure attendance data.
 *
 * Firestore:
 *   eventSecrets/{eventId}
 *   codeDisplays/{auto id}
 *   checkIns/{eventId}_{studentId}
 */
interface AttendanceRepository {

    /** R5-S13: append and observe club attendance flags in shared Firestore. */
    suspend fun flagAttendance(eventId: String, studentId: String, note: String, clubId: String, actorId: String)
    fun observePendingAttendanceFlags(): Flow<List<Attendance>>
    fun observeOrganiserFlagAlerts(): Flow<List<OrganiserFlagAlert>>
    suspend fun decideAttendanceFlag(eventId: String, studentId: String, approve: Boolean, reason: String, adminId: String)

    // ---- Club: codes and session log ----

    suspend fun getOrCreateSecret(eventId: String, clubId: String): String

    fun startDisplay(
        eventId: String,
        clubId: String,
        organiserId: String,
        counter: Long,
        now: Long
    ): String

    fun updateDisplay(displayId: String, lastCounter: Long)

    fun endDisplay(displayId: String, lastCounter: Long, now: Long)

    fun observeDisplays(eventId: String, clubId: String): Flow<List<CodeDisplay>>

    // ---- Club: checking and the live list ----

    fun observeEventCheckIns(eventId: String, clubId: String): Flow<List<Attendance>>

    suspend fun hasConfirmedBooking(eventId: String, studentId: String): Boolean

    suspend fun bookedStudentIds(eventId: String): List<String>

    suspend fun studentName(studentId: String): String

    suspend fun decide(
        checkInId: String,
        status: AttendanceStatus,
        reason: String?,
        nextStep: String?,
        counter: Long?,
        decidedBy: String,
        now: Long
    )

    suspend fun markPresent(
        event: Event,
        studentId: String,
        studentName: String,
        reason: String,
        organiserId: String,
        now: Long
    )

    /**
     * R4-S18: the club approves or rejects a Needs review check-in.
     */
    suspend fun review(
        checkInId: String,
        approve: Boolean,
        reason: String,
        organiserId: String,
        now: Long
    )

    // ---- R5-S15: Admin attendance invalidation ----

    /**
     * Invalidates an attendance record through the trusted backend callable.
     * The backend handles points reversal, notifications, appeals and audit logging.
     */
    suspend fun invalidateAttendance(
        eventId: String,
        studentId: String,
        reason: String
    )

    // ---- Student ----

    fun submitCheckIn(checkIn: Attendance, onRejected: (Exception) -> Unit = {})

    suspend fun uploadCheckIn(checkIn: Attendance)

    fun observeMyCheckIn(eventId: String, studentId: String): Flow<Attendance?>

    fun observeMyCheckIns(studentId: String): Flow<List<Attendance>>

    // ---- Device keys ----

    suspend fun deviceKey(studentId: String): DeviceKey?

    fun registerDeviceKey(studentId: String, key: DeviceKey)

    fun flagTampered(
        checkInId: String,
        eventId: String,
        studentId: String,
        organiserId: String,
        now: Long
    )
}

class FirebaseAttendanceRepository(
    private val db: FirebaseFirestore
) : AttendanceRepository {

    private val secrets = db.collection("eventSecrets")
    private val displays = db.collection("codeDisplays")
    private val checkIns = db.collection("checkIns")

    override suspend fun flagAttendance(eventId: String, studentId: String, note: String, clubId: String, actorId: String) {
        val cleanNote = note.trim()
        require(cleanNote.length in 3..500) { "Add a note of at least 3 characters." }
        val checkInRef = checkIns.document(Attendance.idFor(eventId, studentId))
        val flagId = "${eventId}_$studentId"
        val flagRef = db.collection("attendanceFlags").document(flagId)
        val auditRef = db.collection("audit_logs").document("attendance_flag_$flagId")
        val notificationRef = db.collection("notifications").document("attendance_flag_$flagId")
        val flaggedAt = System.currentTimeMillis()
        val reviewDueAt = fiveWorkingDaysAfter(flaggedAt)
        db.runTransaction { tx ->
            val checkIn = tx.get(checkInRef)
            require(checkIn.exists()) { "Attendance record not found." }
            require(checkIn.getString("clubId") == clubId) { "This attendee is not from your club event." }
            require(checkIn.getString("status") == "VERIFIED") { "Only verified attendance can be flagged." }
            // Do not read the missing deterministic flag ID. Rules authorize its first
            // creation and reject any update to that same ID, preventing duplicate flags.
            tx.set(flagRef, mapOf(
                "eventId" to eventId, "studentId" to studentId, "clubId" to clubId,
                "checkInId" to checkInRef.id, "note" to cleanNote, "status" to "PENDING",
                "createdBy" to actorId, "createdAt" to flaggedAt, "dueAt" to reviewDueAt,
                "serverCreatedAt" to FieldValue.serverTimestamp()
            ))
            tx.set(auditRef, mapOf(
                "actorId" to actorId, "action" to "ATTENDANCE_FLAGGED", "eventId" to eventId,
                "studentId" to studentId, "targetId" to checkInRef.id, "reason" to cleanNote,
                "timestamp" to System.currentTimeMillis(), "serverCreatedAt" to FieldValue.serverTimestamp()
            ))
            tx.set(notificationRef, mapOf(
                "userId" to studentId, "actorId" to actorId, "eventId" to eventId,
                "title" to "Attendance under review", "message" to "Your attendance is under review by the s-CPD admin.",
                "createdAt" to System.currentTimeMillis(), "serverCreatedAt" to FieldValue.serverTimestamp(),
                "read" to false, "target" to "student_points"
            ))
        }.await()
        // Keep the integrity-sensitive flag+audit+notice commit small enough for Rules evaluation.
        // This second transaction is idempotently guarded by the deterministic pending flag.
        db.runTransaction { tx ->
            val checkIn = tx.get(checkInRef)
            val flag = tx.get(flagRef)
            require(flag.getString("status") == "PENDING") { "This attendance flag is no longer pending." }
            if (checkIn.getString("status") == "VERIFIED") tx.update(checkInRef, mapOf(
                "status" to "NEEDS_REVIEW", "reason" to "Under review by s-CPD admin",
                "nextStep" to "Wait for the s-CPD admin to review this attendance flag.",
                "flagNote" to cleanNote, "flaggedBy" to actorId, "flaggedAt" to System.currentTimeMillis()
            )) else require(checkIn.getString("status") == "NEEDS_REVIEW" && checkIn.getString("flagNote") == cleanNote) {
                "Attendance changed before the flag could be applied. Contact the s-CPD office."
            }
        }.await()
        runCatching {
            val pendingFlags = db.collection("attendanceFlags")
                .whereEqualTo("eventId", eventId).whereEqualTo("clubId", clubId).get().await()
                .documents.count { it.getString("status") in listOf("PENDING", "GRANTED", "DENIED") }
            val attendees = checkIns.whereEqualTo("eventId", eventId)
                .whereEqualTo("clubId", clubId).get().await().documents
                .count { it.getString("status") in listOf("VERIFIED", "NEEDS_REVIEW", "REJECTED") }
            if (attendees > 0 && pendingFlags.toDouble() / attendees > 0.20) {
                db.collection("organiserFlagAlerts").document(eventId).set(mapOf(
                    "eventId" to eventId, "studentId" to studentId, "clubId" to clubId, "flaggedCount" to pendingFlags,
                    "attendeeCount" to attendees, "createdBy" to actorId,
                    "createdAt" to System.currentTimeMillis(), "serverCreatedAt" to FieldValue.serverTimestamp()
                )).await()
            }
        }
    }

    override fun observePendingAttendanceFlags(): Flow<List<Attendance>> = callbackFlow {
        val reg = db.collection("attendanceFlags").whereEqualTo("status", "PENDING")
            .addSnapshotListener { snapshot, error ->
                if (error != null) { trySend(emptyList()); close(); return@addSnapshotListener }
                val rows = snapshot?.documents.orEmpty().mapNotNull { doc ->
                    val eventId = doc.getString("eventId") ?: return@mapNotNull null
                    val studentId = doc.getString("studentId") ?: return@mapNotNull null
                    Attendance(
                        id = doc.getString("checkInId").orEmpty(), eventId = eventId,
                        studentId = studentId, clubId = doc.getString("clubId").orEmpty(),
                        studentName = studentId,
                        status = AttendanceStatus.NEEDS_REVIEW, reason = doc.getString("note"),
                        flagNote = doc.getString("note"), flaggedBy = doc.getString("createdBy"),
                        flaggedAt = doc.getLong("createdAt"), reviewDueAt = doc.getLong("dueAt")
                    )
                }
                trySend(rows)
            }
        awaitClose { reg.remove() }
    }

    override fun observeOrganiserFlagAlerts(): Flow<List<OrganiserFlagAlert>> = callbackFlow {
        val reg = db.collection("organiserFlagAlerts").addSnapshotListener { snapshot, error ->
            if (error != null) { trySend(emptyList()); close(); return@addSnapshotListener }
            trySend(snapshot?.documents.orEmpty().map { doc ->
                OrganiserFlagAlert(
                    id = doc.id, eventId = doc.getString("eventId").orEmpty(),
                    clubId = doc.getString("clubId").orEmpty(),
                    flaggedCount = doc.getLong("flaggedCount")?.toInt() ?: 0,
                    attendeeCount = doc.getLong("attendeeCount")?.toInt() ?: 0,
                    createdAt = doc.getLong("createdAt") ?: 0L
                )
            })
        }
        awaitClose { reg.remove() }
    }

    private fun fiveWorkingDaysAfter(start: Long): Long {
        val calendar = java.util.Calendar.getInstance().apply { timeInMillis = start }
        var days = 0
        while (days < 5) {
            calendar.add(java.util.Calendar.DAY_OF_YEAR, 1)
            val day = calendar.get(java.util.Calendar.DAY_OF_WEEK)
            if (day != java.util.Calendar.SATURDAY && day != java.util.Calendar.SUNDAY) days++
        }
        return calendar.timeInMillis
    }

    override suspend fun decideAttendanceFlag(eventId: String, studentId: String, approve: Boolean, reason: String, adminId: String) {
        val cleanReason = reason.trim()
        require(cleanReason.length in 3..500) { "Add a review reason of at least 3 characters." }
        if (!approve) {
            invalidateAttendance(eventId, studentId, cleanReason)
            val flag = db.collection("attendanceFlags").document("${eventId}_$studentId")
            db.runTransaction { tx ->
                val current = tx.get(flag)
                require(current.getString("status") == "PENDING") { "This flag has already been decided." }
                tx.update(flag, mapOf("status" to "DENIED", "decidedBy" to adminId,
                    "decisionReason" to cleanReason, "decidedAt" to System.currentTimeMillis()))
            }.await()
            return
        }
        val checkInRef = checkIns.document(Attendance.idFor(eventId, studentId))
        val flagRef = db.collection("attendanceFlags").document("${eventId}_$studentId")
        val auditRef = db.collection("auditLog").document("attendance_flag_decision_${eventId}_$studentId")
        val notificationRef = db.collection("notifications").document("attendance_flag_decision_${eventId}_$studentId")
        db.runTransaction { tx ->
            val checkIn = tx.get(checkInRef)
            val flag = tx.get(flagRef)
            require(flag.getString("status") == "PENDING" && checkIn.getString("status") == "NEEDS_REVIEW") {
                "This flag has already been decided or the attendance changed."
            }
            tx.update(checkInRef, mapOf("status" to "VERIFIED", "reason" to "Flag reviewed and cleared",
                "nextStep" to null, "decidedBy" to adminId, "decidedAt" to System.currentTimeMillis()))
            tx.update(flagRef, mapOf("status" to "GRANTED", "decidedBy" to adminId,
                "decisionReason" to cleanReason, "decidedAt" to System.currentTimeMillis()))
            tx.set(auditRef, mapOf("actorId" to adminId, "action" to "ATTENDANCE_FLAG_CLEARED",
                "eventId" to eventId, "studentId" to studentId, "targetId" to checkInRef.id,
                "reason" to cleanReason, "timestamp" to System.currentTimeMillis(),
                "serverCreatedAt" to FieldValue.serverTimestamp()))
            tx.set(notificationRef, mapOf("userId" to studentId, "actorId" to adminId, "eventId" to eventId,
                "title" to "Attendance review complete", "message" to "Your attendance was verified after review: $cleanReason",
                "createdAt" to System.currentTimeMillis(), "serverCreatedAt" to FieldValue.serverTimestamp(),
                "read" to false, "target" to "student_points"))
        }.await()
    }


    override suspend fun getOrCreateSecret(eventId: String, clubId: String): String {
        val doc = secrets.document(eventId)

        return try {
            db.runTransaction { t ->
                t.get(doc).getString("secret") ?: CheckInCodes.newSecret().also { secret ->
                    t.set(doc, mapOf(
                        "clubId" to clubId,
                        "secret" to secret,
                        "createdAt" to System.currentTimeMillis()
                    ))
                }
            }.await()
        } catch (e: FirebaseFirestoreException) {
            if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                throw CheckInNotAllowedException()
            }

            if (e.code != FirebaseFirestoreException.Code.UNAVAILABLE) throw e

            try {
                doc.get(Source.CACHE).await().getString("secret")
            } catch (cacheMiss: Exception) {
                null
            } ?: throw CheckInNotLoadedException()
        }
    }

    override fun startDisplay(
        eventId: String,
        clubId: String,
        organiserId: String,
        counter: Long,
        now: Long
    ): String {
        val doc = displays.document()

        doc.set(mapOf(
            "eventId" to eventId,
            "clubId" to clubId,
            "organiserId" to organiserId,
            "startedAt" to now,
            "endedAt" to null,
            "firstCounter" to counter,
            "lastCounter" to counter
        ))

        return doc.id
    }

    override fun updateDisplay(displayId: String, lastCounter: Long) {
        displays.document(displayId).update("lastCounter", lastCounter)
    }

    override fun endDisplay(displayId: String, lastCounter: Long, now: Long) {
        displays.document(displayId).update(
            mapOf("lastCounter" to lastCounter, "endedAt" to now)
        )
    }

    override fun observeDisplays(
        eventId: String,
        clubId: String
    ): Flow<List<CodeDisplay>> = callbackFlow {

        val reg = displays
            .whereEqualTo("eventId", eventId)
            .whereEqualTo("clubId", clubId)
            .addSnapshotListener { snap, err ->

                if (err != null) {
                    trySend(emptyList())
                    close()
                    return@addSnapshotListener
                }

                val list = snap?.documents.orEmpty().mapNotNull { d ->
                    CodeDisplay(
                        id = d.id,
                        startedAt = d.getLong("startedAt") ?: return@mapNotNull null,
                        endedAt = d.getLong("endedAt"),
                        firstCounter = d.getLong("firstCounter") ?: return@mapNotNull null,
                        lastCounter = d.getLong("lastCounter") ?: return@mapNotNull null
                    )
                }.sortedBy { it.startedAt }

                trySend(list)
            }

        awaitClose { reg.remove() }
    }.keepListening()

    override fun observeEventCheckIns(
        eventId: String,
        clubId: String
    ): Flow<List<Attendance>> = callbackFlow {

        val reg = checkIns
            .whereEqualTo("eventId", eventId)
            .whereEqualTo("clubId", clubId)
            .addSnapshotListener { snap, err ->

                if (err != null) {
                    trySend(emptyList())
                    close()
                    return@addSnapshotListener
                }

                trySend(snap?.toObjects(Attendance::class.java).orEmpty())
            }

        awaitClose { reg.remove() }
    }.keepListening()

    override suspend fun hasConfirmedBooking(
        eventId: String,
        studentId: String
    ): Boolean = try {
        db.collection("bookings")
            .document("${eventId}_$studentId")
            .get()
            .await()
            .getString("status") == "CONFIRMED"
    } catch (e: Exception) {
        false
    }

    override suspend fun bookedStudentIds(eventId: String): List<String> = try {
        db.collection("bookings")
            .whereEqualTo("eventId", eventId)
            .whereEqualTo("status", "CONFIRMED")
            .get()
            .await()
            .documents
            .mapNotNull { it.getString("studentId") }
    } catch (e: Exception) {
        emptyList()
    }

    override suspend fun studentName(studentId: String): String = try {
        db.collection("publicProfiles")
            .document(studentId)
            .get()
            .await()
            .getString("displayName")
            .orEmpty()
            .ifBlank { "Student" }
    } catch (e: Exception) {
        "Student"
    }

    override suspend fun decide(
        checkInId: String,
        status: AttendanceStatus,
        reason: String?,
        nextStep: String?,
        counter: Long?,
        decidedBy: String,
        now: Long
    ) {
        val ref = checkIns.document(checkInId)
        val actor = FirebaseAuth.getInstance().currentUser?.uid ?: throw CheckInNotAllowedException()
        db.runTransaction { tx ->
            val current = tx.get(ref)
            if (current.getString("status") != "PENDING") return@runTransaction
            require(current.exists()) { "Attendance record not found." }
            // One audit entry per attempt (R3-S3 retry after a wrong code), so a new attempt
            // never collides with the append-only entry of an earlier rejected one.
            val attempt = current.getLong("submittedAt") ?: 0L
            val auditRef = db.collection("audit_logs").document("checkin_decision_${checkInId}_$attempt")
            tx.update(ref, mapOf(
                "status" to status.name,
                "reason" to reason,
                "nextStep" to nextStep,
                "counter" to counter,
                "decidedBy" to actor,
                "decidedAt" to now
            ))
            tx.set(auditRef, mapOf(
                "actorId" to actor,
                "eventId" to current.getString("eventId").orEmpty(),
                "action" to "CHECK_IN_${status.name}",
                "targetId" to checkInId,
                "reason" to (reason ?: "Check-in verified"),
                "timestamp" to now,
                "serverCreatedAt" to FieldValue.serverTimestamp()
            ))
        }.await()
    }

    override suspend fun markPresent(
        event: Event,
        studentId: String,
        studentName: String,
        reason: String,
        organiserId: String,
        now: Long
    ) {
        val batch = db.batch()

        batch.set(
            checkIns.document(Attendance.idFor(event.id, studentId)),
            mapOf(
                "eventId" to event.id,
                "clubId" to event.clubId,
                "studentId" to studentId,
                "studentName" to studentName,
                "deviceId" to "",
                "method" to AttendanceMethod.MANUAL.name,
                "online" to true,
                "submittedAt" to now,
                "status" to AttendanceStatus.VERIFIED.name,
                "reason" to "Marked present by the organiser",
                "manualReason" to reason,
                "decidedBy" to organiserId,
                "decidedAt" to now
            )
        )

        batch.set(
            db.collection("audit_logs").document("manual_${event.id}_${studentId}"),
            mapOf(
                "actorId" to organiserId,
                "action" to "CHECK_IN_MARKED_PRESENT",
                "eventId" to event.id,
                "targetId" to Attendance.idFor(event.id, studentId),
                "reason" to reason,
                "timestamp" to now,
                "serverCreatedAt" to FieldValue.serverTimestamp()
            )
        )

        batch.commit().await()
    }

    override suspend fun review(
        checkInId: String,
        approve: Boolean,
        reason: String,
        organiserId: String,
        now: Long
    ) {
        val doc = checkIns.document(checkInId)

        try {
            db.runTransaction { t ->
                val snap = t.get(doc)
                val auditRef = db.collection("audit_logs").document("checkin_review_$checkInId")


                if (snap.getString("status") != AttendanceStatus.NEEDS_REVIEW.name) {
                    throw CheckInAlreadyDecidedException(snap.getString("decidedBy"))
                }

                t.update(doc, mapOf(
                    "status" to (
                            if (approve) AttendanceStatus.VERIFIED.name
                            else AttendanceStatus.REJECTED.name
                            ),
                    "reason" to (if (approve) "Approved by the organiser" else reason),
                    "nextStep" to (if (approve) null else ReviewRules.APPEAL_STEP),
                    "decidedBy" to organiserId,
                    "decidedAt" to now
                ))

                t.set(
                    auditRef,
                    mapOf(
                        "actorId" to organiserId,
                        "action" to if (approve) "CHECK_IN_APPROVED" else "CHECK_IN_REJECTED",
                        "eventId" to (snap.getString("eventId") ?: ""),
                        "targetId" to checkInId,
                        "reason" to reason,
                        "timestamp" to now,
                        "serverCreatedAt" to FieldValue.serverTimestamp()
                    )
                )

                null
            }.await()
        } catch (e: Exception) {
            val cause = (e as? CheckInAlreadyDecidedException)
                ?: (e.cause as? CheckInAlreadyDecidedException)

            if (cause != null) throw cause

            val code = (e as? FirebaseFirestoreException)?.code
                ?: (e.cause as? FirebaseFirestoreException)?.code

            if (code == FirebaseFirestoreException.Code.UNAVAILABLE) {
                throw ReviewNeedsConnectionException()
            }

            if (code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                throw CheckInNotAllowedException()
            }

            throw e
        }
    }

    // ---- R5-S15: invalidate attendance and reverse points ----

    override suspend fun invalidateAttendance(
        eventId: String,
        studentId: String,
        reason: String
    ) {
        require(eventId.isNotBlank()) {
            "Event ID is required."
        }

        require(studentId.isNotBlank()) {
            "Student ID is required."
        }

        require(reason.trim().length >= 3) {
            "Enter an invalidation reason of at least 3 characters."
        }

        val actor = FirebaseAuth.getInstance().currentUser?.uid
            ?: throw IllegalStateException("Sign in as an administrator.")
        val cleanEvent = eventId.trim()
        val cleanStudent = studentId.trim()
        val cleanReason = reason.trim()
        val checkInRef = checkIns.document(Attendance.idFor(cleanEvent, cleanStudent))
        val now = System.currentTimeMillis()
        val auditRef = db.collection("auditLog").document("attendance_invalid_${cleanEvent}_$cleanStudent")
        val invalidationNoticeRef = db.collection("notifications").document("attendance_invalid_${cleanEvent}_$cleanStudent")

        // First close the attendance state. Any competing points transaction reads this
        // document, so it retries and observes REJECTED before it can create a new credit.
        db.runTransaction { tx ->
            val checkIn = tx.get(checkInRef)
            require(checkIn.exists()) { "Attendance record not found." }
            val priorInvalidator = checkIn.getString("invalidatedBy")
            if (checkIn.getString("status") == "REJECTED" && priorInvalidator != actor) {
                throw IllegalStateException("This attendance record is already rejected.")
            }
            if (priorInvalidator == actor && checkIn.getString("invalidatedReason") != cleanReason) {
                throw IllegalStateException("This record was already invalidated with a different reason.")
            }
            val appealId = checkIn.getString("appealId")
            val appealRef = appealId?.let { db.collection("appeals").document(it) }
            val appeal = appealRef?.let { tx.get(it) }
            val appealAuditRef = appealId?.let { db.collection("audit_logs").document("appeal_decision_$it") }
            val appealAudit = appealAuditRef?.let { tx.get(it) }
            val audit = tx.get(auditRef)
            if (checkIn.getString("status") != "REJECTED") {
                tx.update(checkInRef, mapOf(
                    "status" to "REJECTED",
                    "reason" to cleanReason,
                    "nextStep" to "This attendance record was invalidated by the s-CPD admin.",
                    "decidedBy" to actor,
                    "decidedAt" to now,
                    "invalidatedBy" to actor,
                    "invalidatedReason" to cleanReason
                ))
            }
            if (appeal?.exists() == true && appeal.getString("status") == "PENDING") {
                tx.update(appealRef!!, mapOf(
                    "status" to "DENIED",
                    "decidedBy" to actor,
                    "decidedAt" to now,
                    "decisionReason" to cleanReason
                ))
                tx.set(db.collection("notifications").document("appeal_$appealId"), mapOf(
                    "userId" to cleanStudent,
                    "actorId" to actor,
                    "eventId" to cleanEvent,
                    "title" to "Appeal declined",
                    "message" to "Your appeal was closed because attendance was invalidated: $cleanReason",
                    "createdAt" to now,
                    "serverCreatedAt" to FieldValue.serverTimestamp(),
                    "read" to false,
                    "target" to "student_points"
                ))
                if (appealAuditRef != null && appealAudit?.exists() != true) tx.set(appealAuditRef, mapOf(
                    "actorId" to actor,
                    "action" to "APPEAL_DENIED",
                    "targetId" to appealId!!,
                    "eventId" to cleanEvent,
                    "studentId" to cleanStudent,
                    "reason" to cleanReason,
                    "timestamp" to now,
                    "serverCreatedAt" to FieldValue.serverTimestamp()
                ))
            }
            if (!audit.exists()) {
                tx.set(auditRef, mapOf(
                    "actorId" to actor,
                    "action" to "ATTENDANCE_INVALIDATED",
                    "targetId" to checkInRef.id,
                    "reason" to cleanReason,
                    "timestamp" to now,
                    "serverCreatedAt" to FieldValue.serverTimestamp()
                ))
            }
        }.await()

        runCatching {
            invalidationNoticeRef.set(mapOf(
                "userId" to cleanStudent, "actorId" to actor, "eventId" to cleanEvent,
                "title" to "Attendance invalidated",
                "message" to "Your attendance was invalidated by the s-CPD admin: $cleanReason",
                "createdAt" to now, "serverCreatedAt" to FieldValue.serverTimestamp(),
                "read" to false, "target" to "student_points"
            )).await()
        }

        val credits = db.collection("pointsEntries")
            .whereEqualTo("eventId", cleanEvent)
            .whereEqualTo("studentId", cleanStudent)
            .whereEqualTo("status", "CREDITED")
            .get().await()
        for (creditDoc in credits.documents) {
            val creditRef = creditDoc.reference
            val reversalRef = db.collection("pointsEntries").document("reversal_${creditDoc.id}")
            val notificationRef = db.collection("notifications").document("reversal_${creditDoc.id}")
            val reversalAuditRef = db.collection("auditLog").document("invalid_reversal_${creditDoc.id}")
            db.runTransaction { tx ->
                val credit = tx.get(creditRef)
                val reversal = tx.get(reversalRef)
                if (!credit.exists() || credit.getString("status") != "CREDITED" || reversal.exists()) {
                    return@runTransaction null
                }
                val title = credit.getString("eventTitle").orEmpty().ifBlank { "Event" }
                val category = credit.getString("category").orEmpty().ifBlank { "Other" }
                val amount = credit.getLong("points")?.toInt() ?: 0
                tx.set(reversalRef, mapOf(
                    "studentId" to cleanStudent,
                    "eventId" to cleanEvent,
                    "eventTitle" to title,
                    "category" to category,
                    "points" to amount,
                    "status" to "REVERSED",
                    "source" to "REVERSAL",
                    "reason" to cleanReason,
                    "createdAt" to now,
                    "serverCreatedAt" to FieldValue.serverTimestamp(),
                    "reversesEntryId" to creditDoc.id,
                    "actorId" to actor
                ))
                tx.set(notificationRef, mapOf(
                    "userId" to cleanStudent,
                    "actorId" to actor,
                    "eventId" to cleanEvent,
                    "title" to "Points reversed",
                    "message" to "$amount points for $title were reversed: $cleanReason",
                    "createdAt" to now,
                    "serverCreatedAt" to FieldValue.serverTimestamp(),
                    "read" to false,
                    "target" to "student_points"
                ))
                tx.set(reversalAuditRef, mapOf(
                    "actorId" to actor,
                    "action" to "POINTS_REVERSED",
                    "targetId" to creditDoc.id,
                    "reason" to cleanReason,
                    "timestamp" to now,
                    "serverCreatedAt" to FieldValue.serverTimestamp()
                ))
                null
            }.await()
        }
    }

    override fun submitCheckIn(
        checkIn: Attendance,
        onRejected: (Exception) -> Unit
    ) {
        checkIns.document(Attendance.idFor(checkIn.eventId, checkIn.studentId))
            .set(checkInFields(checkIn))
            .addOnFailureListener { e ->
                android.util.Log.w("SCPD-CheckIn", "Check-in refused", e)
                onRejected(e)
            }
    }

    override suspend fun uploadCheckIn(checkIn: Attendance) {
        val doc = checkIns.document(Attendance.idFor(checkIn.eventId, checkIn.studentId))

        db.runTransaction { transaction ->
            val existing = transaction.get(doc)
            // R3-S3: a retry after a wrong or expired code replaces the rejected record.
            // A Verified one, a Pending one or a final rejection (appeal instead) is never replaced.
            val retryable = existing.exists() &&
                existing.getString("status") == AttendanceStatus.REJECTED.name &&
                !ReviewRules.isFinalRejection(existing.getString("status"), existing.getString("nextStep"))
            if (!existing.exists() || retryable) {
                transaction.set(doc, checkInFields(checkIn))
            }
            null
        }.await()
    }

    private fun checkInFields(checkIn: Attendance) = mapOf(
        "eventId" to checkIn.eventId,
        "clubId" to checkIn.clubId,
        "studentId" to checkIn.studentId,
        "studentName" to checkIn.studentName,
        "deviceId" to checkIn.deviceId,
        "method" to checkIn.method.name,
        "sixDigits" to checkIn.sixDigits,
        "qrCounter" to checkIn.qrCounter,
        "qrSignature" to checkIn.qrSignature,
        "online" to checkIn.online,
        "submittedAt" to checkIn.submittedAt,
        "serverSubmittedAt" to FieldValue.serverTimestamp(),
        "status" to AttendanceStatus.PENDING.name,
        "reason" to null,
        "nextStep" to null,
        "counter" to null,
        "decidedAt" to null,
        "decidedBy" to null,
        "signature" to checkIn.signature,
        "keyId" to checkIn.keyId,
        "sessionExpiredOver30Days" to checkIn.sessionExpiredOver30Days
    )

    override suspend fun deviceKey(studentId: String): DeviceKey? = try {
        val d = db.collection("deviceKeys").document(studentId).get().await()
        val pk = d.getString("publicKey")

        if (pk.isNullOrBlank()) {
            null
        } else {
            DeviceKey(
                pk,
                d.getString("keyId").orEmpty(),
                d.getString("deviceId").orEmpty()
            )
        }
    } catch (e: Exception) {
        null
    }

    override fun registerDeviceKey(studentId: String, key: DeviceKey) {
        val doc = db.collection("deviceKeys").document(studentId)

        doc.get().addOnSuccessListener { snap ->
            if (!snap.exists()) {
                doc.set(mapOf(
                    "publicKey" to key.publicKey,
                    "keyId" to key.keyId,
                    "deviceId" to key.deviceId,
                    "createdAt" to System.currentTimeMillis()
                )).addOnFailureListener { e ->
                    android.util.Log.w("SCPD-CheckIn", "Key not registered", e)
                }
            }
        }
    }

    override fun flagTampered(
        checkInId: String,
        eventId: String,
        studentId: String,
        organiserId: String,
        now: Long
    ) {
        db.collection("audit_logs").document("tampered_$checkInId").set(mapOf(
            "actorId" to organiserId,
            "action" to "CHECK_IN_TAMPERED",
            "eventId" to eventId,
            "targetId" to checkInId,
            "studentId" to studentId,
            "reason" to "Signature didn't match: the check-in was changed after it was made",
            "timestamp" to now,
            "serverCreatedAt" to FieldValue.serverTimestamp()
        ))
    }

    override fun observeMyCheckIn(
        eventId: String,
        studentId: String
    ): Flow<Attendance?> = callbackFlow {

        val reg = checkIns.document(Attendance.idFor(eventId, studentId))
            .addSnapshotListener { snap, err ->

                if (err != null) {
                    trySend(null)
                    close()
                    return@addSnapshotListener
                }

                trySend(
                    if (snap?.exists() == true) snap.toObject(Attendance::class.java)
                    else null
                )
            }

        awaitClose { reg.remove() }
    }.keepListening()

    override fun observeMyCheckIns(studentId: String): Flow<List<Attendance>> = callbackFlow {

        val reg = checkIns
            .whereEqualTo("studentId", studentId)
            .addSnapshotListener { snap, err ->

                if (err != null) {
                    trySend(emptyList())
                    close()
                    return@addSnapshotListener
                }

                trySend(
                    snap?.toObjects(Attendance::class.java)
                        .orEmpty()
                        .sortedByDescending { it.submittedAt }
                )
            }

        awaitClose { reg.remove() }
    }.keepListening()

    /**
     * If a listener fails, start it again after 3 seconds.
     */
    private fun <T> Flow<T>.keepListening(): Flow<T> = retryWhen { cause, _ ->
        android.util.Log.w("SCPD-CheckIn", "Listener stopped, retrying in 3 s", cause)
        delay(3_000)
        true
    }
}
