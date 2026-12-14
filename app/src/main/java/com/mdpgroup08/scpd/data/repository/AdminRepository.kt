package com.mdpgroup08.scpd.data.repository

import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.mdpgroup08.scpd.data.model.AccountStatus
import com.mdpgroup08.scpd.data.model.Appeal
import com.mdpgroup08.scpd.data.model.AuditEntry
import com.mdpgroup08.scpd.data.model.Booking
import com.mdpgroup08.scpd.data.model.BookingStatus
import com.mdpgroup08.scpd.data.model.Event
import com.mdpgroup08.scpd.data.model.PointsEntry
import com.mdpgroup08.scpd.data.model.PointsHistoryItem
import com.mdpgroup08.scpd.data.model.User
import com.mdpgroup08.scpd.data.model.UserRole
import com.mdpgroup08.scpd.data.model.toAuditEntryObject
import com.mdpgroup08.scpd.data.model.toUserObject
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import java.util.Calendar

class AuditLogWriteException(message: String) : Exception(message)

class UnauthorizedAdminException(
    message: String = "Non-admin user access denied"
) : Exception(message)

interface AdminRepository {

    /** Executes an admin action with 2-step verification and writes an immutable audit entry (R6-S6). */
    suspend fun performAdminAction(
        adminUid: String,
        actionName: String,
        targetId: String,
        reason: String,
        verified2Step: Boolean,
        actionTask: suspend () -> Unit
    )

    /** Runs daily graduation check for student accounts (R6-S5). */
    suspend fun runDailyGraduationCheck(): List<User>

    /** Confirms deactivation of a student account (R6-S5 EX1 & EX2). */
    suspend fun deactivateStudentAccount(
        adminUid: String,
        studentId: String,
        reason: String,
        verified2Step: Boolean
    )

    /** Re-enables a student account (R6-S21). */
    suspend fun reEnableStudentAccount(
        adminUid: String,
        studentId: String,
        reason: String,
        verified2Step: Boolean
    )

    /** Extends study end date for resit/extension accounts (R6-S4 EX2). */
    suspend fun updateStudentEndYear(
        adminUid: String,
        studentId: String,
        newEndYear: Int,
        reason: String,
        verified2Step: Boolean
    )

    /** Releases registered phone key for a student (R6-S3/R6-S6). */
    suspend fun releaseStudentPhone(
        adminUid: String,
        studentId: String,
        reason: String,
        verified2Step: Boolean
    )

    /** Replaces a club's organiser (R6-S15). */
    suspend fun replaceClubOrganiser(
        adminUid: String,
        oldUid: String,
        newEmail: String,
        reason: String,
        verified2Step: Boolean
    )

    /** Changes a user's role (R6-S9). A change to CLUB needs [clubId] (isClub() in the rules). */
    suspend fun changeUserRole(
        adminUid: String,
        targetUserId: String,
        newRole: String,
        reason: String,
        verified2Step: Boolean,
        clubId: String? = null
    )

    /** Creates a new club account using a backend function (R6-S10). */
    suspend fun createClubAccount(
        adminUid: String,
        email: String,
        password: String,
        clubId: String,
        reason: String,
        verified2Step: Boolean
    )

    /** Gets list of flagged accounts (R6-S19). */
    fun getFlaggedAccounts(): Flow<List<User>>

    /** Gets list of audit logs (R6-S6, R6-S20). */
    fun getAuditLogs(): Flow<List<AuditEntry>>

    /** Searches credit, reversal and appeal history by exact student ID or event ID (R5-S16). */
    suspend fun searchPointsHistory(query: String): List<PointsHistoryItem>
}

