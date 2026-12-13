
package com.mdpgroup08.scpd.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mdpgroup08.scpd.data.model.Event
import com.mdpgroup08.scpd.data.model.EventStatus
import com.mdpgroup08.scpd.data.network.NetworkMonitor
import com.mdpgroup08.scpd.data.repository.AuthRepository
import com.mdpgroup08.scpd.data.repository.EventRepository
import com.mdpgroup08.scpd.data.repository.AdminRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ApprovalQueueUiState(
    val pendingEvents: List<Event> = emptyList(),
    val approvedUpcomingEvents: List<Event> = emptyList(),
    val isLoading: Boolean = true,
    val isOffline: Boolean = false,

    val selectedEventForApprove: Event? = null,
    val selectedEventForReject: Event? = null,
    val selectedEventForCorrection: Event? = null,

    val approvedPointsInput: String = "",
    val approveReasonInput: String = "",
    val rejectReasonInput: String = "",
    val correctedPointsInput: String = "",
    val correctionReasonInput: String = "",

    val approveError: String? = null,
    val rejectError: String? = null,
    val correctionError: String? = null,

    val isSaving: Boolean = false,
    val statusMessage: String? = null,
    val approvedTodayCount: Int = 0
)

class ApprovalQueueViewModel(
    private val eventRepository: EventRepository,
    private val authRepository: AuthRepository,
    private val networkMonitor: NetworkMonitor,
    private val adminRepository: AdminRepository? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(ApprovalQueueUiState())
    val uiState: StateFlow<ApprovalQueueUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            networkMonitor.isOnline.collect { online ->
                _uiState.update {
                    it.copy(isOffline = !online)
                }
            }
        }

        // Existing pending approval queue.
        viewModelScope.launch {
            eventRepository.getPendingEvents()
                .catch {
                    _uiState.update {
                        it.copy(isLoading = false)
                    }
                }
                .collect { events ->
                    val now = System.currentTimeMillis()
                    val zone = java.time.ZoneId.systemDefault()
                    val today = java.time.LocalDate.now(zone)

                    val (expired, activePending) = events.partition {
                        it.status == EventStatus.PENDING &&
                                it.startTime > 0 &&
                                it.startTime <= now
                    }

                    expired.forEach {
                        expireQuietly(it.id)
                    }

                    val sorted = activePending
                        .filter {
                            it.status == EventStatus.PENDING
                        }
                        .sortedWith(
                            compareByDescending<Event> { event ->
                                val due = ReviewDeadline.dueDate(
                                    event.submittedAt ?: event.createdAt,
                                    zone
                                )
                                today.isAfter(due)
                            }.thenBy {
                                it.submittedAt ?: it.createdAt
                            }
                        )

                    _uiState.update {
                        it.copy(
                            pendingEvents = sorted,
                            isLoading = false
                        )
                    }
                }
        }

        // Observe approved events that have not started yet.
        viewModelScope.launch {
            eventRepository.getApprovedUpcomingEvents()
                .catch { error ->
                    _uiState.update {
                        it.copy(
                            statusMessage = error.message
                                ?: "Unable to load approved upcoming events."
                        )
                    }
                }
                .collect { events ->
                    val now = System.currentTimeMillis()

                    val upcoming = events
                        .filter {
                            it.status == EventStatus.APPROVED &&
                                    it.startTime > now
                        }
                        .sortedBy {
                            it.startTime
                        }

                    _uiState.update {
                        it.copy(approvedUpcomingEvents = upcoming)
                    }
                }
        }

        // Existing approved-today audit count.
        if (adminRepository != null) {
            viewModelScope.launch {
                adminRepository.getAuditLogs().collect { logs ->
                    val todayCal = java.util.Calendar.getInstance()

                    val count = logs.count { entry ->
                        if (entry.action == "EVENT_APPROVED") {
                            val entryCal =
                                java.util.Calendar.getInstance().apply {
                                    timeInMillis = entry.timestamp
                                }

                            entryCal.get(java.util.Calendar.YEAR) ==
                                    todayCal.get(java.util.Calendar.YEAR) &&
                                    entryCal.get(java.util.Calendar.DAY_OF_YEAR) ==
                                    todayCal.get(java.util.Calendar.DAY_OF_YEAR)
                        } else {
                            false
                        }
                    }

                    _uiState.update {
                        it.copy(approvedTodayCount = count)
                    }
                }
            }
        }
    }

    private fun expireQuietly(eventId: String) {
        viewModelScope.launch {
            try {
                eventRepository.expire(eventId)
            } catch (_: Exception) {
            }
        }
    }

    // Approval functionality

    fun openApproveDialog(event: Event) {
        _uiState.update {
            it.copy(
                selectedEventForApprove = event,
                approvedPointsInput = event.requestedPoints.toString(),
                approveReasonInput = "",
                approveError = null
            )
        }
    }

    fun onApprovedPointsChange(value: String) =
        _uiState.update {
            it.copy(
                approvedPointsInput = value,
                approveError = null
            )
        }

    fun onApproveReasonChange(value: String) =
        _uiState.update {
            it.copy(
                approveReasonInput = value,
                approveError = null
            )
        }

    fun dismissApproveDialog() =
        _uiState.update {
            it.copy(
                selectedEventForApprove = null,
                approveError = null
            )
        }

    fun confirmApprove() {
        val state = _uiState.value
        val event = state.selectedEventForApprove ?: return

        if (
            event.startTime > 0 &&
            event.startTime <= System.currentTimeMillis()
        ) {
            _uiState.update {
                it.copy(
                    approveError = "This event has already started and cannot be approved."
                )
            }
            return
        }

        val points = state.approvedPointsInput.trim().toIntOrNull()

        if (points == null || points < 1) {
            _uiState.update {
                it.copy(approveError = "Points must be at least 1")
            }
            return
        }

        if (points > event.requestedPoints) {
            _uiState.update {
                it.copy(
                    approveError = "Approved points cannot exceed requested points (${event.requestedPoints})"
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                isSaving = true,
                approveError = null
            )
        }

        viewModelScope.launch {
            try {
                val adminUser = authRepository.currentUser()
                val adminUid = adminUser?.id ?: ""

                eventRepository.approve(
                    eventId = event.id,
                    approvedPoints = points,
                    note = state.approveReasonInput.ifBlank {
                        "Approved"
                    },
                    adminId = adminUid
                )

                _uiState.update {
                    it.copy(
                        isSaving = false,
                        selectedEventForApprove = null,
                        statusMessage = "Event '${event.title}' approved for $points points"
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        approveError = e.message
                            ?: "Couldn't save the decision. Check your connection."
                    )
                }
            }
        }
    }

    // Rejection functionality

    fun openRejectDialog(event: Event) {
        _uiState.update {
            it.copy(
                selectedEventForReject = event,
                rejectReasonInput = "",
                rejectError = null
            )
        }
    }

    fun onRejectReasonChange(value: String) =
        _uiState.update {
            it.copy(
                rejectReasonInput = value,
                rejectError = null
            )
        }

    fun dismissRejectDialog() =
        _uiState.update {
            it.copy(
                selectedEventForReject = null,
                rejectError = null
            )
        }

    fun confirmReject() {
        val state = _uiState.value
        val event = state.selectedEventForReject ?: return
        val reason = state.rejectReasonInput.trim()

        if (reason.isBlank()) {
            _uiState.update {
                it.copy(rejectError = "Reason is required")
            }
            return
        }

        _uiState.update {
            it.copy(
                isSaving = true,
                rejectError = null
            )
        }

        viewModelScope.launch {
            try {
                val adminUser = authRepository.currentUser()
                val adminUid = adminUser?.id ?: ""

                eventRepository.reject(
                    eventId = event.id,
                    reason = reason,
                    adminId = adminUid
                )

                _uiState.update {
                    it.copy(
                        isSaving = false,
                        selectedEventForReject = null,
                        statusMessage = "Event '${event.title}' rejected"
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        rejectError = e.message
                            ?: "Couldn't save the decision. Check your connection."
                    )
                }
            }
        }
    }

    // R5-S14: Correct approved event points before event starts.

    fun openCorrectionDialog(event: Event) {
        if (
            event.status != EventStatus.APPROVED ||
            event.startTime <= System.currentTimeMillis()
        ) {
            _uiState.update {
                it.copy(
                    statusMessage = "Only approved upcoming events can be corrected."
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                selectedEventForCorrection = event,
                correctedPointsInput = (
                        event.approvedPoints ?: event.requestedPoints
                        ).toString(),
                correctionReasonInput = "",
                correctionError = null,
                statusMessage = null
            )
        }
    }

    fun onCorrectedPointsChange(value: String) =
        _uiState.update {
            it.copy(
                correctedPointsInput = value,
                correctionError = null
            )
        }

    fun onCorrectionReasonChange(value: String) =
        _uiState.update {
            it.copy(
                correctionReasonInput = value,
                correctionError = null
            )
        }

    fun dismissCorrectionDialog() =
        _uiState.update {
            it.copy(
                selectedEventForCorrection = null,
                correctionError = null
            )
        }

    fun confirmCorrection() {
        val state = _uiState.value
        val event = state.selectedEventForCorrection ?: return

        if (state.isSaving) return

        if (
            event.status != EventStatus.APPROVED ||
            event.startTime <= System.currentTimeMillis()
        ) {
            _uiState.update {
                it.copy(
                    correctionError = "This event has already started or is no longer approved."
                )
            }
            return
        }

        val points = state.correctedPointsInput.trim().toIntOrNull()

        if (points == null || points !in 1..10) {
            _uiState.update {
                it.copy(
                    correctionError = "Points must be an integer between 1 and 10."
                )
            }
            return
        }

        if (points > event.requestedPoints) {
            _uiState.update {
                it.copy(
                    correctionError = "Points cannot exceed the requested value (${event.requestedPoints})."
                )
            }
            return
        }

        val reason = state.correctionReasonInput.trim()

        if (reason.length < 3) {
            _uiState.update {
                it.copy(
                    correctionError = "Please provide a correction reason of at least 3 characters."
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                isSaving = true,
                correctionError = null
            )
        }

        viewModelScope.launch {
            try {
                eventRepository.correctApprovedPoints(
                    eventId = event.id,
                    approvedPoints = points,
                    reason = reason
                )

                _uiState.update {
                    it.copy(
                        isSaving = false,
                        selectedEventForCorrection = null,
                        statusMessage = "Approved points for '${event.title}' corrected to $points in Firestore."
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        correctionError = e.message
                            ?: "Unable to save the points correction."
                    )
                }
            }
        }
    }
}
