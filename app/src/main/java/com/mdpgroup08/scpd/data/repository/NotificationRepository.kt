
package com.mdpgroup08.scpd.data.repository

import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.MetadataChanges
import com.mdpgroup08.scpd.data.model.AppNotification
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

interface NotificationRepository {
    fun observeForUser(userId: String): Flow<List<AppNotification>>
    suspend fun markRead(id: String)
}

class FirebaseNotificationRepository(
    private val db: FirebaseFirestore
) : NotificationRepository {

    override fun observeForUser(userId: String): Flow<List<AppNotification>> =
        callbackFlow {
            val registration = db.collection("notifications")
                .whereEqualTo("userId", userId)
                .addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->

                    // Preserve the last available list if the listener reports an error.
                    if (error != null) {
                        return@addSnapshotListener
                    }

                    if (snapshot != null) {
                        trySend(
                            snapshot.toObjects(AppNotification::class.java)
                                .sortedByDescending { it.createdAt }
                        )
                    }
                }

            awaitClose { registration.remove() }
        }

    override suspend fun markRead(id: String) {
        db.collection("notifications")
            .document(id)
            .update("read", true)
            .await()
    }
}
