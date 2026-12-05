package com.mdpgroup08.scpd.data.repository

import android.content.Context
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.Query
import com.mdpgroup08.scpd.data.model.PointsEntry
import com.google.firebase.firestore.MetadataChanges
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
    val hasMore: Boolean = false
)

data class PointsPage(val entries: List<PointsEntry>, val hasMore: Boolean)

class FirebasePointsRepository(private val db: FirebaseFirestore, context: Context) : PointsRepository {
    private val preferences = context.getSharedPreferences("points_cache_meta", Context.MODE_PRIVATE)
    private val pageCursors = mutableMapOf<String, DocumentSnapshot>()

    override fun observeMyEntries(studentId: String): Flow<PointsSnapshot> = callbackFlow {
        pageCursors.remove(studentId)
        val registration = db.collection("pointsEntries")
            .whereEqualTo("studentId", studentId)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(PAGE_SIZE.toLong())
            .addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
                if (error != null) {
                    trySend(PointsSnapshot(emptyList(), null, isFromCache = true, hasMore = false))
                    close()
                    return@addSnapshotListener
                }
                val lastServerUpdate = if (snapshot?.metadata?.isFromCache == false) {
                    System.currentTimeMillis().also { preferences.edit().putLong(studentId, it).apply() }
                } else preferences.getLong(studentId, 0L).takeIf { it > 0 }
                if (pageCursors[studentId] == null) snapshot?.documents?.lastOrNull()?.let { pageCursors[studentId] = it }
                trySend(PointsSnapshot(
                    snapshot?.toObjects(PointsEntry::class.java).orEmpty().sortedByDescending { it.createdAt },
                    lastServerUpdate,
                    snapshot?.metadata?.isFromCache == true,
                    snapshot?.size() == PAGE_SIZE
                ))
            }
        awaitClose { registration.remove() }
    }

    override suspend fun loadNextPage(studentId: String): PointsPage {
        val cursor = pageCursors[studentId] ?: return PointsPage(emptyList(), false)
        val snapshot = db.collection("pointsEntries")
            .whereEqualTo("studentId", studentId)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .startAfter(cursor)
            .limit(PAGE_SIZE.toLong())
            .get()
            .await()
        snapshot.documents.lastOrNull()?.let { pageCursors[studentId] = it }
        return PointsPage(
            snapshot.toObjects(PointsEntry::class.java).sortedByDescending { it.createdAt },
            snapshot.size() == PAGE_SIZE
        )
    }

    private companion object { const val PAGE_SIZE = 20 }
}
