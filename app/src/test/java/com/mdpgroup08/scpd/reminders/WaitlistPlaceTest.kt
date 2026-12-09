package com.mdpgroup08.scpd.reminders

import com.mdpgroup08.scpd.data.model.Booking
import com.mdpgroup08.scpd.data.model.BookingStatus
import com.mdpgroup08.scpd.data.model.Event
import com.mdpgroup08.scpd.data.model.EventStatus
import com.mdpgroup08.scpd.data.repository.FakeBookingRepository
import com.mdpgroup08.scpd.data.repository.FakeEventRepository
import com.mdpgroup08.scpd.viewmodel.StudentRemindersViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** "You got a place" when a student is booked from the waitlist (R2-S5 AC2). */
@OptIn(ExperimentalCoroutinesApi::class)
class WaitlistPlaceTest {

    private val minute = 60L * 1000
    private val hour = 60 * minute
    private val now = System.currentTimeMillis()

    private fun event(id: String, startsIn: Long = 24 * hour, capacity: Int = 1, status: EventStatus = EventStatus.APPROVED) = Event(
        id = id, title = "Event $id", clubName = "Club", status = status,
        startTime = now + startsIn, endTime = now + startsIn + 2 * hour,
        requestedPoints = 5, approvedPoints = 5, capacity = capacity
    )

    private fun booking(eventId: String, fromWaitlist: Boolean = true, createdAt: Long = now - minute,
                        status: BookingStatus = BookingStatus.CONFIRMED) =
        Booking(id = "${eventId}_me", eventId = eventId, studentId = "me", status = status,
            createdAt = createdAt, fromWaitlist = fromWaitlist)

    private class MemoryStore : ToldStore {
        val keys = mutableMapOf<String, Set<String>>()
        override fun told(userId: String) = keys[userId] ?: emptySet()
        override fun markTold(userId: String, keys: Collection<String>) { this.keys[userId] = told(userId) + keys }
    }

    /** Records announcements; [canShow] = false acts like notifications being turned off. */
    private class RecordingAnnouncer(var canShow: Boolean = true) : PlaceAnnouncer {
        val shown = mutableListOf<String>()
        override fun announce(event: Event): Boolean {
            if (canShow) shown += event.id
            return canShow
        }
    }

    private fun scheduler() = object : ReminderScheduler {
        override fun schedule(eventId: String, remindAt: Long) {}
        override fun cancel(eventId: String) {}
        override fun repostWhenOnline(eventId: String) {}
    }

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    // ---------- Rules ----------

    @Test
    fun `a place from the waitlist is announced`() {
        val result = WaitlistPlaceRules.toAnnounce(listOf(booking("a")), listOf(event("a")), emptySet(), now)
        assertEquals(listOf("a"), result.map { it.second.id })
    }

    @Test
    fun `an ordinary booking is not announced`() {
        val result = WaitlistPlaceRules.toAnnounce(listOf(booking("a", fromWaitlist = false)), listOf(event("a")), emptySet(), now)
        assertTrue(result.isEmpty())
    }

    @Test
    fun `cancelled places and events that started or were cancelled are not announced`() {
        val cancelledBooking = WaitlistPlaceRules.toAnnounce(
            listOf(booking("a", status = BookingStatus.CANCELLED)), listOf(event("a")), emptySet(), now)
        val started = WaitlistPlaceRules.toAnnounce(listOf(booking("b")), listOf(event("b", startsIn = -minute)), emptySet(), now)
        val cancelledEvent = WaitlistPlaceRules.toAnnounce(
            listOf(booking("c")), listOf(event("c", status = EventStatus.CANCELLED)), emptySet(), now)
        assertTrue(cancelledBooking.isEmpty() && started.isEmpty() && cancelledEvent.isEmpty())
    }

    @Test
    fun `promoted again on the same event later is announced again`() {
        val first = booking("a", createdAt = now - hour)
        val second = booking("a", createdAt = now - minute)
        val told = setOf(WaitlistPlaceRules.key(first))
        assertEquals(1, WaitlistPlaceRules.toAnnounce(listOf(second), listOf(event("a")), told, now).size)
    }

    // ---------- Checker ----------

    @Test
    fun `each place is announced only once`() {
        val announcer = RecordingAnnouncer()
        val checker = WaitlistPlaceChecker(MemoryStore(), announcer, clock = { now })

        repeat(3) { checker.check("me", listOf(booking("a")), listOf(event("a"))) }

        assertEquals(listOf("a"), announcer.shown)
    }

    @Test
    fun `with notifications off it is announced once they are turned back on`() {
        val announcer = RecordingAnnouncer(canShow = false)
        val checker = WaitlistPlaceChecker(MemoryStore(), announcer, clock = { now })

        checker.check("me", listOf(booking("a")), listOf(event("a")))
        assertTrue(announcer.shown.isEmpty())

        announcer.canShow = true
        checker.check("me", listOf(booking("a")), listOf(event("a")))
        assertEquals(listOf("a"), announcer.shown)
    }

    @Test
    fun `logged out does nothing, and each account has its own record`() {
        val announcer = RecordingAnnouncer()
        val store = MemoryStore()
        val checker = WaitlistPlaceChecker(store, announcer, clock = { now })

        checker.check(null, listOf(booking("a")), listOf(event("a")))
        assertTrue(announcer.shown.isEmpty())

        checker.check("me", listOf(booking("a")), listOf(event("a")))
        checker.check("friend", listOf(booking("a")), listOf(event("a")))
        assertEquals(listOf("a", "a"), announcer.shown)
    }

    // ---------- End to end with the ViewModel ----------

    @Test
    fun `when someone cancels, the first student on the waitlist is told straight away`() = runTest {
        val events = FakeEventRepository(listOf(event("a")))
        val other = FakeBookingRepository(events, currentUserId = "other")
        val me = other.asUser("me")
        other.book("a")
        me.joinWaitlist("a")

        val announcer = RecordingAnnouncer()
        var backgroundStarted = false
        StudentRemindersViewModel(
            me, events, scheduler(), clock = { now },
            placeChecker = WaitlistPlaceChecker(MemoryStore(), announcer, clock = { now }),
            startBackgroundChecks = { backgroundStarted = true }
        )
        assertTrue(announcer.shown.isEmpty())

        other.cancel("a")

        assertEquals(listOf("a"), announcer.shown)
        assertTrue(backgroundStarted)
    }

    @Test
    fun `the student who cancelled is not told anything`() = runTest {
        val events = FakeEventRepository(listOf(event("a")))
        val me = FakeBookingRepository(events, currentUserId = "me")
        val waiting = me.asUser("waiting")
        me.book("a")
        waiting.joinWaitlist("a")

        val announcer = RecordingAnnouncer()
        StudentRemindersViewModel(
            me, events, scheduler(), clock = { now },
            placeChecker = WaitlistPlaceChecker(MemoryStore(), announcer, clock = { now })
        )
        me.cancel("a")

        assertTrue(announcer.shown.isEmpty())
    }
}