class FirebaseAdminRepository(
    private val firestore: FirebaseFirestore
) : AdminRepository {

    override suspend fun performAdminAction(
        adminUid: String,
        actionName: String,
        targetId: String,
        reason: String,
        verified2Step: Boolean,
        actionTask: suspend () -> Unit
    ) {
        if (targetId.isBlank()) {
            throw IllegalArgumentException("Target ID is required")
        }

        if (reason.trim().length < 3) {
            throw IllegalArgumentException("Reason is required and must be at least 3 characters.")
        }

        if (!verified2Step) {
            throw IllegalArgumentException("2-Step admin verification required")
        }

        val realAdminUid = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid
            ?: adminUid

        val adminDoc = firestore.collection("users")
            .document(realAdminUid)
            .get()
            .await()

        val roleStr = adminDoc.getString("role")

        if (UserRole.fromString(roleStr) != UserRole.ADMIN) {
            try {
                writeAuditEntry(
                    AuditEntry(
                        actorId = realAdminUid,
                        action = "UNAUTHORIZED_ADMIN_ACCESS_ATTEMPT",
                        targetId = targetId,
                        reason = if (reason.trim().length >= 3) reason.trim() else "Denied: non-admin attempted action $actionName",
                        verified2Fa = false
                    )
                )
            } catch (_: Exception) {}

            throw UnauthorizedAdminException(
                "Access denied: Admin role required"
            )
        }

        val auditEntry = AuditEntry(
            actorId = realAdminUid,
            action = actionName,
            targetId = targetId,
            reason = reason.trim(),
            verified2Fa = verified2Step
        )

        try {
            writeAuditEntry(auditEntry)
        } catch (e: Exception) {
            throw AuditLogWriteException(
                "Audit log could not be written. Action cancelled."
            )
        }

        actionTask()
    }

    private suspend fun writeAuditEntry(entry: AuditEntry) {
        val docRef = firestore.collection("auditLog").document()
        val auditData = mapOf(
            "actorId" to entry.actorId,
            "action" to entry.action,
            "targetId" to entry.targetId,
            "reason" to if (entry.reason.trim().length >= 3) entry.reason.trim() else "Admin action executed",
            "verified2Fa" to entry.verified2Fa,
            "timestamp" to entry.timestamp,
            "serverCreatedAt" to com.google.firebase.firestore.FieldValue.serverTimestamp()
        )
        docRef.set(auditData).await()
    }

    override suspend fun runDailyGraduationCheck(): List<User> {
        val currentMillis = System.currentTimeMillis()
        val currentCal = Calendar.getInstance()
        val currentCalendarYear = currentCal.get(Calendar.YEAR)

        val snapshot = firestore.collection("users").get().await()
        val updatedUsers = mutableListOf<User>()

        for (doc in snapshot.documents) {
            val user = doc.toUserObject() ?: continue
            if (!user.role.equals("STUDENT", ignoreCase = true)) continue

            val oldStatus = user.accountStatus.uppercase()
            val endYear = user.expectedEndYear 
                ?: (user.startYear?.let { s -> (user.degreeLength ?: 3) + s }) 
                ?: currentCalendarYear

            // Calculate target status comparing current state vs expected graduation year / bounce count
            val newStatus = when {
                user.extensionEndDate != null && currentMillis < user.extensionEndDate -> {
                    AccountStatus.ACTIVE.name
                }
                user.emailBounceCount >= 3 && oldStatus == AccountStatus.ACTIVE.name -> {
                    AccountStatus.FLAGGED.name
                }
                endYear < currentCalendarYear && oldStatus == AccountStatus.FLAGGED.name -> {
                    AccountStatus.DEACTIVATED.name
                }
                endYear <= currentCalendarYear && oldStatus == AccountStatus.ACTIVE.name -> {
                    AccountStatus.FLAGGED.name
                }
                else -> oldStatus
            }

            // Compare previous status vs new target status
            if (newStatus != oldStatus) {
                firestore.collection("users")
                    .document(user.id)
                    .update(
                        if (newStatus == AccountStatus.DEACTIVATED.name) {
                            mapOf(
                                "accountStatus" to newStatus,
                                "deactivatedAt" to currentMillis
                            )
                        } else {
                            mapOf("accountStatus" to newStatus)
                        }
                    )
                    .await()

                if (newStatus == AccountStatus.DEACTIVATED.name) {
                    val bookingsSnapshot = firestore.collection("bookings")
                        .whereEqualTo("studentId", user.id)
                        .whereEqualTo("status", BookingStatus.CONFIRMED.name)
                        .get()
                        .await()

                    for (bDoc in bookingsSnapshot.documents) {
                        val booking = bDoc.toObject(Booking::class.java) ?: continue

                        firestore.collection("bookings")
                            .document(booking.id)
                            .update(
                                mapOf(
                                    "status" to BookingStatus.CANCELLED.name,
                                    "cancelledAt" to currentMillis
                                )
                            )
                            .await()

                        val eventDoc = firestore.collection("events")
                            .document(booking.eventId)
                            .get()
                            .await()

                        val event = eventDoc.toObject(Event::class.java)

                        if (event != null && event.bookedCount > 0) {
                            firestore.collection("events")
                                .document(booking.eventId)
                                .update("bookedCount", event.bookedCount - 1)
                                .await()
                        }
                    }
                }

                updatedUsers.add(user.copy(accountStatus = newStatus))
            }
        }

        return updatedUsers
    }

    private suspend fun resolveUserUid(rawTarget: String): String {
        val target = rawTarget.trim()
        if (target.isBlank()) {
            throw IllegalArgumentException("Target ID or email is required")
        }

        // 1. Check if document exists directly by UID
        val directSnap = firestore.collection("users").document(target).get().await()
        if (directSnap.exists()) {
            return target
        }

        // 2. Lookup by email
        val emailQuery = firestore.collection("users")
            .whereEqualTo("email", target)
            .get()
            .await()

        if (!emailQuery.isEmpty) {
            return emailQuery.documents.first().id
        }

        // 3. Lookup by lowercase email
        val lowerEmailQuery = firestore.collection("users")
            .whereEqualTo("email", target.lowercase())
            .get()
            .await()

        if (!lowerEmailQuery.isEmpty) {
            return lowerEmailQuery.documents.first().id
        }

        // 4. Fuzzy fallback: prefix / username match (e.g. "student2" or "student2@test.com" -> "student2@nottingham.edu.my")
        val prefix = if (target.contains("@")) target.substringBefore("@") else target
        if (prefix.length >= 3) {
            val allUsers = firestore.collection("users").get().await()
            val matchedUser = allUsers.documents.firstOrNull { doc ->
                val email = doc.getString("email").orEmpty().lowercase()
                val name = doc.getString("name").orEmpty().lowercase()
                email.startsWith(prefix.lowercase()) ||
                        email.substringBefore("@") == prefix.lowercase() ||
                        name.equals(prefix, ignoreCase = true)
            }
            if (matchedUser != null) {
                return matchedUser.id
            }
        }

        throw IllegalArgumentException("No user account found with ID or email '$target'")
    }

    override suspend fun deactivateStudentAccount(
        adminUid: String,
        studentId: String,
        reason: String,
        verified2Step: Boolean
    ) {
        val resolvedUid = resolveUserUid(studentId)
        performAdminAction(
            adminUid,
            "DISABLE_ACCOUNT",
            resolvedUid,
            reason,
            verified2Step
        ) {
            firestore.collection("users")
                .document(resolvedUid)
                .set(
                    mapOf(
                        "accountStatus" to AccountStatus.DEACTIVATED.name,
                        "deactivatedAt" to System.currentTimeMillis()
                    ),
                    SetOptions.merge()
                )
                .await()

            val now = System.currentTimeMillis()

            val bookingsSnapshot = firestore.collection("bookings")
                .whereEqualTo("studentId", resolvedUid)
                .whereEqualTo("status", BookingStatus.CONFIRMED.name)
                .get()
                .await()

            for (bDoc in bookingsSnapshot.documents) {
                val booking = bDoc.toObject(Booking::class.java) ?: continue

                firestore.collection("bookings")
                    .document(booking.id)
                    .set(
                        mapOf(
                            "status" to BookingStatus.CANCELLED.name,
                            "cancelledAt" to now
                        ),
                        SetOptions.merge()
                    )
                    .await()

                val eventDoc = firestore.collection("events")
                    .document(booking.eventId)
                    .get()
                    .await()

                val event = eventDoc.toObject(Event::class.java)

                if (event != null && event.bookedCount > 0) {
                    firestore.collection("events")
                        .document(booking.eventId)
                        .update("bookedCount", event.bookedCount - 1)
                        .await()
                }
            }
        }
    }

    override suspend fun updateStudentEndYear(
        adminUid: String,
        studentId: String,
        newEndYear: Int,
        reason: String,
        verified2Step: Boolean
    ) {
        val resolvedUid = resolveUserUid(studentId)
        performAdminAction(
            adminUid,
            "UPDATE_END_DATE",
            resolvedUid,
            reason,
            verified2Step
        ) {
            firestore.collection("users")
                .document(resolvedUid)
                .set(
                    mapOf(
                        "expectedEndYear" to newEndYear,
                        "accountStatus" to AccountStatus.ACTIVE.name
                    ),
                    SetOptions.merge()
                )
                .await()
        }
    }

    override suspend fun reEnableStudentAccount(
        adminUid: String,
        studentId: String,
        reason: String,
        verified2Step: Boolean
    ) {
        val resolvedUid = resolveUserUid(studentId)
        performAdminAction(
            adminUid,
            "RE_ENABLE_ACCOUNT",
            resolvedUid,
            reason,
            verified2Step
        ) {
            firestore.collection("users")
                .document(resolvedUid)
                .set(
                    mapOf(
                        "accountStatus" to AccountStatus.ACTIVE.name,
                        "deactivatedAt" to null
                    ),
                    SetOptions.merge()
                )
                .await()
        }
    }

    override suspend fun releaseStudentPhone(
        adminUid: String,
        studentId: String,
        reason: String,
        verified2Step: Boolean
    ) {
        val resolvedUid = resolveUserUid(studentId)
        performAdminAction(
            adminUid,
            "RELEASE_PHONE",
            resolvedUid,
            reason,
            verified2Step
        ) {
            firestore.collection("users")
                .document(resolvedUid)
                .set(
                    mapOf(
                        "publicKey" to null,
                        "deviceId" to null
                    ),
                    SetOptions.merge()
                )
                .await()
        }
    }

    override suspend fun replaceClubOrganiser(
        adminUid: String,
        oldUid: String,
        newEmail: String,
        reason: String,
        verified2Step: Boolean
    ) {
        val resolvedOldUid = resolveUserUid(oldUid)
        val resolvedNewUid = resolveUserUid(newEmail)

        performAdminAction(
            adminUid,
            "REPLACE_ORGANISER",
            resolvedOldUid,
            reason,
            verified2Step
        ) {
            val oldUserDoc = firestore.collection("users")
                .document(resolvedOldUid)
                .get()
                .await()

            val clubId = oldUserDoc.getString("clubId")
                ?: throw IllegalArgumentException("Old user is not linked to a club")

            val clubName = oldUserDoc.getString("clubName") ?: "Club"

            firestore.collection("users")
                .document(resolvedOldUid)
                .set(
                    mapOf(
                        "clubId" to null,
                        "clubName" to null
                    ),
                    SetOptions.merge()
                )
                .await()

            firestore.collection("users")
                .document(resolvedNewUid)
                .set(
                    mapOf(
                        "role" to UserRole.CLUB.name,
                        "clubId" to clubId,
                        "clubName" to clubName
                    ),
                    SetOptions.merge()
                )
                .await()
        }
    }

    override fun getFlaggedAccounts(): Flow<List<User>> = callbackFlow {
        val listener = firestore.collection("users")
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    trySend(emptyList())
                    close()
                    return@addSnapshotListener
                }

                val entries = snapshot?.documents
                    ?.mapNotNull { it.toUserObject() }
                    ?.filter { it.email.isNotBlank() && it.role.equals("STUDENT", ignoreCase = true) }
                    ?.filter { !it.accountStatus.equals(AccountStatus.ACTIVE.name, ignoreCase = true) }
                    ?.sortedWith(
                        compareBy<User> {
                            when (it.accountStatus.uppercase()) {
                                AccountStatus.FLAGGED.name -> 0
                                AccountStatus.WAITING_FOR_APPROVAL.name -> 1
                                AccountStatus.PENDING_VERIFICATION.name -> 2
                                AccountStatus.DEACTIVATED.name -> 3
                                else -> 4
                            }
                        }.thenBy { it.email }
                    ) ?: emptyList()

                trySend(entries)
            }

        awaitClose { listener.remove() }
    }

    /**
     * R5-S16:
     * Retrieves credits, reversals, appeal submissions and appeal decisions
     * for an exact student ID or event ID.
     *
     * The ledger is read-only. No original credit or reversal is modified.
     */
    override suspend fun searchPointsHistory(
        query: String
    ): List<PointsHistoryItem> {
        val searchValue = query.trim()

        require(searchValue.isNotBlank()) {
            "Enter a student ID or event ID."
        }

        val studentPoints = firestore.collection("pointsEntries")
            .whereEqualTo("studentId", searchValue)
            .get()
            .await()
            .toObjects(PointsEntry::class.java)

        val eventPoints = firestore.collection("pointsEntries")
            .whereEqualTo("eventId", searchValue)
            .get()
            .await()
            .toObjects(PointsEntry::class.java)

        val pointEntries = (studentPoints + eventPoints)
            .distinctBy { it.id }

        val history = mutableListOf<PointsHistoryItem>()

        pointEntries.forEach { entry ->
            history.add(
                PointsHistoryItem(
                    id = entry.id,
                    studentId = entry.studentId,
                    eventId = entry.eventId,
                    eventTitle = entry.eventTitle,
                    points = entry.points,
                    type = entry.status,
                    reason = entry.reason,
                    timestamp = entry.serverCreatedAt?.toDate()?.time ?: entry.createdAt,
                    reversesEntryId = entry.reversesEntryId,
                    relatedEntryId = entry.relatedEntryId,
                    actorId = entry.actorId
                )
            )
        }

        val corrections = firestore.collection("pointsCorrections")
            .whereEqualTo("eventId", searchValue)
            .get().await()
        corrections.documents.forEach { doc ->
            history.add(PointsHistoryItem(
                id = doc.id,
                studentId = "",
                eventId = searchValue,
                eventTitle = doc.getString("eventTitle").orEmpty().ifBlank { searchValue },
                points = doc.getLong("newPoints")?.toInt() ?: 0,
                type = "POINTS_CORRECTED",
                reason = "${doc.getLong("previousPoints") ?: "?"} → ${doc.getLong("newPoints") ?: "?"}: ${doc.getString("reason").orEmpty()}",
                timestamp = doc.getTimestamp("serverCreatedAt")?.toDate()?.time
                    ?: doc.getLong("createdAt") ?: 0L,
                relatedEntryId = doc.id,
                actorId = doc.getString("actorId")
            ))
        }

        val studentAppeals = firestore.collection("appeals")
            .whereEqualTo("studentId", searchValue)
            .get()
            .await()
            .toObjects(Appeal::class.java)

        val eventAppeals = firestore.collection("appeals")
            .whereEqualTo("eventId", searchValue)
            .get()
            .await()
            .toObjects(Appeal::class.java)

        val appeals = (studentAppeals + eventAppeals)
            .distinctBy { it.id }

        appeals.forEach { appeal ->
            val eventTitle = appeal.eventTitle.ifBlank {
                appeal.eventId
            }

            history.add(
                PointsHistoryItem(
                    id = "${appeal.id}_submitted",
                    studentId = appeal.studentId,
                    eventId = appeal.eventId,
                    eventTitle = eventTitle,
                    points = appeal.points,
                    type = "APPEAL_SUBMITTED",
                    reason = appeal.reason,
                    timestamp = appeal.createdAt
                )
            )

            appeal.decidedAt?.let { decisionTime ->
                history.add(
                    PointsHistoryItem(
                        id = "${appeal.id}_decision",
                        studentId = appeal.studentId,
                        eventId = appeal.eventId,
                        eventTitle = eventTitle,
                        points = appeal.points,
                        type = "APPEAL_${appeal.status.name}",
                        reason = appeal.decisionReason.orEmpty(),
                        timestamp = decisionTime
                    )
                )
            }
        }

        return history.sortedBy { it.timestamp }
    }

    override fun getAuditLogs(): Flow<List<AuditEntry>> = callbackFlow {
        var logs1 = emptyList<AuditEntry>()
        var logs2 = emptyList<AuditEntry>()

        fun emitCombined() {
            val combined = (logs1 + logs2)
                .filter { it.action.isNotBlank() }
                .distinctBy {
                    if (it.id.isNotBlank()) {
                        it.id
                    } else {
                        "${it.actorId}_${it.timestamp}_${it.action}"
                    }
                }
                .sortedByDescending { it.timestamp }

            trySend(combined)
        }

        val listener1 = firestore.collection("audit_logs")
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    return@addSnapshotListener
                }

                if (snapshot != null) {
                    logs1 = snapshot.documents.mapNotNull { it.toAuditEntryObject() }
                    emitCombined()
                }
            }

        val listener2 = firestore.collection("auditLog")
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    return@addSnapshotListener
                }

                if (snapshot != null) {
                    logs2 = snapshot.documents.mapNotNull { it.toAuditEntryObject() }
                    emitCombined()
                }
            }

        awaitClose {
            listener1.remove()
            listener2.remove()
        }
    }

    override suspend fun changeUserRole(
        adminUid: String,
        targetUserId: String,
        newRole: String,
        reason: String,
        verified2Step: Boolean,
        clubId: String?
    ) {
        val toClub = newRole == UserRole.CLUB.name
        val linkedClubId = clubId?.trim().orEmpty()
        // Without a clubId the rules' isClub() is false and every club action is denied
        require(!toClub || linkedClubId.isNotBlank()) { "Club ID is required when changing a role to CLUB." }
        val resolvedTargetUid = resolveUserUid(targetUserId)
        performAdminAction(
            adminUid,
            "CHANGE_ROLE",
            resolvedTargetUid,
            if (toClub) "${reason.trim()} (clubId: $linkedClubId)" else reason,
            verified2Step
        ) {
            val changes: Map<String, Any> =
                if (toClub) mapOf("role" to newRole, "clubId" to linkedClubId)
                else mapOf("role" to newRole)
            firestore.collection("users").document(resolvedTargetUid)
                .update(changes)
                .await()
        }
    }

    override suspend fun createClubAccount(
        adminUid: String,
        email: String,
        password: String,
        clubId: String,
        reason: String,
        verified2Step: Boolean
    ) {
        performAdminAction(
            adminUid,
            "CREATE_CLUB_ACCOUNT",
            clubId,
            reason,
            verified2Step
        ) {
            val primaryApp = com.google.firebase.FirebaseApp.getInstance()
            val context = primaryApp.applicationContext
            val options = primaryApp.options
            val tempAppName = "ClubApp_${System.currentTimeMillis()}"

            val tempApp = com.google.firebase.FirebaseApp.initializeApp(context, options, tempAppName)
            val tempAuth = com.google.firebase.auth.FirebaseAuth.getInstance(tempApp)

            try {
                val authResult = tempAuth.createUserWithEmailAndPassword(email.trim(), password).await()
                val newUid = authResult.user?.uid ?: throw IllegalStateException("Failed to get UID for new club account")

                val userMap = mapOf(
                    "email" to email.trim().lowercase(),
                    "role" to UserRole.CLUB.name,
                    "clubId" to clubId.trim(),
                    "clubName" to clubId.trim(),
                    "name" to clubId.trim(),
                    "accountStatus" to AccountStatus.ACTIVE.name,
                    "pdpaAccepted" to true,
                    "createdAt" to System.currentTimeMillis()
                )

                firestore.collection("users").document(newUid).set(userMap).await()
            } finally {
                tempApp.delete()
            }
        }
    }
}
