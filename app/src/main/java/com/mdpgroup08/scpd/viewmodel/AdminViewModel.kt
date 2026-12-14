
package com.mdpgroup08.scpd.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mdpgroup08.scpd.data.model.Appeal
import com.mdpgroup08.scpd.data.model.Attendance
import com.mdpgroup08.scpd.data.model.OrganiserFlagAlert
import com.mdpgroup08.scpd.data.model.AuditEntry
import com.mdpgroup08.scpd.data.model.PointsHistoryItem
import com.mdpgroup08.scpd.data.model.User
import com.mdpgroup08.scpd.data.repository.AdminRepository
import com.mdpgroup08.scpd.data.repository.AppealRepository
import com.mdpgroup08.scpd.data.repository.AuthRepository
import com.mdpgroup08.scpd.data.repository.AttendanceRepository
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
    val attendanceFlags: List<Attendance> = emptyList(),
    val organiserFlagAlerts: List<OrganiserFlagAlert> = emptyList(),
    val attendanceFlagReasons: Map<String, String> = emptyMap(),

    // R5-S16: points and appeal history search.
    val pointsHistoryQuery: String = "",
    val pointsHistory: List<PointsHistoryItem> = emptyList(),
    val isPointsHistoryLoading: Boolean = false,
    val pointsHistoryError: String? = null,
    val hasSearchedPointsHistory: Boolean = false,

    val passcode2Fa: String = "",
    val is2FaVerified: Boolean = false,
    val targetId: String = "",
    val newRoleInput: String = "",
    val newRoleClubIdInput: String = "",
    val createClubEmail: String = "",
    val createClubPassword: String = "",
    val createClubId: String = "",
    val attendanceStudentId: String = "",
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
    private val appealRepository: AppealRepository,
    private val attendanceRepository: AttendanceRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(AdminUiState())
    val uiState: StateFlow<AdminUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            adminRepository.getAuditLogs().collect { logs ->
                _uiState.update {
                    it.copy(auditLogs = logs)
                }
            }
        }

        viewModelScope.launch {
            appealRepository.observePendingForAdmin().collect { appeals ->
                _uiState.update {
                    it.copy(appeals = appeals)
                }
            }
        }

        viewModelScope.launch {
            adminRepository.getFlaggedAccounts().collect { accounts ->
                _uiState.update {
                    it.copy(flaggedAccounts = accounts)
                }
            }
        }
        viewModelScope.launch {
            attendanceRepository.observePendingAttendanceFlags().collect { flags ->
                _uiState.update { it.copy(attendanceFlags = flags) }
            }
        }
        viewModelScope.launch {
            attendanceRepository.observeOrganiserFlagAlerts().collect { alerts ->
                _uiState.update { it.copy(organiserFlagAlerts = alerts) }
            }
        }
    }

    fun onAttendanceFlagReasonChange(flagId: String, value: String) {
        _uiState.update { it.copy(attendanceFlagReasons = it.attendanceFlagReasons + (flagId to value.take(500))) }
    }

    fun decideAttendanceFlag(flag: Attendance, approve: Boolean) {
        val reason = _uiState.value.attendanceFlagReasons[flag.id].orEmpty().trim()
        if (reason.length < 3) {
            _uiState.update { it.copy(errorMessage = "Enter a review reason of at least 3 characters.") }
            return
        }
        viewModelScope.launch {
            try {
                val adminId = authRepository.currentUserId().orEmpty()
                require(adminId.isNotBlank()) { "Sign in as an administrator." }
                attendanceRepository.decideAttendanceFlag(flag.eventId, flag.studentId, approve, reason, adminId)
                _uiState.update { it.copy(errorMessage = null, statusMessage = if (approve) "Attendance cleared" else "Attendance invalidated") }
            } catch (e: Exception) {
                _uiState.update { it.copy(errorMessage = e.message ?: "Couldn't save the attendance decision.") }
            }
        }
    }

    // R5-S16: Update the student ID or event ID search query.
    fun onPointsHistoryQueryChange(value: String) {
        _uiState.update {
            it.copy(
                pointsHistoryQuery = value,
                pointsHistory = emptyList(),
                pointsHistoryError = null,
                hasSearchedPointsHistory = false
            )
        }
    }

    // R5-S16: Search local Room history and existing Firebase history.
    fun searchPointsHistory() {
        val query = _uiState.value.pointsHistoryQuery.trim()

        if (query.isBlank()) {
            _uiState.update {
                it.copy(
                    pointsHistoryError = "Enter a student ID or event ID.",
                    pointsHistory = emptyList(),
                    hasSearchedPointsHistory = false
                )
            }
            return
        }

        if (_uiState.value.isPointsHistoryLoading) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isPointsHistoryLoading = true,
                    pointsHistoryError = null,
                    pointsHistory = emptyList(),
                    hasSearchedPointsHistory = false
                )
            }

            try {
                val results = adminRepository.searchPointsHistory(query)
                    .sortedByDescending { it.timestamp }

                _uiState.update {
                    it.copy(
                        isPointsHistoryLoading = false,
                        pointsHistory = results,
                        hasSearchedPointsHistory = true,
                        pointsHistoryError = null
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isPointsHistoryLoading = false,
                        pointsHistory = emptyList(),
                        hasSearchedPointsHistory = true,
                        pointsHistoryError = e.message
                            ?: "Unable to retrieve points history. Please try again."
                    )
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

    fun onAttendanceStudentIdChange(value: String) {
        _uiState.update {
            it.copy(attendanceStudentId = value, errorMessage = null)
        }
    }

    fun onReasonChange(value: String) {
        _uiState.update {
            it.copy(reason = value, errorMessage = null)
        }
    }

    fun onNewEndYearChange(value: String) {
        _uiState.update {
            it.copy(
                newEndYearInput = value.filter(Char::isDigit).take(4),
                errorMessage = null
            )
        }
    }

    fun onNewOrganiserEmailChange(value: String) {
        _uiState.update {
            it.copy(newOrganiserEmailInput = value, errorMessage = null)
        }
    }

    fun onNewRoleChange(value: String) {
        _uiState.update {
            it.copy(
                newRoleInput = value.uppercase(),
                errorMessage = null
            )
        }
    }

    fun onNewRoleClubIdChange(value: String) {
        _uiState.update {
            it.copy(newRoleClubIdInput = value, errorMessage = null)
        }
    }

    fun onCreateClubEmailChange(value: String) {
        _uiState.update {
            it.copy(createClubEmail = value, errorMessage = null)
        }
    }

    fun onCreateClubPasswordChange(value: String) {
        _uiState.update {
            it.copy(createClubPassword = value, errorMessage = null)
        }
    }

    fun onCreateClubIdChange(value: String) {
        _uiState.update {
            it.copy(createClubId = value, errorMessage = null)
        }
    }

    fun onAppealDecisionReason(id: String, value: String) {
        _uiState.update {
            it.copy(
                appealDecisionNotes = it.appealDecisionNotes + (id to value.take(500)),
                errorMessage = null
            )
        }
    }

    fun decideAppeal(id: String, grant: Boolean) {
        val state = _uiState.value

        if (state.isLoading) return

        if (state.appeals.none { it.id == id }) {
            _uiState.update {
                it.copy(errorMessage = "This appeal is no longer available.")
            }
            return
        }

        val decisionReason = state.appealDecisionNotes[id].orEmpty().trim()

        if (decisionReason.length < 3) {
            _uiState.update {
                it.copy(
                    errorMessage = "Add a decision reason of at least 3 characters."
                )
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

    // R5-S15: invalidate attendance and append reversals in shared Firestore.
    fun invalidateAttendance(
        eventId: String,
        studentId: String,
        reason: String
    ) {
        if (_uiState.value.isLoading) return

        val cleanEventId = eventId.trim()
        val cleanStudentId = studentId.trim()
        val cleanReason = reason.trim()

        if (cleanEventId.isBlank()) {
            _uiState.update {
                it.copy(errorMessage = "Event ID is required.")
            }
            return
        }

        if (cleanStudentId.isBlank()) {
            _uiState.update {
                it.copy(errorMessage = "Student ID is required.")
            }
            return
        }

        if (cleanReason.length < 3) {
            _uiState.update {
                it.copy(
                    errorMessage = "Enter an invalidation reason of at least 3 characters."
                )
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
                attendanceRepository.invalidateAttendance(
                    eventId = cleanEventId,
                    studentId = cleanStudentId,
                    reason = cleanReason
                )

                _uiState.update {
                    it.copy(
                        isLoading = false,
                        statusMessage = "Attendance invalidated in the shared record; any credited points were reversed.",
                        attendanceStudentId = ""
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = e.message
                            ?: "Could not invalidate the attendance record."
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

        if (
            newEmail.isBlank() ||
            !android.util.Patterns.EMAIL_ADDRESS.matcher(newEmail).matches()
        ) {
            _uiState.update {
                it.copy(
                    errorMessage = "Enter a valid new organiser email address."
                )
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

    fun changeUserRole() {
        val newRole = _uiState.value.newRoleInput.trim()

        if (newRole !in listOf("STUDENT", "CLUB", "ADMIN")) {
            _uiState.update {
                it.copy(errorMessage = "Role must be STUDENT, CLUB, or ADMIN")
            }
            return
        }

        val clubId = _uiState.value.newRoleClubIdInput.trim()
        if (newRole == "CLUB" && clubId.isBlank()) {
            _uiState.update {
                it.copy(errorMessage = "Club ID is required when changing a role to CLUB.")
            }
            return
        }

        executeAdminAction { adminUid, targetId, reason ->
            adminRepository.changeUserRole(
                adminUid = adminUid,
                targetUserId = targetId,
                newRole = newRole,
                reason = reason,
                verified2Step = true,
                clubId = clubId.takeIf { newRole == "CLUB" }
            )
            "User role changed to $newRole for account $targetId."
        }
    }

    fun createClubAccount() {
        val email = _uiState.value.createClubEmail.trim()
        val password = _uiState.value.createClubPassword.trim()
        val clubId = _uiState.value.createClubId.trim()

        if (email.isBlank() || password.isBlank() || clubId.isBlank()) {
            _uiState.update {
                it.copy(
                    errorMessage = "Email, password, and club ID are required."
                )
            }
            return
        }

        val reason = _uiState.value.reason.trim()

        if (reason.length < 3) {
            _uiState.update {
                it.copy(errorMessage = "Reason must be at least 3 characters.")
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
                val adminUid = authRepository.currentUserId() ?: adminUser?.id.orEmpty()
                if (adminUser?.role != "ADMIN" && adminUid.isBlank()) throw IllegalArgumentException("Admin required")
                
                adminRepository.createClubAccount(
                    adminUid = adminUid,
                    email = email,
                    password = password,
                    clubId = clubId,
                    reason = reason,
                    verified2Step = _uiState.value.is2FaVerified
                )

                _uiState.update {
                    it.copy(
                        isLoading = false,
                        statusMessage = "Club account created for $clubId.",
                        createClubEmail = "",
                        createClubPassword = "",
                        createClubId = "",
                        reason = ""
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = e.message
                            ?: "Failed to create club account"
                    )
                }
            }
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

                val msg = if (updated.isEmpty()) {
                    "Daily check completed. All student accounts are up to date."
                } else {
                    "Daily check completed. ${updated.size} account(s) updated."
                }

                _uiState.update {
                    it.copy(
                        isLoading = false,
                        statusMessage = msg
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
                it.copy(
                    errorMessage = "2-Step verification is required before acting."
                )
            }
            return
        }

        if (state.targetId.isBlank() || state.reason.isBlank()) {
            _uiState.update {
                it.copy(
                    errorMessage = "Target ID and reason are required for all admin actions."
                )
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
                val adminUid = authRepository.currentUserId() 
                    ?: authRepository.currentUser()?.id.orEmpty()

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

    fun clearMessages() {
        _uiState.update {
            it.copy(errorMessage = null, statusMessage = null)
        }
    }
}
