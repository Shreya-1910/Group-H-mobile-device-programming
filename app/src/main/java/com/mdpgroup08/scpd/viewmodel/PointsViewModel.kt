package com.mdpgroup08.scpd.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mdpgroup08.scpd.data.model.PointsEntry
import com.mdpgroup08.scpd.data.model.BookingStatus
import com.mdpgroup08.scpd.data.model.EventStatus
import com.mdpgroup08.scpd.data.model.AttendanceStatus
import com.mdpgroup08.scpd.data.network.NetworkMonitor
import com.mdpgroup08.scpd.data.repository.AuthRepository
import com.mdpgroup08.scpd.data.repository.PointsRepository
import com.mdpgroup08.scpd.data.repository.BookingRepository
import com.mdpgroup08.scpd.data.repository.EventRepository
import com.mdpgroup08.scpd.data.repository.AttendanceRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

data class PointsUiState(
    val isLoading: Boolean = true,
    val entries: List<PointsEntry> = emptyList(),
    val pending: List<PointsEntry> = emptyList(),
    val isOnline: Boolean = true,
    val lastUpdated: Long? = null,
    val error: String? = null
) {
    val total: Int get() = entries.sumOf { if (it.status == "REVERSED") -kotlin.math.abs(it.points) else if (it.status == "CREDITED") it.points else 0 }
    val categories: Map<String, Int> get() = entries.filter { it.status == "CREDITED" }
        .groupBy { it.category.ifBlank { "Other" } }.mapValues { (_, rows) -> rows.sumOf { it.points } }
}

class PointsViewModel(
    private val authRepository: AuthRepository,
    private val pointsRepository: PointsRepository,
    private val networkMonitor: NetworkMonitor,
    private val bookingRepository: BookingRepository,
    private val eventRepository: EventRepository,
    private val attendanceRepository: AttendanceRepository
) : ViewModel() {
    private val _uiState = MutableStateFlow(PointsUiState())
    val uiState: StateFlow<PointsUiState> = _uiState.asStateFlow()
    private var loadJob: kotlinx.coroutines.Job? = null

    init {
        viewModelScope.launch { networkMonitor.isOnline.collect { online -> _uiState.value = _uiState.value.copy(isOnline = online) } }
        loadPoints()
    }

    fun retry() {
        loadPoints()
    }

    private fun loadPoints() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            val uid = authRepository.currentUserId()
            if (uid == null) {
                _uiState.value = _uiState.value.copy(isLoading = false, error = "Sign in to load your points.")
                return@launch
            }
            pointsRepository.observeMyEntries(uid)
                .combine(networkMonitor.isOnline) { rows, online -> rows to online }
                .catch { error -> _uiState.value = _uiState.value.copy(isLoading = false, error = error.message ?: "Couldn't load points.") }
                .collect { (snapshot, online) ->
                    val rows = snapshot.entries
                    val creditedIds = rows.filter { it.status == "CREDITED" }.map { it.eventId }.toSet()
                    val pendingRows = runCatching {
                        bookingRepository.getMyBookings().first()
                            .filter { it.status == BookingStatus.CONFIRMED }
                            .mapNotNull { booking ->
                                val event = eventRepository.getEvent(booking.eventId).first() ?: return@mapNotNull null
                                if (event.id in creditedIds) return@mapNotNull null
                                if (event.status == EventStatus.CANCELLED) return@mapNotNull PointsEntry(
                                    studentId = uid, eventId = event.id, eventTitle = event.title,
                                    category = event.category.ifBlank { "Other" },
                                    points = event.approvedPoints ?: event.requestedPoints,
                                    status = "PENDING", reason = "Event cancelled", createdAt = event.endTime
                                )
                                val record = attendanceRepository.observeMyCheckIn(event.id, uid).first()
                                val reason = when (record?.status) {
                                    AttendanceStatus.PENDING -> "Waiting for check-in to sync"
                                    AttendanceStatus.NEEDS_REVIEW -> "Waiting for club decision"
                                    AttendanceStatus.VERIFIED -> if (System.currentTimeMillis() < event.endTime) "Waiting for the event to end" else null
                                    else -> null
                                } ?: return@mapNotNull null
                                PointsEntry(
                                    studentId = uid, eventId = event.id, eventTitle = event.title,
                                    category = event.category.ifBlank { "Other" },
                                    points = event.approvedPoints ?: event.requestedPoints,
                                    status = "PENDING", reason = reason, createdAt = event.endTime
                                )
                            }
                    }.getOrDefault(emptyList())
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        entries = rows,
                        pending = pendingRows,
                        isOnline = online,
                        lastUpdated = snapshot.lastServerUpdate,
                        error = null
                    )
                }
        }
    }
}
