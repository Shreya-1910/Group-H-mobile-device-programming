package com.mdpgroup08.scpd.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mdpgroup08.scpd.data.repository.BookingRepository
import com.mdpgroup08.scpd.data.repository.EventRepository
import com.mdpgroup08.scpd.reminders.ReminderRules
import com.mdpgroup08.scpd.reminders.ReminderScheduler
import com.mdpgroup08.scpd.reminders.WaitlistPlaceChecker
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Started from the student home screen. Watches the student's bookings and:
 *  - keeps one 3-hour reminder per confirmed booking (R4-S21): booking schedules one, cancelling removes it;
 *  - tells the student straight away when a place came to them from the waitlist (R2-S5 AC2), and starts
 *    the background check that does the same while the app is closed.
 */
class StudentRemindersViewModel(
    private val bookingRepository: BookingRepository,
    private val eventRepository: EventRepository,
    private val scheduler: ReminderScheduler,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val placeChecker: WaitlistPlaceChecker? = null,
    startBackgroundChecks: () -> Unit = {}
) : ViewModel() {

    /** eventId -> remindAt for the reminders scheduled in this session. */
    private var scheduled: Map<String, Long> = emptyMap()

    init {
        runCatching { startBackgroundChecks() }

        viewModelScope.launch {
            combine(bookingRepository.getMyBookings(), eventRepository.getApprovedUpcomingEvents()) { bookings, events ->
                bookings to events
            }
                .catch { /* reminders are best effort; the worker double-checks before showing anything */ }
                .collect { (bookings, events) ->
                    val wanted = ReminderRules.plan(bookings, events, clock()).associate { it.eventId to it.remindAt }
                    (scheduled.keys - wanted.keys).forEach { scheduler.cancel(it) }
                    wanted.filter { (id, at) -> scheduled[id] != at }.forEach { (id, at) -> scheduler.schedule(id, at) }
                    scheduled = wanted

                    // A failed notification must never stop the reminders above
                    runCatching { placeChecker?.check(bookingRepository.myId(), bookings, events) }
                }
        }
    }
}