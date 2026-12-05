
package com.mdpgroup08.scpd.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mdpgroup08.scpd.data.local.CheckInSyncScheduler
import com.mdpgroup08.scpd.data.model.Appeal
import com.mdpgroup08.scpd.data.repository.AppealRepository
import com.mdpgroup08.scpd.data.repository.AuthRepository
import com.mdpgroup08.scpd.data.network.NetworkMonitor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AppealUiState(
    val appeals: List<Appeal> = emptyList(),
    val submittingTarget: String? = null,
    val message: String? = null,
    val error: String? = null
)

class AppealViewModel(
    private val authRepository: AuthRepository,
    private val repository: AppealRepository,
    private val networkMonitor: NetworkMonitor,
    private val context: Context
) : ViewModel() {

    private val _uiState = MutableStateFlow(AppealUiState())
    val uiState: StateFlow<AppealUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val uid = authRepository.currentUserId() ?: return@launch

            repository.observeForStudent(uid)
                .catch { e ->
                    _uiState.update {
                        it.copy(
                            error = e.message ?: "Couldn't load your appeals."
                        )
                    }
                }
                .collect { appeals ->
                    _uiState.update {
                        it.copy(appeals = appeals)
                    }
                }
        }
    }

    fun appealFor(type: String, id: String): Appeal? =
        _uiState.value.appeals.firstOrNull {
            it.targetType == type && it.targetId == id
        }

    fun submit(type: String, id: String, note: String) {
        if (note.isBlank() || note.length > 500) {
            _uiState.update {
                it.copy(
                    error = "Add a note of up to 500 characters.",
                    message = null
                )
            }
            return
        }

        val target = "$type:$id"

        if (appealFor(type, id) != null) {
            _uiState.update {
                it.copy(
                    error = "You have already appealed this record. Status: ${
                        appealFor(type, id)?.status?.name?.lowercase()
                    }."
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    submittingTarget = target,
                    error = null,
                    message = null
                )
            }

            try {
                val uid = authRepository.currentUserId()
                    ?: throw IllegalStateException("Sign in to submit an appeal.")

                val sent = repository.submit(
                    uid,
                    type,
                    id,
                    note,
                    networkMonitor.isOnline.value
                )

                if (!sent) {
                    CheckInSyncScheduler.enqueue(context)
                }

                _uiState.update {
                    it.copy(
                        submittingTarget = null,
                        message = if (sent) {
                            "Appeal sent to the s-CPD admin."
                        } else {
                            "Appeal saved on this phone and will send when you reconnect."
                        }
                    )
                }
            } catch (e: Exception) {
                val message = e.message.orEmpty()

                _uiState.update {
                    it.copy(
                        submittingTarget = null,
                        error = when {
                            "deadline-exceeded" in message ||
                                "deadline_exceeded" in message ->
                                "The appeal period has ended."

                            "already-exists" in message ||
                                "already_exists" in message ->
                                "You have already appealed this record."

                            else -> message.ifBlank {
                                "Couldn't send the appeal. Try again."
                            }
                        }
                    )
                }
            }
        }
    }
}
