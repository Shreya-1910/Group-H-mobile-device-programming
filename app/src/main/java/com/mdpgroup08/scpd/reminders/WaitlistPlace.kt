package com.mdpgroup08.scpd.reminders

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.mdpgroup08.scpd.ScpdApplication
import com.mdpgroup08.scpd.data.model.Booking
import com.mdpgroup08.scpd.data.model.BookingStatus
import com.mdpgroup08.scpd.data.model.Event
import com.mdpgroup08.scpd.data.model.EventStatus
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

/*
 * R2-S5 AC2 / R5-S17: tell a student when a place on a full event came to them from the waitlist.
 *
 * Without Cloud Functions there is no server push, so the student's own phone notices the new
 * booking (fromWaitlist = true) and posts a local notification:
 *  - straight away while the app is open (StudentRemindersViewModel watches the bookings), and
 *  - within about 15 minutes when the app is closed (WaitlistPlaceWorker, Android's shortest periodic interval).
 * Each promotion is announced once per phone and account, remembered in [ToldStore].
 */

/** Pure rules, so every case is unit tested. */
object WaitlistPlaceRules {

    /** One key per promotion: if the student is promoted on the same event again later, they are told again. */
    fun key(booking: Booking) = "${booking.eventId}_${booking.createdAt}"

    /** Confirmed places from the waitlist, on events that haven't started, that this student hasn't been told about. */
    fun toAnnounce(
        bookings: List<Booking>,
        events: List<Event>,
        alreadyTold: Set<String>,
        now: Long
    ): List<Pair<Booking, Event>> {
        val eventsById = events.associateBy { it.id }
        return bookings
            .filter { it.status == BookingStatus.CONFIRMED && it.fromWaitlist && key(it) !in alreadyTold }
            .mapNotNull { booking -> eventsById[booking.eventId]?.let { booking to it } }
            .filter { (_, event) -> event.status == EventStatus.APPROVED && event.startTime > now }
    }
}

/** Remembers which promotions were already announced, per account. */
interface ToldStore {
    fun told(userId: String): Set<String>
    fun markTold(userId: String, keys: Collection<String>)
}

class SharedPrefsToldStore(context: Context) : ToldStore {
    private val prefs = context.getSharedPreferences("waitlist_places", Context.MODE_PRIVATE)

    override fun told(userId: String): Set<String> = prefs.getStringSet(userId, emptySet()) ?: emptySet()

    override fun markTold(userId: String, keys: Collection<String>) {
        // A new set, because the one returned by getStringSet must not be changed
        prefs.edit().putStringSet(userId, told(userId) + keys).commit()
    }
}

/** Shows the "You got a place" message. Returns false if it couldn't be shown (notifications off). */
fun interface PlaceAnnouncer {
    fun announce(event: Event): Boolean
}

class NotificationPlaceAnnouncer(private val context: Context) : PlaceAnnouncer {
    override fun announce(event: Event): Boolean = ReminderNotifier.showWaitlistPlace(context, event)
}

/** Shared by the ViewModel (app open) and the worker (app closed), so both follow the same rules. */
class WaitlistPlaceChecker(
    private val store: ToldStore,
    private val announcer: PlaceAnnouncer,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    /** Synchronized: the ViewModel and the worker can run at the same moment, and must not both announce. */
    @Synchronized
    fun check(userId: String?, bookings: List<Booking>, events: List<Event>) {
        if (userId == null) return
        val toTell = WaitlistPlaceRules.toAnnounce(bookings, events, store.told(userId), clock())
        // Only remember the ones actually shown, so a student who turns notifications back on still hears
        val shown = toTell.filter { (_, event) -> announcer.announce(event) }
        if (shown.isNotEmpty()) store.markTold(userId, shown.map { (booking, _) -> WaitlistPlaceRules.key(booking) })
    }
}

/** Checks for new places every 15 minutes while the app is closed. */
class WaitlistPlaceWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as ScpdApplication).container
        val userId = container.bookingRepository.myId() ?: return Result.success() // logged out
        try {
            // The bookings listener may answer from the phone's cache first and from the server a moment later,
            // so listen briefly and check every answer; ToldStore stops the same place being announced twice.
            withTimeoutOrNull(LISTEN_MS) {
                container.bookingRepository.getMyBookings().collect { bookings ->
                    val promotedIds = bookings
                        .filter { it.fromWaitlist && it.status == BookingStatus.CONFIRMED }
                        .map { it.eventId }
                    if (promotedIds.isNotEmpty()) {
                        val events = container.eventRepository.getEventsByIds(promotedIds)
                        container.waitlistPlaceChecker.check(userId, bookings, events)
                    }
                }
            }
        } catch (e: Exception) {
            // Best effort: the next run, or opening the app, checks again
        }
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "waitlist_place_check"
        private const val LISTEN_MS = 20_000L

        /** KEEP: calling this every time the student home opens doesn't restart the 15-minute timer. */
        fun start(context: Context) {
            val request = PeriodicWorkRequestBuilder<WaitlistPlaceWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}