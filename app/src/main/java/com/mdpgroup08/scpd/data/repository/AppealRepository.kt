package com.mdpgroup08.scpd.data.repository

import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.mdpgroup08.scpd.data.local.PendingAppealDao
import com.mdpgroup08.scpd.data.local.PendingAppealRecord
import com.mdpgroup08.scpd.data.model.Appeal
import com.mdpgroup08.scpd.data.model.AppealStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.tasks.await

interface AppealRepository {
    fun observeForStudent(studentId: String): Flow<List<Appeal>>
    fun observePendingForAdmin(): Flow<List<Appeal>>
    suspend fun submit(studentId: String, type: String, targetId: String, note: String, online: Boolean): Boolean
    suspend fun decide(appealId: String, grant: Boolean, reason: String)
    suspend fun syncPending(studentId: String)
}

/** Spark-only appeal workflow. Room is an outbox; accepted appeals live in Firestore. */
class FirebaseAppealRepository(
    private val db: FirebaseFirestore,
    private val pending: PendingAppealDao
) : AppealRepository {
    private val auth get() = FirebaseAuth.getInstance()
    private val appeals get() = db.collection("appeals")

    override fun observeForStudent(studentId: String): Flow<List<Appeal>> = observe("studentId", studentId)
    override fun observePendingForAdmin(): Flow<List<Appeal>> = callbackFlow {
        val registration = appeals.whereEqualTo("status", "PENDING").addSnapshotListener { snap, error ->
            if (error != null) { trySend(emptyList()); close() } else trySend(snap?.documents.orEmpty().mapNotNull { it.toObject(Appeal::class.java)?.copy(id = it.id) })
        }
        awaitClose { registration.remove() }
    }

    private fun observe(field: String, value: String): Flow<List<Appeal>> = callbackFlow {
        val registration = appeals.whereEqualTo(field, value).addSnapshotListener { snap, error ->
            if (error != null) { trySend(emptyList()); close() } else trySend(snap?.documents.orEmpty().mapNotNull { it.toObject(Appeal::class.java)?.copy(id = it.id) })
        }
        awaitClose { registration.remove() }
    }

    override suspend fun submit(studentId: String, type: String, targetId: String, note: String, online: Boolean): Boolean {
        require(auth.currentUser?.uid == studentId) { "Sign in as the student who owns this record." }
        require(type in listOf("ATTENDANCE", "POINTS") && note.isNotBlank() && note.length <= 500)
        if (!online) {
            val id = "${type}_${targetId}_$studentId"
            pending.insert(PendingAppealRecord(id, studentId, type, targetId, note.trim(), System.currentTimeMillis()))
            return false
        }
        submitOnline(studentId, type, targetId, note.trim())
        return true
    }

    private suspend fun submitOnline(studentId: String, type: String, targetId: String, note: String) {
        val id = "${type}_${targetId}_$studentId"
        val appealRef = appeals.document(id)
        val targetRef = if (type == "ATTENDANCE") db.collection("checkIns").document(targetId) else db.collection("pointsEntries").document(targetId)
        db.runTransaction { tx ->
            val target = tx.get(targetRef)
            require(target.exists()) { "Appeal target no longer exists." }
            val eventId = target.getString("eventId").orEmpty()
            require(eventId.isNotBlank()) { "Appeal target has no event reference." }
            val eventRef = db.collection("events").document(eventId)
            val event = tx.get(eventRef)
            val status = if (type == "ATTENDANCE") target.getString("status") else target.getString("status")
            require(if (type == "ATTENDANCE") status == "REJECTED" else status == "REVERSED") { "This record is not eligible for appeal." }
            val created = System.currentTimeMillis()
            val data = mapOf(
                "studentId" to studentId, "targetType" to type, "targetId" to targetId,
                "reason" to note, "status" to "PENDING", "createdAt" to created,
                "serverCreatedAt" to FieldValue.serverTimestamp(), "dueAt" to workingDeadline(created),
                "eventId" to eventId, "eventTitle" to (event.getString("title") ?: "Event"),
                "points" to (target.getLong("points")?.toInt() ?: 0)
            )
            tx.set(appealRef, data)
            if (type == "ATTENDANCE") tx.update(targetRef, mapOf("status" to "NEEDS_REVIEW", "reason" to "Appeal pending", "nextStep" to "Await the administrator's decision", "appealId" to id))
            tx.set(db.collection("audit_logs").document("appeal_submitted_$id"), mapOf(
                "action" to "APPEAL_SUBMITTED", "targetId" to id, "studentId" to studentId,
                "eventId" to eventId, "reason" to note, "actorId" to studentId,
                "serverCreatedAt" to FieldValue.serverTimestamp()
            ))
            null
        }.await()
    }

    override suspend fun decide(appealId: String, grant: Boolean, reason: String) {
        require(auth.currentUser != null) { "Sign in as an administrator." }
        require(reason.trim().length >= 3 && reason.length <= 500)
        val appealRef = appeals.document(appealId)
        db.runTransaction { tx ->
            val appeal = tx.get(appealRef)
            require(appeal.getString("status") == "PENDING") { "Appeal is no longer pending." }
            val type = appeal.getString("targetType").orEmpty()
            val targetId = appeal.getString("targetId").orEmpty()
            val studentId = appeal.getString("studentId").orEmpty()
            val eventId = appeal.getString("eventId").orEmpty()
            val targetRef = if (type == "ATTENDANCE") db.collection("checkIns").document(targetId) else db.collection("pointsEntries").document(targetId)
            val target = tx.get(targetRef)
            val eventRef = db.collection("events").document(eventId)
            val event = tx.get(eventRef)
            val appealCreditRef = db.collection("pointsEntries").document(
                if (type == "ATTENDANCE") "${eventId}_$studentId" else "appeal_$appealId"
            )
            val adminId = auth.currentUser!!.uid
            tx.update(appealRef, mapOf("status" to if (grant) "GRANTED" else "DENIED", "decidedBy" to adminId,
                "decidedAt" to System.currentTimeMillis(), "decisionReason" to reason.trim()))
            if (type == "ATTENDANCE") tx.update(targetRef, mapOf("status" to if (grant) "VERIFIED" else "REJECTED", "decidedBy" to adminId,
                "decidedAt" to System.currentTimeMillis(), "reason" to reason.trim(), "nextStep" to if (grant) "Attendance approved" else "Contact the event club"))
            val eventEndedApproved = event.getString("status") == "APPROVED"
                && (event.getLong("endTime") ?: Long.MAX_VALUE) <= System.currentTimeMillis()
            val creditPoints = if (type == "POINTS") target.getLong("points")?.toInt() ?: appeal.getLong("points")?.toInt() ?: 0
                else event.getLong("approvedPoints")?.toInt() ?: 0
            require(!grant || event.getString("status") == "APPROVED") { "Only approved events can receive credits." }
            val shouldCreditNow = grant && creditPoints in 1..10 &&
                (type == "POINTS" || eventEndedApproved)
            if (shouldCreditNow) {
                tx.set(appealCreditRef, mapOf(
                    "studentId" to studentId, "eventId" to eventId, "eventTitle" to appeal.getString("eventTitle"),
                    "category" to (event.getString("category")?.ifBlank { "Other" } ?: "Other"), "points" to creditPoints,
                    "status" to "CREDITED", "source" to "APPEAL", "appealId" to appealId,
                    "reason" to reason.trim(), "createdAt" to System.currentTimeMillis(),
                    "serverCreatedAt" to FieldValue.serverTimestamp(), "actorId" to adminId
                ))
            }
            tx.set(db.collection("audit_logs").document("appeal_decision_$appealId"), mapOf(
                "action" to if (grant) "APPEAL_GRANTED" else "APPEAL_DENIED", "targetId" to appealId,
                "eventId" to eventId, "studentId" to studentId, "reason" to reason.trim(),
                "actorId" to adminId, "serverCreatedAt" to FieldValue.serverTimestamp()))
            tx.set(db.collection("notifications").document("appeal_$appealId"), mapOf(
                "userId" to studentId, "actorId" to adminId, "eventId" to eventId,
                "title" to "Appeal decision", "message" to (if (grant) "Appeal accepted. " else "Appeal declined. ") + reason.trim(),
                "createdAt" to System.currentTimeMillis(), "target" to "student_points",
                "read" to false, "serverCreatedAt" to FieldValue.serverTimestamp()))
            null
        }.await()
    }

    override suspend fun syncPending(studentId: String) {
        for (record in pending.pendingFor(studentId)) {
            try { submitOnline(record.studentId, record.targetType, record.targetId, record.note); pending.delete(record.id) }
            catch (e: Exception) { if (appeals.document(record.id).get().await().exists()) pending.delete(record.id) else throw e }
        }
    }

    private fun workingDeadline(start: Long): Long {
        val calendar = java.util.Calendar.getInstance().apply { timeInMillis = start }
        var weekdays = 0
        while (weekdays < 5) {
            calendar.add(java.util.Calendar.DAY_OF_YEAR, 1)
            val day = calendar.get(java.util.Calendar.DAY_OF_WEEK)
            if (day != java.util.Calendar.SATURDAY && day != java.util.Calendar.SUNDAY) weekdays++
        }
        return calendar.timeInMillis
    }
}
