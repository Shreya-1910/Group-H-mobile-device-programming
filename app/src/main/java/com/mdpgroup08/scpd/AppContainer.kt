
package com.mdpgroup08.scpd

import android.content.Context
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.mdpgroup08.scpd.data.local.AppDatabase
import com.mdpgroup08.scpd.data.local.LocalR5PointsRepository
import com.mdpgroup08.scpd.data.local.PointsProcessingScheduler
import com.mdpgroup08.scpd.data.network.AndroidNetworkMonitor
import com.mdpgroup08.scpd.data.network.NetworkMonitor
import com.mdpgroup08.scpd.data.repository.AdminRepository
import com.mdpgroup08.scpd.data.repository.AttendanceRepository
import com.mdpgroup08.scpd.data.repository.FirebaseAttendanceRepository
import com.mdpgroup08.scpd.data.repository.AuthRepository
import com.mdpgroup08.scpd.data.repository.CheckInRepository
import com.mdpgroup08.scpd.data.repository.EventRepository
import com.mdpgroup08.scpd.data.repository.FirebaseAdminRepository
import com.mdpgroup08.scpd.data.repository.FirebaseAuthRepository
import com.mdpgroup08.scpd.data.repository.FirebaseEventRepository
import com.mdpgroup08.scpd.data.repository.KeystoreHelper
import com.mdpgroup08.scpd.data.repository.BookingRepository
import com.mdpgroup08.scpd.data.repository.FirebaseBookingRepository
import com.mdpgroup08.scpd.data.repository.FirebasePointsRepository
import com.mdpgroup08.scpd.data.repository.PointsRepository
import com.mdpgroup08.scpd.data.repository.FirebaseNotificationRepository
import com.mdpgroup08.scpd.data.repository.NotificationRepository
import com.mdpgroup08.scpd.data.repository.CheckInClaimRepository
import com.mdpgroup08.scpd.data.repository.AppealRepository
import com.mdpgroup08.scpd.data.repository.FirebaseAppealRepository
import com.mdpgroup08.scpd.reminders.NotificationPlaceAnnouncer
import com.mdpgroup08.scpd.reminders.ReminderScheduler
import com.mdpgroup08.scpd.reminders.SharedPrefsToldStore
import com.mdpgroup08.scpd.reminders.WaitlistPlaceChecker
import com.mdpgroup08.scpd.reminders.WaitlistPlaceWorker
import com.mdpgroup08.scpd.reminders.WorkManagerReminderScheduler

/**
 * Shared dependency container providing repositories,
 * database access and helpers to ViewModels.
 */
class AppContainer(context: Context) {

    private val auth: FirebaseAuth by lazy {
        FirebaseAuth.getInstance()
    }

    private val firestore: FirebaseFirestore by lazy {
        FirebaseFirestore.getInstance()
    }

    val keystoreHelper: KeystoreHelper by lazy {
        KeystoreHelper()
    }

    val deviceHelper: com.mdpgroup08.scpd.data.repository.DeviceHelper by lazy {
        com.mdpgroup08.scpd.data.repository.DeviceHelper(context)
    }

    val authRepository: AuthRepository by lazy {
        FirebaseAuthRepository(
            auth,
            firestore,
            keystoreHelper,
            deviceHelper,
            context.getSharedPreferences("auth_prefs", Context.MODE_PRIVATE)
        )
    }

    val eventRepository: EventRepository by lazy {
        FirebaseEventRepository(firestore)
    }

    val bookingRepository: BookingRepository by lazy {
        FirebaseBookingRepository(firestore, auth) {
            context.getSharedPreferences(
                CheckInRepository.SESSION_PREFS,
                Context.MODE_PRIVATE
            ).getString(CheckInRepository.LAST_ACCOUNT, null)
        }
    }

    val adminRepository: AdminRepository by lazy {
        FirebaseAdminRepository(firestore)
    }

    // Existing Firebase points repository — kept unchanged.
    val pointsRepository: PointsRepository by lazy {
        FirebasePointsRepository(firestore, context, localR5PointsRepository)
    }

    // New local Room repository for R5 points demonstration.
    val localR5PointsRepository: LocalR5PointsRepository by lazy {
        LocalR5PointsRepository(localR5PointsDao)
    }

    val notificationRepository: NotificationRepository by lazy {
        FirebaseNotificationRepository(firestore)
    }

    val checkInClaimRepository: CheckInClaimRepository by lazy {
        CheckInClaimRepository()
    }

    val appealRepository: AppealRepository by lazy {
        FirebaseAppealRepository(
            firestore,
            pendingAppealDao
        )
    }

    // Existing Firebase attendance repository — kept unchanged.
    val attendanceRepository: AttendanceRepository by lazy {
        FirebaseAttendanceRepository(firestore)
    }

    val networkMonitor: NetworkMonitor by lazy {
        AndroidNetworkMonitor(context)
    }

    // Local Room database.
    val appDatabase: AppDatabase by lazy {
        AppDatabase.get(context)
    }

    // Existing local check-in DAO.
    val checkInDao by lazy {
        appDatabase.checkInDao()
    }

    val pendingAppealDao by lazy {
        appDatabase.pendingAppealDao()
    }

    // New local R5 points DAO.
    val localR5PointsDao by lazy {
        appDatabase.localR5PointsDao()
    }

    // Repository for saving and retrieving offline check-ins.
    val checkInRepository: CheckInRepository by lazy {
        CheckInRepository(
            dao = checkInDao,
            context = context.applicationContext,
            auth = auth
        )
    }

    val reminderScheduler: ReminderScheduler by lazy {
        WorkManagerReminderScheduler(context)
    }

    // R2-S5 AC2: "You got a place" when a student is booked from the waitlist.
    val waitlistPlaceChecker: WaitlistPlaceChecker by lazy {
        WaitlistPlaceChecker(
            SharedPrefsToldStore(context),
            NotificationPlaceAnnouncer(context)
        )
    }

    /**
     * Starts the 15-minute background check for places from the waitlist.
     * Safe to call more than once.
     */
    fun startWaitlistPlaceChecks() = WaitlistPlaceWorker.start(appContext)

    /** Starts the connected client processor for ended verified events. */
    fun startPointsProcessingChecks() = PointsProcessingScheduler.start(appContext)

    private val appContext: Context = context.applicationContext
}
