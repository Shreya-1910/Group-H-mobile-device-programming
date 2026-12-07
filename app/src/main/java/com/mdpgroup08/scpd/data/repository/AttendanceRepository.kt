
package com.mdpgroup08.scpd.data.repository

import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import com.google.firebase.functions.FirebaseFunctions
import com.mdpgroup08.scpd.data.attendance.CheckInCodes
import com.mdpgroup08.scpd.data.attendance.ReviewRules
import com.mdpgroup08.scpd.data.model.Attendance
import com.mdpgroup08.scpd.data.model.AttendanceMethod
import com.mdpgroup08.scpd.data.model.AttendanceStatus
import com.mdpgroup08.scpd.data.model.Event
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

    // R5-S15: use the same Firebase Functions region as the existing backend.
    private val functions = FirebaseFunctions.getInstance("asia-southeast1")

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
        db.collection("users")
            .document(studentId)
            .get()
            .await()
            .getString("name")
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
        checkIns.document(checkInId).update(mapOf(
            "status" to status.name,
            "reason" to reason,
            "nextStep" to nextStep,
            "counter" to counter,
            "decidedBy" to decidedBy,
            "decidedAt" to now
        )).await()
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
            db.collection("audit_logs").document(),
            mapOf(
                "actorId" to organiserId,
                "action" to "CHECK_IN_MARKED_PRESENT",
                "targetId" to Attendance.idFor(event.id, studentId),
                "reason" to reason,
                "timestamp" to now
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
                    db.collection("audit_logs").document(),
                    mapOf(
                        "actorId" to organiserId,
                        "action" to if (approve) "CHECK_IN_APPROVED" else "CHECK_IN_REJECTED",
                        "targetId" to checkInId,
                        "reason" to reason,
                        "timestamp" to now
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

        functions.getHttpsCallable("invalidateAttendance")
            .call(
                mapOf(
                    "eventId" to eventId.trim(),
                    "studentId" to studentId.trim(),
                    "reason" to reason.trim()
                )
            )
            .await()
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
        studentId: String,
        organiserId: String,
        now: Long
    ) {
        db.collection("audit_logs").add(mapOf(
            "actorId" to organiserId,
            "action" to "CHECK_IN_TAMPERED",
            "targetId" to checkInId,
            "studentId" to studentId,
            "reason" to "Signature didn't match: the check-in was changed after it was made",
            "timestamp" to now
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
                    close(err)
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
