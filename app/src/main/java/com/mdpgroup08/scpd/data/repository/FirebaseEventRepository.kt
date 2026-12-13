
package com.mdpgroup08.scpd.data.repository

import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.FieldPath
import com.google.firebase.functions.FirebaseFunctions
import com.mdpgroup08.scpd.data.model.AuditEntry
import com.mdpgroup08.scpd.data.model.Event
import com.mdpgroup08.scpd.data.model.EventStatus
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class FirebaseEventRepository(
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance(),
    private val functions: FirebaseFunctions =
        FirebaseFunctions.getInstance("asia-southeast1")
) : EventRepository {

    private val events = db.collection("events")
    private val auditLog = db.collection("auditLog")

    private fun Query.snapshotFlow(): Flow<List<Event>> = callbackFlow {
        val reg = addSnapshotListener { snap, err ->
            if (err != null) {
                trySend(emptyList())
                close()
                return@addSnapshotListener
            }
            trySend(snap?.toObjects(Event::class.java).orEmpty())
        }
        awaitClose { reg.remove() }
    }

    override fun getApprovedUpcomingEvents(): Flow<List<Event>> =
        events.whereEqualTo("status", EventStatus.APPROVED.name)
            .snapshotFlow()
            .map { list ->
                val now = System.currentTimeMillis()
                list.filter { it.startTime >= now }.sortedBy { it.startTime }
            }

    override fun getEvent(id: String): Flow<Event?> = callbackFlow {
        val reg = events.document(id).addSnapshotListener { snap, err ->
            if (err != null) {
                trySend(null)
                close()
                return@addSnapshotListener
            }
            trySend(snap?.toObject(Event::class.java))
        }
        awaitClose { reg.remove() }
    }

    override fun getClubEvents(clubId: String): Flow<List<Event>> =
        events.whereEqualTo("clubId", clubId)
            .snapshotFlow()
            .map { list -> list.sortedByDescending { it.startTime } }

    override fun getPendingEvents(): Flow<List<Event>> =
        events.whereEqualTo("status", EventStatus.PENDING.name)
            .snapshotFlow()
            .map { list -> list.sortedBy { it.submittedAt ?: it.createdAt } }

    override fun newId(): String = events.document().id

    override suspend fun saveDraft(event: Event): String =
        write(event.copy(status = EventStatus.DRAFT, submittedAt = null))

    override suspend fun submit(event: Event): String =
        write(event.copy(status = EventStatus.PENDING, submittedAt = System.currentTimeMillis()))

    override suspend fun approve(
        eventId: String,
        approvedPoints: Int,
        note: String,
        adminId: String
    ) {
        decide(
            eventId,
            adminId,
            "EVENT_APPROVED",
            note,
            mapOf(
                "status" to EventStatus.APPROVED.name,
                "approvedPoints" to approvedPoints
            )
        )
    }

    override suspend fun reject(
        eventId: String,
        reason: String,
        adminId: String
    ) {
        decide(
            eventId,
            adminId,
            "EVENT_REJECTED",
            reason,
            mapOf(
                "status" to EventStatus.REJECTED.name,
                "rejectionReason" to reason
            )
        )
    }

    /**
     * R5-S14: Correct points for an already-approved event.
     * The callable verifies admin permissions, event status, start time,
     * requested points limit, and writes the audit entry.
     */
    override suspend fun correctApprovedPoints(
        eventId: String,
        approvedPoints: Int,
        reason: String
    ) {
        require(eventId.isNotBlank()) {
            "Event ID is required."
        }
        require(approvedPoints in 1..10) {
            "Approved points must be between 1 and 10."
        }
        require(reason.trim().length >= 3) {
            "Please provide a correction reason."
        }

        functions
            .getHttpsCallable("correctApprovedEventPoints")
            .call(
                mapOf(
                    "eventId" to eventId,
                    "approvedPoints" to approvedPoints,
                    "reason" to reason.trim()
                )
            )
            .await()
    }

    override suspend fun expire(eventId: String) {
        val ref = events.document(eventId)

        db.runTransaction { tx ->
            val event = tx.get(ref).toObject(Event::class.java)
                ?: return@runTransaction null

            if (
                event.status == EventStatus.PENDING &&
                System.currentTimeMillis() >= event.startTime
            ) {
                tx.update(ref, "status", EventStatus.EXPIRED.name)
            }

            null
        }.await()
    }

    /**
     * One transaction: check the event is still Pending,
     * update it, and write the audit entry.
     */
    private suspend fun decide(
        eventId: String,
        adminId: String,
        action: String,
        reason: String,
        changes: Map<String, Any>
    ) {
        val eventRef = events.document(eventId)
        val auditRef = auditLog.document("event_${eventId}_decision")

        try {
            db.runTransaction { tx ->
                val snap = tx.get(eventRef)

                if (!snap.exists()) {
                    throw EventDecisionException.NotFound
                }

                if (snap.getString("status") != EventStatus.PENDING.name) {
                    throw EventDecisionException.AlreadyDecided
                }

                tx.update(eventRef, changes)

                val validReasonStr = if (reason.trim().length >= 3) reason.trim() else "Event decision by admin"

                tx.set(
                    auditRef,
                    mapOf(
                        "actorId" to adminId,
                        "action" to action,
                        "targetId" to eventId,
                        "reason" to validReasonStr,
                        "verified2Fa" to true,
                        "timestamp" to System.currentTimeMillis(),
                        "serverCreatedAt" to com.google.firebase.firestore.FieldValue.serverTimestamp()
                    )
                )
            }.await()
        } catch (e: Exception) {
            throw (e as? EventDecisionException)
                ?: (e.cause as? EventDecisionException)
                ?: e
        }
    }

    private suspend fun write(event: Event): String {
        val doc = if (event.id.isBlank()) {
            events.document()
        } else {
            events.document(event.id)
        }

        doc.set(event).await()
        return doc.id
    }

    override suspend fun cancelEvent(eventId: String, reason: String) {
        val ref = events.document(eventId)

        try {
            db.runTransaction { tx ->
                val event = tx.get(ref).toObject(Event::class.java)
                    ?: throw EventDecisionException.NotFound

                if (
                    event.status != EventStatus.APPROVED ||
                    System.currentTimeMillis() >= event.startTime
                ) {
                    throw EventDecisionException.AlreadyDecided
                }

                tx.update(
                    ref,
                    mapOf(
                        "status" to EventStatus.CANCELLED.name,
                        "cancellationReason" to reason
                    )
                )

                null
            }.await()
        } catch (e: Exception) {
            throw (e as? EventDecisionException)
                ?: (e.cause as? EventDecisionException)
                ?: e
        }
    }

    override suspend fun getEventsByIds(ids: List<String>): List<Event> {
        if (ids.isEmpty()) return emptyList()

        return ids.distinct().chunked(10).flatMap { chunk ->
            events.whereIn(FieldPath.documentId(), chunk)
                .get()
                .await()
                .toObjects(Event::class.java)
        }
    }
}
