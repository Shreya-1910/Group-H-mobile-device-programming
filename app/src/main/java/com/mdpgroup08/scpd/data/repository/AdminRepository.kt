package com.mdpgroup08.scpd.data.repository

import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.mdpgroup08.scpd.data.model.AccountStatus
import com.mdpgroup08.scpd.data.model.AuditEntry
import com.mdpgroup08.scpd.data.model.Booking
import com.mdpgroup08.scpd.data.model.BookingStatus
import com.mdpgroup08.scpd.data.model.Event
import com.mdpgroup08.scpd.data.model.User
import com.mdpgroup08.scpd.data.model.UserRole
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import java.util.Calendar

class AuditLogWriteException(message: String) : Exception(message)
class UnauthorizedAdminException(message: String = "Non-admin user access denied") : Exception(message)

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
    suspend fun deactivateStudentAccount(adminUid: String, studentId: String, reason: String, verified2Step: Boolean)

    /** Re-enables a student account (R6-S21). */
    suspend fun reEnableStudentAccount(adminUid: String, studentId: String, reason: String, verified2Step: Boolean)

    /** Extends study end date for resit/extension accounts (R6-S4 EX2). */
    suspend fun updateStudentEndYear(adminUid: String, studentId: String, newEndYear: Int, reason: String, verified2Step: Boolean)

    /** Releases registered phone key for a student (R6-S3/R6-S6). */
    suspend fun releaseStudentPhone(adminUid: String, studentId: String, reason: String, verified2Step: Boolean)

    /** Replaces a club's organiser (R6-S15). */
    suspend fun replaceClubOrganiser(adminUid: String, oldUid: String, newEmail: String, reason: String, verified2Step: Boolean)

    /** Gets list of flagged accounts (R6-S19). */
    fun getFlaggedAccounts(): Flow<List<User>>

    /** Gets list of audit logs (R6-S6, R6-S20). */
    fun getAuditLogs(): Flow<List<AuditEntry>>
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
        // 1. Target & reason required (R6-S6 AC1)
        if (targetId.isBlank()) throw IllegalArgumentException("Target ID is required")
        if (reason.isBlank()) throw IllegalArgumentException("Reason is required for admin actions")
        if (!verified2Step) throw IllegalArgumentException("2-Step admin verification required")

        // 2. Check if adminUid is an ADMIN (R6-S6 EX1)
        val adminDoc = firestore.collection("users").document(adminUid).get().await()
        val roleStr = adminDoc.getString("role")
        if (UserRole.fromString(roleStr) != UserRole.ADMIN) {
            // EX1: Log unauthorized attempt & deny access
            writeAuditEntry(
                AuditEntry(
                    actorId = adminUid,
                    action = "UNAUTHORIZED_ADMIN_ACCESS_ATTEMPT",
                    targetId = targetId,
                    reason = "Denied: non-admin attempted action $actionName",
                    verified2Fa = false
                )
            )
            throw UnauthorizedAdminException("Access denied: Admin role required")
        }

        // 3. Create audit entry
        val auditEntry = AuditEntry(
            actorId = adminUid,
            action = actionName,
            targetId = targetId,
            reason = reason,
            verified2Fa = verified2Step
        )

        // 4. Try writing audit entry first (R6-S6 EX2). If audit log can't be written, action is not carried out.
        try {
            writeAuditEntry(auditEntry)
        } catch (e: Exception) {
            throw AuditLogWriteException("Audit log could not be written. Action cancelled.")
        }

        // 5. Audit log succeeded -> execute admin action
        actionTask()
    }

    private suspend fun writeAuditEntry(entry: AuditEntry) {
        val docRef = firestore.collection("audit_logs").document()
        docRef.set(entry.copy(id = docRef.id)).await()
    }

    override suspend fun runDailyGraduationCheck(): List<User> {
        val currentMillis = System.currentTimeMillis()
        val thirtyDaysInMillis = 30L * 24 * 60 * 60 * 1000
        val snapshot = firestore.collection("users")
            .whereEqualTo("role", UserRole.STUDENT.name)
            .get().await()

        val updatedUsers = mutableListOf<User>()

        for (doc in snapshot.documents) {
            val user = doc.toObject(User::class.java) ?: continue
            val endYear = user.expectedEndYear ?: continue
            
            // Assume expectedEndYear implies End of Year date (Dec 31)
            val cal = Calendar.getInstance().apply {
                set(Calendar.YEAR, endYear)
                set(Calendar.MONTH, Calendar.DECEMBER)
                set(Calendar.DAY_OF_MONTH, 31)
                set(Calendar.HOUR_OF_DAY, 23)
                set(Calendar.MINUTE, 59)
                set(Calendar.SECOND, 59)
            }
            val endOfYearMillis = cal.timeInMillis

            if (user.accountStatus == AccountStatus.ACTIVE.name || user.accountStatus == AccountStatus.FLAGGED.name) {
                if (currentMillis >= endOfYearMillis + thirtyDaysInMillis && user.accountStatus == AccountStatus.FLAGGED.name) {
                    // R6-S18 AC3: Flagged for 30 days -> deactivate
                    firestore.collection("users").document(user.id)
                        .update(mapOf(
                            "accountStatus" to AccountStatus.DEACTIVATED.name,
                            "deactivatedAt" to currentMillis
                        )).await()
                    
                    // Cancel bookings
                    val bookingsSnapshot = firestore.collection("bookings")
                        .whereEqualTo("studentId", user.id)
                        .whereEqualTo("status", BookingStatus.CONFIRMED.name)
                        .get().await()

                    for (bDoc in bookingsSnapshot.documents) {
                        val booking = bDoc.toObject(Booking::class.java) ?: continue
                        firestore.collection("bookings").document(booking.id).update(
                            mapOf("status" to BookingStatus.CANCELLED.name, "cancelledAt" to currentMillis)
                        ).await()
                    }
                    updatedUsers.add(user.copy(accountStatus = AccountStatus.DEACTIVATED.name))

                } else if (currentMillis >= endOfYearMillis && user.accountStatus != AccountStatus.FLAGGED.name) {
                    // R6-S18 AC2: End date passed -> flagged
                    val newStatus = if (user.emailBounceCount >= 3) {
                        AccountStatus.FLAGGED.name // EX1: Email bounces 3 times
                    } else {
                        AccountStatus.FLAGGED.name
                    }
                    firestore.collection("users").document(user.id)
                        .update("accountStatus", newStatus).await()
                    updatedUsers.add(user.copy(accountStatus = newStatus))

                } else if (currentMillis >= endOfYearMillis - thirtyDaysInMillis && user.accountStatus == AccountStatus.ACTIVE.name) {
                    // R6-S18 AC1: Within 30 days -> flagged (ending soon)
                    firestore.collection("users").document(user.id)
                        .update("accountStatus", AccountStatus.FLAGGED.name).await()
                    updatedUsers.add(user.copy(accountStatus = AccountStatus.FLAGGED.name))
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
        performAdminAction(adminUid, "DISABLE_ACCOUNT", studentId, reason, verified2Step) {
            // 1. Deactivate student account
            firestore.collection("users").document(studentId).update(
                mapOf(
                    "accountStatus" to AccountStatus.DEACTIVATED.name,
                    "deactivatedAt" to System.currentTimeMillis()
                )
            ).await()

            // 2. R6-S5 EX2: Future bookings cancelled and places released
            val now = System.currentTimeMillis()
            val bookingsSnapshot = firestore.collection("bookings")
                .whereEqualTo("studentId", studentId)
                .whereEqualTo("status", BookingStatus.CONFIRMED.name)
                .get().await()

            for (bDoc in bookingsSnapshot.documents) {
                val booking = bDoc.toObject(Booking::class.java) ?: continue

                // Cancel booking
                firestore.collection("bookings").document(booking.id).update(
                    mapOf(
                        "status" to BookingStatus.CANCELLED.name,
                        "cancelledAt" to now
                    )
                ).await()

                // Release place on event (decrement bookedCount)
                val eventDoc = firestore.collection("events").document(booking.eventId).get().await()
                val event = eventDoc.toObject(Event::class.java)
                if (event != null && event.bookedCount > 0) {
                    firestore.collection("events").document(booking.eventId)
                        .update("bookedCount", event.bookedCount - 1).await()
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
        performAdminAction(adminUid, "UPDATE_END_DATE", studentId, reason, verified2Step) {
            firestore.collection("users").document(studentId).update(
                mapOf(
                    "expectedEndYear" to newEndYear,
                    "accountStatus" to AccountStatus.ACTIVE.name
                )
            ).await()
        }
    }

    override suspend fun reEnableStudentAccount(
        adminUid: String,
        studentId: String,
        reason: String,
        verified2Step: Boolean
    ) {
        performAdminAction(adminUid, "RE_ENABLE_ACCOUNT", studentId, reason, verified2Step) {
            firestore.collection("users").document(studentId).update(
                mapOf(
                    "accountStatus" to AccountStatus.ACTIVE.name,
                    "deactivatedAt" to null
                )
            ).await()
        }
    }

    override suspend fun releaseStudentPhone(
        adminUid: String,
        studentId: String,
        reason: String,
        verified2Step: Boolean
    ) {
        performAdminAction(adminUid, "RELEASE_PHONE", studentId, reason, verified2Step) {
            firestore.collection("users").document(studentId).update(
                mapOf(
                    "publicKey" to null,
                    "deviceId" to null
                )
            ).await()
        }
    }

    override suspend fun replaceClubOrganiser(
        adminUid: String,
        oldUid: String,
        newEmail: String,
        reason: String,
        verified2Step: Boolean
    ) {
        performAdminAction(adminUid, "REPLACE_ORGANISER", oldUid, reason, verified2Step) {
            val trimmedEmail = newEmail.trim().lowercase()
            
            // 1. Get old user's club info
            val oldUserDoc = firestore.collection("users").document(oldUid).get().await()
            val clubId = oldUserDoc.getString("clubId") 
                ?: throw IllegalArgumentException("Old user is not linked to a club")
            val clubName = oldUserDoc.getString("clubName") ?: "Club"

            // 2. Find new user by email
            val newQuery = firestore.collection("users")
                .whereEqualTo("email", trimmedEmail).get().await()
            if (newQuery.isEmpty) throw IllegalArgumentException("New organiser email not found")
            val newUserDoc = newQuery.documents.first()

            // 3. Update old user (remove access)
            firestore.collection("users").document(oldUid).update(
                mapOf("clubId" to null, "clubName" to null)
            ).await()

            // 4. Update new user (grant access)
            firestore.collection("users").document(newUserDoc.id).update(
                mapOf(
                    "role" to UserRole.CLUB.name,
                    "clubId" to clubId,
                    "clubName" to clubName
                )
            ).await()
        }
    }

    override fun getFlaggedAccounts(): Flow<List<User>> = callbackFlow {
        val listener = firestore.collection("users")
            .whereIn("accountStatus", listOf(AccountStatus.FLAGGED.name, AccountStatus.WAITING_FOR_APPROVAL.name, AccountStatus.DEACTIVATED.name))
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    trySend(emptyList())
                    close()
                    return@addSnapshotListener
                }
                val entries = snapshot?.documents?.mapNotNull { it.toObject(User::class.java) } ?: emptyList()
                trySend(entries)
            }
        awaitClose { listener.remove() }
    }

    override fun getAuditLogs(): Flow<List<AuditEntry>> = callbackFlow {
        var logs1 = emptyList<AuditEntry>()
        var logs2 = emptyList<AuditEntry>()

        fun emitCombined() {
            val combined = (logs1 + logs2)
                .distinctBy { if (it.id.isNotBlank()) it.id else "${it.actorId}_${it.timestamp}_${it.action}" }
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
                    logs1 = snapshot.documents.mapNotNull { it.toObject(AuditEntry::class.java) }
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
                    logs2 = snapshot.documents.mapNotNull { it.toObject(AuditEntry::class.java) }
                    emitCombined()
                }
            }

        awaitClose {
            listener1.remove()
            listener2.remove()
        }
    }
}
