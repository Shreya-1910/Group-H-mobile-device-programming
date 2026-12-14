package com.mdpgroup08.scpd.data.repository

import android.content.Context
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import com.mdpgroup08.scpd.data.local.LocalR5PointsRepository
import com.mdpgroup08.scpd.data.model.PointsEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

interface PointsRepository {
    fun observeMyEntries(studentId: String): Flow<PointsSnapshot>
    fun observeEventLedgerStatus(eventId: String): Flow<Map<String, String>>

    /** Shared credit operation. Rules authorize only the owning club after verification and event end. */
    suspend fun processEligibleAttendance(eventId: String, studentId: String): Boolean
}

data class PointsSnapshot(
    val entries: List<PointsEntry>,
    val lastServerUpdate: Long?,
    val isFromCache: Boolean = false,
    val hasMore: Boolean = false,
    val totalPoints: Int = 0,
    val categoryTotals: Map<String, Int> = emptyMap(),
    val processedEventIds: Set<String> = emptySet()
)

/** Pure points-ledger calculations, kept separate so they can be tested without Firebase. */
object PointsLedgerCalculator {
    fun calculate(entries: List<PointsEntry>, updated: Long? = null, fromCache: Boolean = false): PointsSnapshot {
        val ledger = entries.filter { it.status == "CREDITED" || it.status == "REVERSED" }
        val total = ledger.sumOf { if (it.status == "REVERSED") -kotlin.math.abs(it.points) else it.points }
        val categories = ledger.groupBy { it.category.ifBlank { "Other" } }.mapValues { (_, rows) ->
            rows.sumOf { if (it.status == "REVERSED") -kotlin.math.abs(it.points) else it.points }
        }.filterValues { it != 0 }
        val processed = entries.filter { it.status in setOf("CREDITED", "REVERSED") }
            .map { it.eventId }.filter(String::isNotBlank).toSet()
        return PointsSnapshot(entries, updated, fromCache, entries.size > 20, total, categories, processed)
    }
}


