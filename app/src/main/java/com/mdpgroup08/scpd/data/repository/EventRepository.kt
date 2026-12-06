
package com.mdpgroup08.scpd.data.repository

import com.mdpgroup08.scpd.data.model.Event
import kotlinx.coroutines.flow.Flow

/** Why an admin decision couldn't be saved. */
sealed class EventDecisionException(message: String) : Exception(message) {
    object AlreadyDecided : EventDecisionException("Event already decided")
    object NotFound : EventDecisionException("Event not found")
}

interface EventRepository {
    fun getApprovedUpcomingEvents(): Flow<List<Event>>
    fun getEvent(id: String): Flow<Event?>
    fun getClubEvents(clubId: String): Flow<List<Event>>
    fun getPendingEvents(): Flow<List<Event>>

    fun newId(): String
    suspend fun saveDraft(event: Event): String
    suspend fun submit(event: Event): String

    suspend fun approve(eventId: String, approvedPoints: Int, note: String, adminId: String)
    suspend fun reject(eventId: String, reason: String, adminId: String)
    suspend fun expire(eventId: String)
    suspend fun cancelEvent(eventId: String, reason: String)

    /** R5-S14: Correct points for an approved event before it starts. */
    suspend fun correctApprovedPoints(eventId: String, approvedPoints: Int, reason: String)

    suspend fun getEventsByIds(ids: List<String>): List<Event>
}
