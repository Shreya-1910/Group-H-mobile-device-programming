
package com.mdpgroup08.scpd.data.repository

import android.content.Context
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import com.mdpgroup08.scpd.data.model.PointsEntry
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

interface PointsRepository {
    fun observeMyEntries(studentId: String): Flow<PointsSnapshot>

    suspend fun loadNextPage(studentId: String): PointsPage
}

data class PointsSnapshot(
    val entries: List<PointsEntry>,
    val lastServerUpdate: Long?,
    val isFromCache: Boolean = false,
    val hasMore: Boolean = false,
    val totalPoints: Int = 0,
    val categoryTotals: Map<String, Int> = emptyMap(),

    // All events that already have a credit or reversal record.
    // These are taken from the complete ledger, not just the first page.
    val processedEventIds: Set<String> = emptySet()
)

data class PointsPage(
    val entries: List<PointsEntry>,
    val hasMore: Boolean
)

class FirebasePointsRepository(
    private val db: FirebaseFirestore,
    context: Context
) : PointsRepository {

    private val preferences =
        context.getSharedPreferences(
            "points_cache_meta",
            Context.MODE_PRIVATE
        )

    private val pageCursors =
        mutableMapOf<String, DocumentSnapshot>()

    override fun observeMyEntries(
        studentId: String
    ): Flow<PointsSnapshot> = callbackFlow {

        pageCursors.remove(studentId)

        val registration = db.collection("pointsEntries")
            .whereEqualTo("studentId", studentId)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->

                if (error != null) {
                    trySend(PointsSnapshot(emptyList(), null, isFromCache = true, hasMore = false))
                    close()
                    return@addSnapshotListener
                }

                if (snapshot == null) return@addSnapshotListener

                val lastServerUpdate =
                    if (!snapshot.metadata.isFromCache) {
                        System.currentTimeMillis().also { timestamp ->
                            preferences.edit()
                                .putLong(studentId, timestamp)
                                .apply()
                        }
                    } else {
                        preferences.getLong(studentId, 0L)
                            .takeIf { it > 0 }
                    }

                val allEntries = snapshot.toObjects(
                    PointsEntry::class.java
                )

                // The history screen initially displays the newest 20 rows.
                val historyEntries = allEntries.take(PAGE_SIZE)

                // Keep the initial page cursor stable across live updates.
                if (pageCursors[studentId] == null) {
                    snapshot.documents
                        .getOrNull(PAGE_SIZE - 1)
                        ?.let { document ->
                            pageCursors[studentId] = document
                        }
                }

                // Calculate the balance from the complete ledger.
                val totalPoints = allEntries.sumOf { entry ->
                    when (entry.status) {
                        "CREDITED" -> entry.points
                        "REVERSED" -> -kotlin.math.abs(entry.points)
                        else -> 0
                    }
                }

                // Calculate category balances from all credited and
                // reversed records.
                val categoryTotals = allEntries
                    .filter {
                        it.status == "CREDITED" ||
                                it.status == "REVERSED"
                    }
                    .groupBy {
                        it.category.ifBlank { "Other" }
                    }
                    .mapValues { (_, entries) ->
                        entries.sumOf { entry ->
                            when (entry.status) {
                                "REVERSED" ->
                                    -kotlin.math.abs(entry.points)

                                else -> entry.points
                            }
                        }
                    }

                // An event with an existing credit or reversal must not
                // be presented as a new pending attendance credit.
                val processedEventIds = allEntries
                    .filter {
                        it.status == "CREDITED" ||
                                it.status == "REVERSED"
                    }
                    .map { it.eventId }
                    .filter { it.isNotBlank() }
                    .toSet()

                trySend(
                    PointsSnapshot(
                        entries = historyEntries,
                        lastServerUpdate = lastServerUpdate,
                        isFromCache = snapshot.metadata.isFromCache,
                        hasMore = allEntries.size > PAGE_SIZE,
                        totalPoints = totalPoints,
                        categoryTotals = categoryTotals,
                        processedEventIds = processedEventIds
                    )
                )
            }

        awaitClose {
            registration.remove()
            pageCursors.remove(studentId)
        }
    }

    override suspend fun loadNextPage(
        studentId: String
    ): PointsPage {

        val cursor = pageCursors[studentId]
            ?: return PointsPage(emptyList(), false)

        val snapshot = db.collection("pointsEntries")
            .whereEqualTo("studentId", studentId)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .startAfter(cursor)
            .limit((PAGE_SIZE + 1).toLong())
            .get()
            .await()

        val documents = snapshot.documents
        val pageDocuments = documents.take(PAGE_SIZE)

        // Advance the cursor to the last document returned.
        pageDocuments.lastOrNull()?.let { document ->
            pageCursors[studentId] = document
        }

        return PointsPage(
            entries = pageDocuments.mapNotNull { document ->
                document.toObject(PointsEntry::class.java)
                    ?.copy(id = document.id)
            },
            hasMore = documents.size > PAGE_SIZE
        )
    }

    private companion object {
        const val PAGE_SIZE = 20
    }
}
