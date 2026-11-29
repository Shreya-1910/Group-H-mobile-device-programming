package com.mdpgroup08.scpd.data.repository

import com.google.firebase.functions.FirebaseFunctions
import kotlinx.coroutines.tasks.await

class CheckInClaimRepository(private val functions: FirebaseFunctions = FirebaseFunctions.getInstance("asia-southeast1")) {
    suspend fun submitMissingClaim(eventId: String, note: String) {
        functions.getHttpsCallable("submitMissingCheckInClaim")
            .call(mapOf("eventId" to eventId.trim(), "note" to note.trim()))
            .await()
    }
}
