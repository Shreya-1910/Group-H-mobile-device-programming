package com.mdpgroup08.scpd.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mdpgroup08.scpd.data.model.Booking
import com.mdpgroup08.scpd.data.model.BookingStatus
import com.mdpgroup08.scpd.data.model.Attendance
import com.mdpgroup08.scpd.data.model.AttendanceStatus
import com.mdpgroup08.scpd.data.model.Event
import com.mdpgroup08.scpd.data.network.NetworkMonitor
import com.mdpgroup08.scpd.data.repository.AttendanceRepository
import com.mdpgroup08.scpd.data.repository.AuthRepository
import com.mdpgroup08.scpd.data.repository.BookingRepository
import com.mdpgroup08.scpd.data.repository.EventRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Where the student stands for one event. */
sealed interface StudentEventStatus {
    /** [fromWaitlist]: the place came from the waitlist (R2-S5 AC2). */
    data class Booked(val fromWaitlist: Boolean) : StudentEventStatus
    data class Waitlisted(val position: Int) : StudentEventStatus
    data class WaitingForSync(val deadline: Long) : StudentEventStatus
    data class AttendanceRecorded(val status: AttendanceStatus) : StudentEventStatus
    data object NoShow : StudentEventStatus
}

data class StudentEventItem(val event: Event, val points: Int, val status: StudentEventStatus)

sealed interface StudentEventsList {
    data object Loading : StudentEventsList
    data class Loaded(val booked: List<StudentEventItem>, val waitlisted: List<StudentEventItem>) : StudentEventsList {
        val isEmpty: Boolean get() = booked.isEmpty() && waitlisted.isEmpty()
    }
    data class Error(val message: String) : StudentEventsList
}

data class StudentEventsUiState(
    val list: StudentEventsList = StudentEventsList.Loading,
    val isOffline: Boolean = false
)

/** Student "My events" (R4-S10): upcoming bookings and waitlists, readable offline from the saved data. */
@OptIn(ExperimentalCoroutinesApi::class)
class StudentEventsViewModel(
    private val bookingRepository: BookingRepository,
    private val eventRepository: EventRepository,
    private val networkMonitor: NetworkMonitor,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val attendanceRepository: AttendanceRepository? = null,
    private val authRepository: AuthRepository? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(StudentEventsUiState(isOffline = !networkMonitor.isOnline.value))
    val uiState: StateFlow<StudentEventsUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null

    init {
        viewModelScope.launch {
            networkMonitor.isOnline.collect { online -> _uiState.update { it.copy(isOffline = !online) } }
        }
        load()
    }

    fun load() {
        loadJob?.cancel()
        _uiState.update { it.copy(list = StudentEventsList.Loading) }
        loadJob = viewModelScope.launch {
            val attendance = flow {
                val uid = authRepository?.currentUserId()
                if (uid != null && attendanceRepository != null) {
                    emitAll(attendanceRepository.observeMyCheckIns(uid))
                } else {
                    emit(emptyList())
                }
            }
            combine(
                bookingRepository.getMyBookings(),
                eventRepository.getApprovedUpcomingEvents(),
                attendance
            ) { bookings, events, checkIns -> Triple(bookings, events, checkIns) }
                .mapLatest { (bookings, events, checkIns) -> build(bookings, events, checkIns) }
                .catch { emit(StudentEventsList.Error("Couldn't load your events. Check your connection and try again.")) }
                .collect { list -> _uiState.update { it.copy(list = list) } }
        }
    }

    private suspend fun build(bookings: List<Booking>, events: List<Event>, checkIns: List<Attendance>): StudentEventsList {
        val now = clock()
        val myId = bookingRepository.myId()
        val upcoming = events.filter { it.startTime > now }.sortedBy { it.startTime }
        val activeBookings = bookings.filter { it.status == BookingStatus.CONFIRMED || it.status == BookingStatus.NO_SHOW }
        val bookedEvents = eventRepository.getEventsByIds(activeBookings.map { it.eventId })
            .associateBy { it.id }
        val eventsById = (upcoming + bookedEvents.values).associateBy { it.id }
        val checkInsByEvent = checkIns.associateBy { it.eventId }
        val myBookings = activeBookings.associateBy { it.eventId }

        val booked = activeBookings.mapNotNull { booking ->
            val event = eventsById[booking.eventId] ?: return@mapNotNull null
            if (booking.status == BookingStatus.CONFIRMED && event.endTime < now - SYNC_GRACE_MS) return@mapNotNull null
            val checkIn = checkInsByEvent[event.id]
            val status = when {
                booking.status == BookingStatus.NO_SHOW -> StudentEventStatus.NoShow
                event.endTime <= now && checkIn != null -> StudentEventStatus.AttendanceRecorded(checkIn.status)
                event.endTime <= now -> StudentEventStatus.WaitingForSync(event.endTime + SYNC_GRACE_MS)
                else -> StudentEventStatus.Booked(fromWaitlist = booking.fromWaitlist)
            }
            item(event, status)
        }.sortedBy { it.event.startTime }   // soonest first (R4-S10); without this the order follows when each booking was made

        val waitlisted = upcoming
            .filter { myId != null && myId in it.waitlist && it.id !in myBookings }
            .map { event -> item(event, StudentEventStatus.Waitlisted(event.waitlist.indexOf(myId) + 1)) }

        return StudentEventsList.Loaded(booked, waitlisted)
    }

    private fun item(event: Event, status: StudentEventStatus) =
        StudentEventItem(event, points = event.approvedPoints ?: event.requestedPoints, status = status)

    private companion object {
        const val SYNC_GRACE_MS = 72L * 60 * 60 * 1000
    }
}