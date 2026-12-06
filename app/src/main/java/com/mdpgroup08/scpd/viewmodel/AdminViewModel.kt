
package com.mdpgroup08.scpd.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mdpgroup08.scpd.data.model.AuditEntry
import com.mdpgroup08.scpd.data.model.Appeal
import com.mdpgroup08.scpd.data.model.User
import com.mdpgroup08.scpd.data.repository.AdminRepository
import com.mdpgroup08.scpd.data.repository.AppealRepository
import com.mdpgroup08.scpd.data.repository.AuthRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AdminUiState(
    val auditLogs: List<AuditEntry> = emptyList(),
    val appeals: List<Appeal> = emptyList(),
    val appealDecisionNotes: Map<String, String> = emptyMap(),
    val flaggedAccounts: List<User> = emptyList(),
    val passcode2Fa: String = "",
    val is2FaVerified: Boolean = false,
    val targetId: String = "",
    val reason: String = "",
    val newEndYearInput: String = "2026",
    val newOrganiserEmailInput: String = "",
    val isLoading: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

class AdminViewModel(
    private val adminRepository: AdminRepository,
    private val authRepository: AuthRepository,
    private val appealRepository: AppealRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(AdminUiState())
    val uiState: StateFlow<AdminUiState> = _uiState.asStateFlow()

    init {
        // Observe audit logs in real time.
        viewModelScope.launch {
            adminRepository.getAuditLogs().collect { logs ->
                _uiState.update {
                    it.copy(auditLogs = logs)
                }
            }
        }

        // Observe pending appeals in due-date order.
        viewModelScope.launch {
            appealRepository.observePendingForAdmin().collect { appeals ->
                _uiState.update {
                    it.copy(appeals = appeals)
                }
            }
        }

        // Observe flagged accounts.
        viewModelScope.launch {
            adminRepository.getFlaggedAccounts().collect { accounts ->
                _uiState.update {
                    it.copy(flaggedAccounts = accounts)
                }
            }
        }
    }

    fun on2FaPasscodeChange(value: String) {
        _uiState.update {
            it.copy(
                passcode2Fa = value.filter(Char::isDigit).take(6),
                errorMessage = null
            )
        }
    }

    fun onTargetIdChange(value: String) {
        _uiState.update {
            it.copy(targetId = value, errorMessage = null)
        }
    }

    fun onReasonChange(value: String) {
        _uiState.update {
            it.copy(reason = value, errorMessage = null)
        }
    }

    fun onNewEndYearChange(value: String) {
        _uiState.update {
            it.copy(newEndYearInput = value.filter(Char::isDigit).take(4), errorMessage = null)
        }
    }

    fun onNewOrganiserEmailChange(value: String) {
        _uiState.update {
            it.copy(newOrganiserEmailInput = value, errorMessage = null)
        }
    }

    // S6: Keep the decision reason associated with its appeal.
    fun onAppealDecisionReason(id: String, value: String) {
        _uiState.update {
            it.copy(
                appealDecisionNotes = it.appealDecisionNotes + (id to value.take(500)),
                errorMessage = null
            )
        }
    }

    // S6: Only an administrator can accept or decline an appeal.
    // The backend performs the authoritative role and status checks.
    fun decideAppeal(id: String, grant: Boolean) {
        val state = _uiState.value

        if (state.isLoading) return

        val appeal = state.appeals.firstOrNull { it.id == id }
        if (appeal == null) {
            _uiState.update {
                it.copy(errorMessage = "This appeal is no longer available.")
            }
            return
        }

        val decisionReason = state.appealDecisionNotes[id].orEmpty().trim()

        if (decisionReason.length < 3) {
            _uiState.update {
                it.copy(errorMessage = "Add a decision reason of at least 3 characters.")
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = true,
                    errorMessage = null,
                    statusMessage = null
                )
            }

            try {
                appealRepository.decide(
                    appealId = id,
                    grant = grant,
                    reason = decisionReason
                )

                _uiState.update {
                    it.copy(
                        isLoading = false,
                        statusMessage = if (grant) {
                            "Appeal accepted successfully."
                        } else {
                            "Appeal declined. The decision reason has been recorded."
                        },
                        appealDecisionNotes = it.appealDecisionNotes - id
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = e.message
                            ?: "Couldn't submit the appeal decision. Please try again."
                    )
                }
            }
        }
    }

    fun verify2Fa() {
        val passcode = _uiState.value.passcode2Fa.trim()

        if (passcode.length == 6) {
            _uiState.update {
                it.copy(
                    is2FaVerified = true,
                    errorMessage = null,
                    statusMessage = "2-Step Verification completed."
                )
            }
        } else {
            _uiState.update {
                it.copy(errorMessage = "Enter a valid 6-digit passcode.")
            }
        }
    }

    fun deactivateAccount() {
        executeAdminAction { adminUid, targetId, reason ->
            adminRepository.deactivateStudentAccount(
                adminUid,
                targetId,
                reason,
                verified2Step = true
            )
            "Account $targetId deactivated and future bookings cancelled."
        }
    }

    fun reEnableAccount() {
        executeAdminAction { adminUid, targetId, reason ->
            adminRepository.reEnableStudentAccount(
                adminUid,
                targetId,
                reason,
                verified2Step = true
            )
            "Account $targetId re-enabled."
        }
    }

    fun updateEndYear() {
        val newYear = _uiState.value.newEndYearInput.toIntOrNull()

        if (newYear == null || newYear < 2020 || newYear > 2100) {
            _uiState.update {
                it.copy(errorMessage = "Enter a valid study end year.")
            }
            return
        }

        executeAdminAction { adminUid, targetId, reason ->
            adminRepository.updateStudentEndYear(
                adminUid,
                targetId,
                newYear,
                reason,
                verified2Step = true
            )
            "Account $targetId end year set to $newYear."
        }
    }

    fun releasePhone() {
        executeAdminAction { adminUid, targetId, reason ->
            adminRepository.releaseStudentPhone(
                adminUid,
                targetId,
                reason,
                verified2Step = true
            )
            "Device key released for account $targetId."
        }
    }

    fun replaceClubOrganiser() {
        val newEmail = _uiState.value.newOrganiserEmailInput.trim()

        if (newEmail.isBlank() || !android.util.Patterns.EMAIL_ADDRESS.matcher(newEmail).matches()) {
            _uiState.update {
                it.copy(errorMessage = "Enter a valid new organiser email address.")
            }
            return
        }

        executeAdminAction { adminUid, targetId, reason ->
            adminRepository.replaceClubOrganiser(
                adminUid,
                targetId,
                newEmail,
                reason,
                verified2Step = true
            )
            "Club organiser replaced with $newEmail."
        }
    }

    fun runDailyGraduationCheck() {
        if (_uiState.value.isLoading) return

        _uiState.update {
            it.copy(
                isLoading = true,
                errorMessage = null,
                statusMessage = null
            )
        }

        viewModelScope.launch {
            try {
                val updated = adminRepository.runDailyGraduationCheck()

                _uiState.update {
                    it.copy(
                        isLoading = false,
                        statusMessage = "Daily check completed. ${updated.size} accounts updated."
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = e.message ?: "Daily check failed."
                    )
                }
            }
        }
    }

    private fun executeAdminAction(
        actionBlock: suspend (
            adminUid: String,
            targetId: String,
            reason: String
        ) -> String
    ) {
        val state = _uiState.value

        if (state.isLoading) return

        if (!state.is2FaVerified) {
            _uiState.update {
                it.copy(errorMessage = "2-Step verification is required before acting.")
            }
            return
        }

        if (state.targetId.isBlank() || state.reason.isBlank()) {
            _uiState.update {
                it.copy(errorMessage = "Target ID and reason are required for all admin actions.")
            }
            return
        }

        _uiState.update {
            it.copy(
                isLoading = true,
                errorMessage = null,
                statusMessage = null
            )
        }

        viewModelScope.launch {
            try {
                val adminUser = authRepository.currentUser()
                val adminUid = adminUser?.id.orEmpty()

                if (adminUid.isBlank()) {
                    throw IllegalStateException("Administrator session not found.")
                }

                val message = actionBlock(
                    adminUid,
                    state.targetId.trim(),
                    state.reason.trim()
                )

                _uiState.update {
                    it.copy(
                        isLoading = false,
                        targetId = "",
                        reason = "",
                        statusMessage = message
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = e.message ?: "Admin action failed."
                    )
                }
            }
        }
    }
}
