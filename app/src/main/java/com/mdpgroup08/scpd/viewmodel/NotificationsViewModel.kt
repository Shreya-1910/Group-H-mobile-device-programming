
package com.mdpgroup08.scpd.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mdpgroup08.scpd.data.model.AppNotification
import com.mdpgroup08.scpd.data.repository.AuthRepository
import com.mdpgroup08.scpd.data.repository.NotificationRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

data class NotificationsUiState(
    val isLoading: Boolean = true,
    val items: List<AppNotification> = emptyList(),
    val error: String? = null
) {
    val unreadCount: Int get() = items.count { !it.read }
}

class NotificationsViewModel(
    private val authRepository: AuthRepository,
    private val repository: NotificationRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(NotificationsUiState())
    val uiState: StateFlow<NotificationsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val uid = authRepository.currentUserId()

            if (uid == null) {
                _uiState.value = NotificationsUiState(
                    isLoading = false,
                    error = "Sign in to view notifications."
                )
                return@launch
            }

            repository.observeForUser(uid)
                .catch { e ->
                    _uiState.value = NotificationsUiState(
                        isLoading = false,
                        error = e.message ?: "Couldn't load notifications."
                    )
                }
                .collect { items ->
                    _uiState.value = NotificationsUiState(
                        isLoading = false,
                        items = items
                    )
                }
        }
    }

    fun markOpened(id: String) {
        viewModelScope.launch {
            runCatching {
                repository.markRead(id)
            }
        }
    }
}
