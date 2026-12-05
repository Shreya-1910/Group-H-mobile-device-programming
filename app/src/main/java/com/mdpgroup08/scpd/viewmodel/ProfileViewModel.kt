package com.mdpgroup08.scpd.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mdpgroup08.scpd.data.model.User
import com.mdpgroup08.scpd.data.repository.AuthRepository
import com.mdpgroup08.scpd.data.repository.BookingRepository
import com.mdpgroup08.scpd.data.repository.EventRepository
import com.mdpgroup08.scpd.data.repository.PointsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

data class NotificationItemData(
    val title: String,
    val subtitle: String,
    val time: String
)

data class ProfileUiState(
    val user: User? = null,
    val profileImageUri: String? = null,
    val totalPoints: Int = 0,
    val upcomingEventReminder: NotificationItemData = NotificationItemData(
        title = "Upcoming event",
        subtitle = "No upcoming events",
        time = "None"
    ),
    val pointsAwardedNotification: NotificationItemData = NotificationItemData(
        title = "Points awarded",
        subtitle = "No points awarded yet",
        time = "None"
    ),
    val isEditingName: Boolean = false,
    val editNameInput: String = "",
    val isLoading: Boolean = true
)

class ProfileViewModel(
    private val authRepository: AuthRepository,
    private val bookingRepository: BookingRepository,
    private val eventRepository: EventRepository,
    private val pointsRepository: PointsRepository,
    context: Context
) : ViewModel() {

    private val _uiState = MutableStateFlow(ProfileUiState())
    val uiState: StateFlow<ProfileUiState> = _uiState.asStateFlow()

    private val prefs = context.getSharedPreferences("profile_prefs", Context.MODE_PRIVATE)

    init {
        viewModelScope.launch {
            val currentUser = authRepository.currentUser()
            val userId = currentUser?.id ?: authRepository.currentUserId() ?: ""
            val savedUri = prefs.getString("profile_image_uri_$userId", null)
            _uiState.update {
                it.copy(
                    user = currentUser,
                    profileImageUri = savedUri,
                    editNameInput = currentUser?.name ?: ""
                )
            }

            if (userId.isNotBlank()) {
                // Observe actual points entries for total points and recent points notification
                launch {
                    pointsRepository.observeMyEntries(userId).collect { snapshot ->
                        val entries = snapshot.entries
                        val calculatedTotalPoints = entries.sumOf {
                            if (it.status == "REVERSED") -abs(it.points)
                            else if (it.status == "CREDITED") it.points
                            else 0
                        }
                        val latestCredited = entries.firstOrNull { it.status == "CREDITED" }
                        val dateFormat = SimpleDateFormat("d MMM", Locale.getDefault())
                        val pointsNotification = if (latestCredited != null) {
                            NotificationItemData(
                                title = "Points awarded",
                                subtitle = "You earned ${latestCredited.points} points for '${latestCredited.eventTitle}'.",
                                time = dateFormat.format(Date(latestCredited.createdAt))
                            )
                        } else {
                            NotificationItemData(
                                title = "Points awarded",
                                subtitle = "No points awarded yet",
                                time = "None"
                            )
                        }

                        _uiState.update {
                            it.copy(
                                totalPoints = calculatedTotalPoints,
                                pointsAwardedNotification = pointsNotification,
                                isLoading = false
                            )
                        }
                    }
                }

                // Observe bookings for upcoming event reminders
                launch {
                    bookingRepository.getMyBookings().collect { bookings ->
                        val eventIds = bookings.map { it.eventId }
                        val events = if (eventIds.isNotEmpty()) eventRepository.getEventsByIds(eventIds) else emptyList()
                        val now = System.currentTimeMillis()
                        val dateFormat = SimpleDateFormat("EEE d MMM, h:mm a", Locale.getDefault())

                        val upcomingEvent = events.filter { it.startTime >= now }.minByOrNull { it.startTime }
                        val upcomingReminder = if (upcomingEvent != null) {
                            NotificationItemData(
                                title = "Upcoming event",
                                subtitle = "${upcomingEvent.title} starts ${dateFormat.format(Date(upcomingEvent.startTime))}.",
                                time = "Upcoming"
                            )
                        } else {
                            NotificationItemData(
                                title = "Upcoming event",
                                subtitle = "No upcoming events",
                                time = "None"
                            )
                        }

                        _uiState.update {
                            it.copy(
                                upcomingEventReminder = upcomingReminder,
                                isLoading = false
                            )
                        }
                    }
                }
            }
        }
    }

    fun onImageSelected(uri: Uri) {
        val uriString = uri.toString()
        val userId = _uiState.value.user?.id ?: "default"
        prefs.edit().putString("profile_image_uri_$userId", uriString).apply()
        _uiState.update { it.copy(profileImageUri = uriString) }
    }

    fun openEditNameDialog() {
        _uiState.update { it.copy(isEditingName = true, editNameInput = it.user?.name ?: "") }
    }

    fun onNameInputChange(input: String) {
        _uiState.update { it.copy(editNameInput = input) }
    }

    fun dismissEditNameDialog() {
        _uiState.update { it.copy(isEditingName = false) }
    }

    fun confirmNameChange() {
        val newName = _uiState.value.editNameInput.trim()
        if (newName.isBlank()) return
        viewModelScope.launch {
            try {
                authRepository.updateName(newName)
                val updatedUser = _uiState.value.user?.copy(name = newName)
                _uiState.update { it.copy(user = updatedUser, isEditingName = false) }
            } catch (e: Exception) {
                _uiState.update { it.copy(isEditingName = false) }
            }
        }
    }
}
