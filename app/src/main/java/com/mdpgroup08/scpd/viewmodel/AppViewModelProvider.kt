
package com.mdpgroup08.scpd.viewmodel

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.lifecycle.createSavedStateHandle
import com.mdpgroup08.scpd.ScpdApplication

/**
 * Creates every ViewModel with its repositories.
 */
object AppViewModelProvider {

    val Factory: ViewModelProvider.Factory = viewModelFactory {

        initializer {
            LoginViewModel(
                scpdApplication().container.authRepository,
                scpdApplication().container.checkInRepository
            )
        }

        initializer {
            RegisterViewModel(
                scpdApplication().container.authRepository
            )
        }

        initializer {
            SessionViewModel(
                scpdApplication().container.authRepository,
                scpdApplication().container.appDatabase,
                scpdApplication().applicationContext
            )
        }

        initializer {
            val c = scpdApplication().container

            CreateEventViewModel(
                c.eventRepository,
                c.authRepository,
                c.networkMonitor
            )
        }

        initializer {
            val c = scpdApplication().container

            MyEventsViewModel(
                c.eventRepository,
                c.authRepository,
                c.networkMonitor
            )
        }

        initializer {
            val c = scpdApplication().container

            AdminViewModel(
                c.adminRepository,
                c.authRepository,
                c.appealRepository,
                c.attendanceRepository
            )
        }

        initializer {
            val c = scpdApplication().container

            ApprovalQueueViewModel(
                c.eventRepository,
                c.authRepository,
                c.networkMonitor,
                c.adminRepository
            )
        }

        // Offline check-in ViewModel
        initializer {
            val c = scpdApplication().container

            CheckInViewModel(
                c.checkInRepository
            )
        }

        initializer {
            val c = scpdApplication().container

            AdminApprovalViewModel(
                c.eventRepository,
                c.authRepository,
                c.networkMonitor
            )
        }

        initializer {
            val c = scpdApplication().container

            MarketplaceViewModel(
                c.eventRepository,
                c.networkMonitor
            )
        }

        initializer {
            val c = scpdApplication().container

            EventDetailsViewModel(
                createSavedStateHandle(),
                c.eventRepository,
                c.bookingRepository,
                c.networkMonitor
            )
        }

        initializer {
            val c = scpdApplication().container

            StudentRemindersViewModel(
                c.bookingRepository,
                c.eventRepository,
                c.reminderScheduler,
                placeChecker = c.waitlistPlaceChecker,
                startBackgroundChecks = {
                    c.startWaitlistPlaceChecks()
                }
            )
        }

        initializer {
            val c = scpdApplication().container

            StudentEventsViewModel(
                c.bookingRepository,
                c.eventRepository,
                c.networkMonitor,
                attendanceRepository = c.attendanceRepository,
                authRepository = c.authRepository
            )
        }

        initializer {
            val c = scpdApplication().container

            ForYouViewModel(
                c.eventRepository,
                c.bookingRepository
            )
        }

        initializer {
            val c = scpdApplication().container

            PointsViewModel(
                c.authRepository,
                c.pointsRepository,
                c.networkMonitor,
                c.bookingRepository,
                c.eventRepository,
                c.attendanceRepository
            )
        }

        initializer {
            val c = scpdApplication().container

            NotificationsViewModel(
                c.authRepository,
                c.notificationRepository
            )
        }

        initializer {
            val c = scpdApplication().container

            AppealViewModel(
                c.authRepository,
                c.appealRepository,
                c.networkMonitor,
                scpdApplication().applicationContext
            )
        }

        // Secure check-in (R3, R4)
        initializer {
            val c = scpdApplication().container

            ClubCheckInViewModel(
                c.eventRepository,
                c.authRepository
            )
        }

        initializer {
            val c = scpdApplication().container

            ShowCodeViewModel(
                createSavedStateHandle(),
                c.eventRepository,
                c.attendanceRepository,
                c.authRepository,
                c.networkMonitor
            )
        }

        initializer {
            val c = scpdApplication().container

            AttendanceViewModel(
                createSavedStateHandle(),
                c.eventRepository,
                c.attendanceRepository,
                c.authRepository,
                c.networkMonitor,
                c.pointsRepository
            )
        }

        initializer {
            val c = scpdApplication().container

            StudentCheckInViewModel(
                c.bookingRepository,
                c.eventRepository,
                c.attendanceRepository,
                c.authRepository,
                c.networkMonitor,
                deviceId = {
                    c.deviceHelper.getDeviceId()
                },
                checkInRepository = c.checkInRepository,
                appContext = scpdApplication().applicationContext,
                claimRepository = c.checkInClaimRepository
            )
        }

        initializer {
            val c = scpdApplication().container

            ProfileViewModel(
                c.authRepository,
                c.bookingRepository,
                c.eventRepository,
                c.pointsRepository,
                scpdApplication().applicationContext
            )
        }

        initializer {
            val c = scpdApplication().container

            AdminProfileViewModel(
                c.authRepository,
                c.eventRepository,
                c.adminRepository,
                scpdApplication().applicationContext
            )
        }

        initializer {
            val c = scpdApplication().container

            ClubProfileViewModel(
                c.authRepository,
                c.eventRepository,
                scpdApplication().applicationContext
            )
        }
    }
}

/**
 * Gets our ScpdApplication inside an initializer.
 */
fun CreationExtras.scpdApplication(): ScpdApplication =
    this[
        ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY
    ] as ScpdApplication
