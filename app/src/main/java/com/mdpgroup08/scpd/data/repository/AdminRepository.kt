package com.mdpgroup08.scpd.data.repository

import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FieldValue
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

    /** Changes a user's role (R6-S9). */
    suspend fun changeUserRole(
        adminUid: String,
        targetUserId: String,
        newRole: String,
        reason: String,
        verified2Step: Boolean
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

        if (reason.isBlank()) {
            throw IllegalArgumentException("Reason is required for admin actions")
        }

        if (!verified2Step) {
            throw IllegalArgumentException("2-Step admin verification required")
        }

        val adminDoc = firestore.collection("users")
            .document(adminUid)
            .get()
            .await()

        val roleStr = adminDoc.getString("role")

        if (UserRole.fromString(roleStr) != UserRole.ADMIN) {
            writeAuditEntry(
                AuditEntry(
                    actorId = adminUid,
                    action = "UNAUTHORIZED_ADMIN_ACCESS_ATTEMPT",
                    targetId = targetId,
                    reason = "Denied: non-admin attempted action $actionName",
                    verified2Fa = false
                )
            )

            throw UnauthorizedAdminException(
                "Access denied: Admin role required"
            )
        }

        val auditEntry = AuditEntry(
            actorId = adminUid,
            action = actionName,
            targetId = targetId,
            reason = reason,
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
        val docRef = firestore.collection("audit_logs").document()
        docRef.set(mapOf(
            "actorId" to entry.actorId,
            "action" to entry.action,
            "targetId" to entry.targetId,
            "reason" to entry.reason,
            "verified2Fa" to entry.verified2Fa,
            "timestamp" to entry.timestamp,
            "serverCreatedAt" to FieldValue.serverTimestamp()
        )).await()
    }

    override suspend fun runDailyGraduationCheck(): List<User> {
        val currentMillis = System.currentTimeMillis()
        val thirtyDaysInMillis = 30L * 24 * 60 * 60 * 1000

        val snapshot = firestore.collection("users")
            .whereEqualTo("role", UserRole.STUDENT.name)
            .get()
            .await()

        val updatedUsers = mutableListOf<User>()

        for (doc in snapshot.documents) {
            val user = doc.toObject(User::class.java) ?: continue
            val endYear = user.expectedEndYear ?: continue

            val cal = Calendar.getInstance().apply {
                set(Calendar.YEAR, endYear)
                set(Calendar.MONTH, Calendar.DECEMBER)
                set(Calendar.DAY_OF_MONTH, 31)
                set(Calendar.HOUR_OF_DAY, 23)
                set(Calendar.MINUTE, 59)
                set(Calendar.SECOND, 59)
            }

            val endOfYearMillis = cal.timeInMillis

            if (
                user.accountStatus == AccountStatus.ACTIVE.name ||
                user.accountStatus == AccountStatus.FLAGGED.name
            ) {
                if (
                    currentMillis >= endOfYearMillis + thirtyDaysInMillis &&
                    user.accountStatus == AccountStatus.FLAGGED.name
                ) {
                    firestore.collection("users")
                        .document(user.id)
                        .update(
                            mapOf(
                                "accountStatus" to AccountStatus.DEACTIVATED.name,
                                "deactivatedAt" to currentMillis
                            )
                        )
                        .await()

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
                    }

                    updatedUsers.add(
                        user.copy(
                            accountStatus = AccountStatus.DEACTIVATED.name
                        )
                    )

                } else if (
                    currentMillis >= endOfYearMillis &&
                    user.accountStatus != AccountStatus.FLAGGED.name
                ) {
                    val newStatus = if (user.emailBounceCount >= 3) {
                        AccountStatus.FLAGGED.name
                    } else {
                        AccountStatus.FLAGGED.name
                    }

                    firestore.collection("users")
                        .document(user.id)
                        .update("accountStatus", newStatus)
                        .await()

                    updatedUsers.add(
                        user.copy(accountStatus = newStatus)
                    )

                } else if (
                    currentMillis >= endOfYearMillis - thirtyDaysInMillis &&
                    user.accountStatus == AccountStatus.ACTIVE.name
                ) {
                    firestore.collection("users")
                        .document(user.id)
                        .update("accountStatus", AccountStatus.FLAGGED.name)
                        .await()

                    updatedUsers.add(
                        user.copy(accountStatus = AccountStatus.FLAGGED.name)
                    )
                }
            }
        }

        return updatedUsers
    }

    override suspend fun deactivateStudentAccount(
        adminUid: String,
        studentId: String,
        reason: String,
        verified2Step: Boolean
    ) {
        performAdminAction(
            adminUid,
            "DISABLE_ACCOUNT",
            studentId,
            reason,
            verified2Step
        ) {
            firestore.collection("users")
                .document(studentId)
                .update(
                    mapOf(
                        "accountStatus" to AccountStatus.DEACTIVATED.name,
                        "deactivatedAt" to System.currentTimeMillis()
                    )
                )
                .await()

            val now = System.currentTimeMillis()

            val bookingsSnapshot = firestore.collection("bookings")
                .whereEqualTo("studentId", studentId)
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
                            "cancelledAt" to now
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
    }

    override suspend fun updateStudentEndYear(
        adminUid: String,
        studentId: String,
        newEndYear: Int,
        reason: String,
        verified2Step: Boolean
    ) {
        performAdminAction(
            adminUid,
            "UPDATE_END_DATE",
            studentId,
            reason,
            verified2Step
        ) {
            firestore.collection("users")
                .document(studentId)
                .update(
                    mapOf(
                        "expectedEndYear" to newEndYear,
                        "accountStatus" to AccountStatus.ACTIVE.name
                    )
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
        performAdminAction(
            adminUid,
            "RE_ENABLE_ACCOUNT",
            studentId,
            reason,
            verified2Step
        ) {
            firestore.collection("users")
                .document(studentId)
                .update(
                    mapOf(
                        "accountStatus" to AccountStatus.ACTIVE.name,
                        "deactivatedAt" to null
                    )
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
        performAdminAction(
            adminUid,
            "RELEASE_PHONE",
            studentId,
            reason,
            verified2Step
        ) {
            firestore.collection("users")
                .document(studentId)
                .update(
                    mapOf(
                        "publicKey" to null,
                        "deviceId" to null
                    )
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
        performAdminAction(
            adminUid,
            "REPLACE_ORGANISER",
            oldUid,
            reason,
            verified2Step
        ) {
            val trimmedEmail = newEmail.trim().lowercase()

            val oldUserDoc = firestore.collection("users")
                .document(oldUid)
                .get()
                .await()

            val clubId = oldUserDoc.getString("clubId")
                ?: throw IllegalArgumentException(
                    "Old user is not linked to a club"
                )

            val clubName = oldUserDoc.getString("clubName") ?: "Club"

            val newQuery = firestore.collection("users")
                .whereEqualTo("email", trimmedEmail)
                .get()
                .await()

            if (newQuery.isEmpty) {
                throw IllegalArgumentException("New organiser email not found")
            }

            val newUserDoc = newQuery.documents.first()

            firestore.collection("users")
                .document(oldUid)
                .update(
                    mapOf(
                        "clubId" to null,
                        "clubName" to null
                    )
                )
                .await()

            firestore.collection("users")
                .document(newUserDoc.id)
                .update(
                    mapOf(
                        "role" to UserRole.CLUB.name,
                        "clubId" to clubId,
                        "clubName" to clubName
                    )
                )
                .await()
        }
    }

    override fun getFlaggedAccounts(): Flow<List<User>> = callbackFlow {
        val listener = firestore.collection("users")
            .whereIn(
                "accountStatus",
                listOf(
                    AccountStatus.FLAGGED.name,
                    AccountStatus.WAITING_FOR_APPROVAL.name,
                    AccountStatus.DEACTIVATED.name
                )
            )
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    trySend(emptyList())
                    close()
                    return@addSnapshotListener
                }

                val entries = snapshot?.documents
                    ?.mapNotNull { it.toObject(User::class.java) }
                    ?: emptyList()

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
                    trySend(emptyList())
                    close()
                    return@addSnapshotListener
                }

                if (snapshot != null) {
                    logs1 = snapshot.documents.mapNotNull {
                        it.toObject(AuditEntry::class.java)?.copy(id = it.id)
                    }
                    emitCombined()
                }
            }

        val listener2 = firestore.collection("auditLog")
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    trySend(emptyList())
                    close()
                    return@addSnapshotListener
                }

                if (snapshot != null) {
                    logs2 = snapshot.documents.mapNotNull {
                        it.toObject(AuditEntry::class.java)?.copy(id = it.id)
                    }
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
        verified2Step: Boolean
    ) {
        performAdminAction(
            adminUid,
            "CHANGE_ROLE",
            targetUserId,
            reason,
            verified2Step
        ) {
            firestore.collection("users").document(targetUserId)
                .update("role", newRole)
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
                    "id" to newUid,
                    "email" to email.trim().lowercase(),
                    "role" to UserRole.CLUB.name,
                    "clubId" to clubId.trim(),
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
