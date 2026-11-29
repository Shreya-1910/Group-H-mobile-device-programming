package com.mdpgroup08.scpd.data.repository

import android.content.Context
import com.google.firebase.firestore.FirebaseFirestore
import com.mdpgroup08.scpd.data.model.PointsEntry
import com.google.firebase.firestore.MetadataChanges
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

interface PointsRepository {
    fun observeMyEntries(studentId: String): Flow<PointsSnapshot>
}

data class PointsSnapshot(val entries: List<PointsEntry>, val lastServerUpdate: Long?)

class FirebasePointsRepository(private val db: FirebaseFirestore, context: Context) : PointsRepository {
    private val preferences = context.getSharedPreferences("points_cache_meta", Context.MODE_PRIVATE)

    override fun observeMyEntries(studentId: String): Flow<PointsSnapshot> = callbackFlow {
        val registration = db.collection("pointsEntries")
            .whereEqualTo("studentId", studentId)
            .addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
                if (error != null) {
                    close(error)
                    return@addSnapshotListener
                }
                val lastServerUpdate = if (snapshot?.metadata?.isFromCache == false) {
                    System.currentTimeMillis().also { preferences.edit().putLong(studentId, it).apply() }
                } else preferences.getLong(studentId, 0L).takeIf { it > 0 }
                trySend(PointsSnapshot(snapshot?.toObjects(PointsEntry::class.java).orEmpty().sortedByDescending { it.createdAt }, lastServerUpdate))
            }
        awaitClose { registration.remove() }
    }
}
