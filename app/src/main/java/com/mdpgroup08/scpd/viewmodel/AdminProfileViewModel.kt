package com.mdpgroup08.scpd.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mdpgroup08.scpd.data.model.User
import com.mdpgroup08.scpd.data.repository.AdminRepository
import com.mdpgroup08.scpd.data.repository.AuthRepository
import com.mdpgroup08.scpd.data.repository.EventRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AdminProfileUiState(
    val user: User? = null,
    val profileImageUri: String? = null,
    val pendingEventsCount: Int = 0,
    val pendingAccountsCount: Int = 0,
    val isEditingName: Boolean = false,
    val editNameInput: String = "",
    val isLoading: Boolean = true
)

class AdminProfileViewModel(
    private val authRepository: AuthRepository,
    private val eventRepository: EventRepository,
    private val adminRepository: AdminRepository,
    context: Context
) : ViewModel() {

    private val _uiState = MutableStateFlow(AdminProfileUiState())
    val uiState: StateFlow<AdminProfileUiState> = _uiState.asStateFlow()

    private val prefs = context.getSharedPreferences("admin_profile_prefs", Context.MODE_PRIVATE)

    init {
        viewModelScope.launch {
            val currentUser = authRepository.currentUser()
            val userId = currentUser?.id ?: "default"
            val savedUri = prefs.getString("admin_profile_image_uri_$userId", null)
            _uiState.update {
                it.copy(
                    user = currentUser,
                    profileImageUri = savedUri,
                    editNameInput = currentUser?.name ?: ""
                )
            }

            // Observe pending events count
            launch {
                eventRepository.getPendingEvents().collect { events ->
                    _uiState.update { it.copy(pendingEventsCount = events.size) }
                }
            }

            // Observe pending / flagged accounts count
            launch {
                adminRepository.getFlaggedAccounts().collect { accounts ->
                    _uiState.update { it.copy(pendingAccountsCount = accounts.size) }
                }
            }
        }
    }

    fun onImageSelected(uri: Uri) {
        val uriString = uri.toString()
        val userId = _uiState.value.user?.id ?: "default"
        prefs.edit().putString("admin_profile_image_uri_$userId", uriString).apply()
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
