package com.mdpgroup08.scpd.data.repository

import com.mdpgroup08.scpd.data.model.AuditEntry
import com.mdpgroup08.scpd.data.model.Event
import com.mdpgroup08.scpd.data.model.EventStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** In-memory EventRepository for tests and for running the app without Firebase. */
class FakeEventRepository(initial: List<Event> = sampleEvents()) : EventRepository {

    private val store = MutableStateFlow(initial)

    /** Audit entries written by approve/reject, so tests can check them. */
    val auditLog = mutableListOf<AuditEntry>()

    override fun getApprovedUpcomingEvents(): Flow<List<Event>> = store.map { list ->
        val now = System.currentTimeMillis()
        list.filter { it.status == EventStatus.APPROVED && it.startTime >= now }
            .sortedBy { it.startTime }
    }
    override suspend fun correctApprovedPoints(
        eventId: String,
        approvedPoints: Int,
        reason: String
    ) {
        require(approvedPoints in 1..10) { "Points must be between 1 and 10." }
        require(reason.trim().length >= 3) { "A correction reason is required." }

        val event = store.value.find { it.id == eventId }
            ?: throw EventDecisionException.NotFound

        if (event.status != EventStatus.APPROVED ||
            System.currentTimeMillis() >= event.startTime
        ) {
            throw EventDecisionException.AlreadyDecided
        }

        if (approvedPoints > event.requestedPoints) {
            throw IllegalArgumentException("Points cannot exceed the requested value.")
        }

        store.value = store.value.map {
            if (it.id == eventId) it.copy(approvedPoints = approvedPoints) else it
        }

        auditLog += AuditEntry(
            actorId = "fake_admin",
            action = "APPROVED_POINTS_CORRECTED",
            targetId = eventId,
            reason = reason.trim(),
            timestamp = System.currentTimeMillis()
        )
    }
    override fun getEvent(id: String): Flow<Event?> = store.map { list -> list.find { it.id == id } }

    override fun getClubEvents(clubId: String): Flow<List<Event>> =
        store.map { list -> list.filter { it.clubId == clubId } }

    override fun getPendingEvents(): Flow<List<Event>> = store.map { list ->
        list.filter { it.status == EventStatus.PENDING }.sortedBy { it.submittedAt ?: it.createdAt }
    }

    override fun newId(): String = "fake_${System.nanoTime()}"

    override suspend fun saveDraft(event: Event): String =
        upsert(event.copy(status = EventStatus.DRAFT, submittedAt = null))

    override suspend fun submit(event: Event): String =
        upsert(event.copy(status = EventStatus.PENDING, submittedAt = System.currentTimeMillis()))

    override suspend fun approve(eventId: String, approvedPoints: Int, note: String, adminId: String) =
        decide(eventId, adminId, "EVENT_APPROVED", note) {
            it.copy(status = EventStatus.APPROVED, approvedPoints = approvedPoints)
        }

    override suspend fun reject(eventId: String, reason: String, adminId: String) =
        decide(eventId, adminId, "EVENT_REJECTED", reason) {
            it.copy(status = EventStatus.REJECTED, rejectionReason = reason)
        }

    override suspend fun expire(eventId: String) {
        val event = store.value.find { it.id == eventId } ?: return
        if (event.status == EventStatus.PENDING && System.currentTimeMillis() >= event.startTime) {
            update(eventId) { it.copy(status = EventStatus.EXPIRED) }
        }
    }

    override suspend fun cancelEvent(eventId: String, reason: String) {
        val event = store.value.find { it.id == eventId } ?: throw EventDecisionException.NotFound
        if (event.status != EventStatus.APPROVED || System.currentTimeMillis() >= event.startTime) {
            throw EventDecisionException.AlreadyDecided
        }
        update(eventId) { it.copy(status = EventStatus.CANCELLED, cancellationReason = reason) }
    }

    /** Same rules as the Firebase transaction: only a Pending event can be decided, and an audit entry is written. */
    private fun decide(eventId: String, adminId: String, action: String, reason: String, change: (Event) -> Event) {
        val event = store.value.find { it.id == eventId } ?: throw EventDecisionException.NotFound
        if (event.status != EventStatus.PENDING) throw EventDecisionException.AlreadyDecided
        store.value = store.value.map { if (it.id == eventId) change(it) else it }
        auditLog += AuditEntry(
            id = "event_${eventId}_decision", actorId = adminId, action = action,
            targetId = eventId, reason = reason, timestamp = System.currentTimeMillis()
        )
    }

    /** Used by FakeBookingRepository to keep the booked count in step. */
    fun incrementBooked(eventId: String) {
        store.value = store.value.map {
            if (it.id == eventId) it.copy(bookedCount = it.bookedCount + 1) else it
        }
    }

    /** Used by FakeBookingRepository when a booking is cancelled or swapped. */
    fun decrementBooked(eventId: String) {
        store.value = store.value.map {
            if (it.id == eventId) it.copy(bookedCount = (it.bookedCount - 1).coerceAtLeast(0)) else it
        }
    }

    /** Changes one stored event; used by FakeBookingRepository for counts and the waitlist. */
    fun update(eventId: String, change: (Event) -> Event) {
        store.value = store.value.map { if (it.id == eventId) change(it) else it }
    }

    private fun upsert(event: Event): String {
        val id = event.id.ifBlank { newId() }
        store.value = store.value.filter { it.id != id } + event.copy(id = id)
        return id
    }

    override suspend fun getEventsByIds(ids: List<String>): List<Event> =
        store.value.filter { it.id in ids }

    companion object {
        private const val HOUR = 60L * 60 * 1000
        private const val DAY = 24 * HOUR

        /** Five sample events; "Beach Clean-up" is full so the full-event state can be tested. */
        fun sampleEvents(): List<Event> {
            val now = System.currentTimeMillis()
            return listOf(
                approved("1", "Hackathon 2026", "Technology", "club_computing", "Computing Club",
                    "Lab 1", now + 2 * DAY, 10, 50, 25, now),
                approved("2", "Beach Clean-up", "Community", "club_green", "Green Society",
                    "Port Dickson", now + 5 * DAY, 5, 30, 30, now),
                approved("3", "Career Talk: AI", "Career", "club_careers", "Careers Club",
                    "Hall A", now + 8 * DAY, 3, 100, 40, now),
                approved("4", "Charity Run", "Sports", "club_sports", "Sports Club",
                    "Stadium", now + 12 * DAY, 8, 60, 48, now),
                Event(
                    id = "5", title = "Draft Workshop", category = "Technology",
                    clubId = "club_computing", clubName = "Computing Club", location = "Lab 2",
                    startTime = now + 15 * DAY, endTime = now + 15 * DAY + 2 * HOUR,
                    requestedPoints = 4, capacity = 20,
                    status = EventStatus.DRAFT, createdAt = now - DAY
                )
            )
        }

        private fun approved(
            id: String, title: String, category: String, clubId: String, clubName: String,
            location: String, start: Long, points: Int, capacity: Int, booked: Int, now: Long
        ) = Event(
            id = id, title = title, category = category,
            clubId = clubId, clubName = clubName, location = location,
            startTime = start, endTime = start + 2 * HOUR,
            requestedPoints = points, approvedPoints = points,
            capacity = capacity, bookedCount = booked,
            status = EventStatus.APPROVED,
            createdAt = now - 2 * DAY, submittedAt = now - DAY
        )
    }
}