/** Firestore is authoritative; Room stores acknowledged ledger rows for offline viewing only. */
class FirebasePointsRepository(
    private val db: FirebaseFirestore,
    context: Context,
    private val cache: LocalR5PointsRepository
) : PointsRepository {
    private val preferences = context.getSharedPreferences("points_cache_meta", Context.MODE_PRIVATE)
    private val cacheScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun observeEventLedgerStatus(eventId: String): Flow<Map<String, String>> = callbackFlow {
        val registration = db.collection("pointsEntries")
            .whereEqualTo("eventId", eventId)
            .addSnapshotListener { snapshot, error ->
                if (error != null) { trySend(emptyMap()); close(); return@addSnapshotListener }
                val rows = snapshot?.documents.orEmpty()
                    .mapNotNull { it.toObject(PointsEntry::class.java) }
                    .groupBy { it.studentId }
                trySend(rows.mapValues { (_, entries) ->
                    val reversed = entries.mapNotNull { it.reversesEntryId }.toSet()
                    if (entries.any { it.status == "CREDITED" && it.id !in reversed }) "CREDITED"
                    else if (entries.any { it.status == "REVERSED" }) "REVERSED"
                    else "PENDING"
                })
            }
        awaitClose { registration.remove() }
    }

    override fun observeMyEntries(studentId: String): Flow<PointsSnapshot> = callbackFlow {
        // Bootstrap once. A Room invalidation must never overwrite a newer server snapshot.
        val savedAt = preferences.getLong(studentId, 0L).takeIf { it > 0 }
        val cached = cache.observeCached(studentId).first()
        if (cached.isNotEmpty()) trySend(calculate(cached, savedAt, true))
        val registration = db.collection("pointsEntries")
            .whereEqualTo("studentId", studentId)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
                if (error != null) {
                    trySend(calculate(cached, savedAt, true))
                    close()
                    return@addSnapshotListener
                }
                if (snapshot == null || snapshot.metadata.hasPendingWrites()) return@addSnapshotListener
                if (snapshot.metadata.isFromCache && cached.isNotEmpty()) return@addSnapshotListener
                val all = snapshot.documents.mapNotNull { doc ->
                    doc.toObject(PointsEntry::class.java)?.copy(id = doc.id)
                }
                if (!snapshot.metadata.isFromCache) {
                    preferences.edit().putLong(studentId, System.currentTimeMillis()).apply()
                }
                if (!snapshot.metadata.isFromCache) cacheScope.launch { cache.cache(all) }
                trySend(calculate(
                    all,
                    preferences.getLong(studentId, 0L).takeIf { it > 0 },
                    snapshot.metadata.isFromCache
                ))
            }
        awaitClose {
            registration.remove()
        }
    }

    override suspend fun processEligibleAttendance(eventId: String, studentId: String): Boolean {
        require(eventId.isNotBlank() && studentId.isNotBlank())
        val eventRef = db.collection("events").document(eventId)
        val checkInRef = db.collection("checkIns").document("${eventId}_$studentId")
        val creditRef = db.collection("pointsEntries").document("${eventId}_$studentId")
        val actor = FirebaseAuth.getInstance().currentUser?.uid
            ?: throw IllegalStateException("Sign in to process points.")
        val notificationRef = db.collection("notifications").document("credit_${eventId}_$studentId")
        val auditRef = db.collection("audit_logs").document("credit_${eventId}_$studentId")

        return try {
            db.runTransaction { tx ->
                val event = tx.get(eventRef)
                val checkIn = tx.get(checkInRef)
                if (!event.exists() || !checkIn.exists()) return@runTransaction false
                if (event.getString("status") != "APPROVED"
                    || checkIn.getString("status") != "VERIFIED"
                    || checkIn.getString("eventId") != eventId
                    || checkIn.getString("studentId") != studentId
                    || checkIn.getString("clubId") != event.getString("clubId")
                    || (event.getLong("endTime") ?: Long.MAX_VALUE) > System.currentTimeMillis()) {
                    return@runTransaction false
                }
                val points = event.getLong("approvedPoints")?.toInt() ?: return@runTransaction false
                if (points !in 1..10) return@runTransaction false
                val title = event.getString("title").orEmpty()
                val category = event.getString("category").orEmpty().ifBlank { "Other" }
                val now = System.currentTimeMillis()
                val reason = "Verified attendance"
                tx.set(creditRef, mapOf(
                    "studentId" to studentId,
                    "eventId" to eventId,
                    "eventTitle" to title,
                    "category" to category,
                    "points" to points,
                    "status" to "CREDITED",
                    "source" to "ATTENDANCE",
                    "reason" to reason,
                    "actorId" to actor,
                    "createdAt" to now,
                    "serverCreatedAt" to FieldValue.serverTimestamp()
                ))
                tx.set(notificationRef, mapOf(
                    "userId" to studentId,
                    "actorId" to actor,
                    "eventId" to eventId,
                    "title" to "Points credited",
                    "message" to "$points points were credited for $title.",
                    "createdAt" to now,
                    "serverCreatedAt" to FieldValue.serverTimestamp(),
                    "read" to false,
                    "target" to "student_points"
                ))
                tx.set(auditRef, mapOf(
                    "actorId" to actor,
                    "eventId" to eventId,
                    "action" to "POINTS_CREDITED",
                    "studentId" to studentId, "points" to points,
                    "targetId" to creditRef.id,
                    "reason" to reason,
                    "timestamp" to now,
                    "serverCreatedAt" to FieldValue.serverTimestamp()
                ))
                true
            }.await()
        } catch (e: FirebaseFirestoreException) {
            // The deterministic create-only Rules path denies a duplicate as an update.
            // Treat that denial as already processed; do not open reads on missing ledger IDs.
            if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) false else throw e
        }
    }

    private fun calculate(entries: List<PointsEntry>, updated: Long?, fromCache: Boolean): PointsSnapshot {
        return PointsLedgerCalculator.calculate(entries, updated, fromCache)
    }

    private companion object { const val PAGE_SIZE = 20 }
}
