
package com.mdpgroup08.scpd.data.repository

import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import com.mdpgroup08.scpd.data.local.PendingAppealDao
import com.mdpgroup08.scpd.data.local.PendingAppealRecord
import com.mdpgroup08.scpd.data.model.Appeal
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.tasks.await

interface AppealRepository {
    fun observeForStudent(studentId: String): Flow<List<Appeal>>
    fun observePendingForAdmin(): Flow<List<Appeal>>
    suspend fun submit(studentId: String, targetType: String, targetId: String, note: String, online: Boolean): Boolean
    suspend fun syncPending(studentId: String)
    suspend fun decide(appealId: String, grant: Boolean, reason: String)
}

class FirebaseAppealRepository(
    private val db: FirebaseFirestore,
    private val functions: FirebaseFunctions,
    private val dao: PendingAppealDao
) : AppealRepository {

    override fun observeForStudent(studentId: String): Flow<List<Appeal>> = combine(
        observe("studentId", studentId), dao.observePendingFor(studentId)
    ) { remote, local ->
        val queued = local.map {
            Appeal(
                id = it.id,
                studentId = it.studentId,
                targetType = it.targetType,
                targetId = it.targetId,
                reason = it.note,
                createdAt = it.createdAt,
                locallyQueued = true
            )
        }
        (remote + queued).distinctBy { it.id }.sortedByDescending { it.createdAt }
    }

    override fun observePendingForAdmin(): Flow<List<Appeal>> = callbackFlow {
        val registration = db.collection("appeals")
            .whereEqualTo("status", "PENDING")
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    trySend(emptyList())
                    close()
                    return@addSnapshotListener
                }
                trySend(
                    snapshot?.toObjects(Appeal::class.java)
                        .orEmpty()
                        .sortedBy { it.dueAt }
                )
            }
        awaitClose { registration.remove() }
    }

    private fun observe(field: String, value: String): Flow<List<Appeal>> = callbackFlow {
        val registration = db.collection("appeals")
            .whereEqualTo(field, value)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    trySend(emptyList())
                    close()
                    return@addSnapshotListener
                }
                trySend(
                    snapshot?.toObjects(Appeal::class.java)
                        .orEmpty()
                        .sortedByDescending { it.createdAt }
                )
            }
        awaitClose { registration.remove() }
    }

    override suspend fun submit(
        studentId: String,
        targetType: String,
        targetId: String,
        note: String,
        online: Boolean
    ): Boolean {
        require(targetType == "ATTENDANCE" || targetType == "POINTS") {
            "Choose an appealable record."
        }
        require(targetId.isNotBlank() && note.isNotBlank() && note.length <= 500) {
            "Add a note of up to 500 characters."
        }

        if (!online) {
            dao.insert(
                PendingAppealRecord(
                    id = "${targetType}_${targetId}_$studentId",
                    studentId = studentId,
                    targetType = targetType,
                    targetId = targetId,
                    note = note.trim(),
                    createdAt = System.currentTimeMillis()
                )
            )
            return false
        }

        functions.getHttpsCallable("submitAppeal")
            .call(
                mapOf(
                    "targetType" to targetType,
                    "targetId" to targetId,
                    "note" to note.trim()
                )
            )
            .await()

        return true
    }

    override suspend fun syncPending(studentId: String) {
        for (record in dao.pendingFor(studentId)) {
            functions.getHttpsCallable("submitAppeal")
                .call(
                    mapOf(
                        "targetType" to record.targetType,
                        "targetId" to record.targetId,
                        "note" to record.note
                    )
                )
                .await()

            dao.delete(record.id)
        }
    }

    override suspend fun decide(
        appealId: String,
        grant: Boolean,
        reason: String
    ) {
        try {
            functions.getHttpsCallable("resolveAppeal")
                .call(
                    mapOf(
                        "appealId" to appealId,
                        "grant" to grant,
                        "reason" to reason.trim()
                    )
                )
                .await()
        } catch (error: FirebaseFunctionsException) {

            if (error.code == FirebaseFunctionsException.Code.PERMISSION_DENIED) {
                // Report the rejected points-related operation.
                // Do not allow a reporting failure to hide the original error.
                runCatching {
                    functions.getHttpsCallable("reportPointsModificationAttempt")
                        .call(
                            mapOf(
                                "operation" to "RESOLVE_APPEAL",
                                "targetId" to appealId
                            )
                        )
                        .await()
                }
            }

            throw error
        }
    }
}
