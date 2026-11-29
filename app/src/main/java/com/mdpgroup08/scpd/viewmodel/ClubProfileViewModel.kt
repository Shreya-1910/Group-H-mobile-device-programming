package com.mdpgroup08.scpd.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mdpgroup08.scpd.data.model.EventStatus
import com.mdpgroup08.scpd.data.model.User
import com.mdpgroup08.scpd.data.repository.AuthRepository
import com.mdpgroup08.scpd.data.repository.EventRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ClubProfileUiState(
    val user: User? = null,
    val profileImageUri: String? = null,
    val unopenedCheckInCount: Int = 0,
    val completedCheckInCount: Int = 0,
    val isEditingName: Boolean = false,
    val editNameInput: String = "",
    val isLoading: Boolean = true
)

class ClubProfileViewModel(
    private val authRepository: AuthRepository,
    private val eventRepository: EventRepository,
    context: Context
) : ViewModel() {

    private val _uiState = MutableStateFlow(ClubProfileUiState())
    val uiState: StateFlow<ClubProfileUiState> = _uiState.asStateFlow()

    private val prefs = context.getSharedPreferences("club_profile_prefs", Context.MODE_PRIVATE)

    init {
        viewModelScope.launch {
            val currentUser = authRepository.currentUser()
            val userId = currentUser?.id ?: "default"
            val savedUri = prefs.getString("club_profile_image_uri_$userId", null)
            _uiState.update {
                it.copy(
                    user = currentUser,
                    profileImageUri = savedUri,
                    editNameInput = currentUser?.name ?: ""
                )
            }

            val clubId = currentUser?.clubId?.ifBlank { currentUser.id } ?: currentUser?.id ?: ""
            if (clubId.isNotBlank()) {
                eventRepository.getClubEvents(clubId).collect { events ->
                    val now = System.currentTimeMillis()
                    val approvedEvents = events.filter { it.status == EventStatus.APPROVED }
                    val unopened = approvedEvents.count { it.endTime > now }
                    val completed = approvedEvents.count { it.endTime <= now }

                    _uiState.update {
                        it.copy(
                            unopenedCheckInCount = unopened,
                            completedCheckInCount = completed,
                            isLoading = false
                        )
                    }
                }
            }
        }
    }

    fun onImageSelected(uri: Uri) {
        val uriString = uri.toString()
        val userId = _uiState.value.user?.id ?: "default"
        prefs.edit().putString("club_profile_image_uri_$userId", uriString).apply()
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
