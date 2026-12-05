package com.mdpgroup08.scpd.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mdpgroup08.scpd.data.model.PointsEntry
import com.mdpgroup08.scpd.data.model.BookingStatus
import com.mdpgroup08.scpd.data.model.EventStatus
import com.mdpgroup08.scpd.data.model.AttendanceStatus
import com.mdpgroup08.scpd.data.attendance.ReviewRules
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
    val error: String? = null,
    val hasMoreHistory: Boolean = false,
    val isLoadingMore: Boolean = false,
    val historyPageError: String? = null
) {
    val total: Int get() = entries.sumOf { if (it.status == "REVERSED") -kotlin.math.abs(it.points) else if (it.status == "CREDITED") it.points else 0 }
    val categories: Map<String, Int> get() = entries
        .filter { it.status == "CREDITED" || it.status == "REVERSED" }
        .groupBy { it.category.ifBlank { "Other" } }
        .mapValues { (_, rows) -> rows.sumOf { if (it.status == "REVERSED") -kotlin.math.abs(it.points) else it.points } }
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

    fun loadMoreHistory() {
        val state = _uiState.value
        if (!state.hasMoreHistory || state.isLoadingMore) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoadingMore = true, historyPageError = null)
            try {
                val uid = authRepository.currentUserId() ?: throw IllegalStateException("Sign in to load points history.")
                val page = pointsRepository.loadNextPage(uid)
                val titles = runCatching { eventRepository.getEventsByIds(page.entries.map { it.eventId }).associate { it.id to it.title } }
                    .getOrDefault(emptyMap())
                val current = _uiState.value
                val merged = (current.entries + page.entries)
                    .distinctBy { it.id }
                    .map { entry -> entry.copy(eventTitle = titles[entry.eventId]?.takeIf(String::isNotBlank) ?: entry.eventTitle) }
                    .sortedByDescending { it.createdAt }
                _uiState.value = current.copy(entries = merged, hasMoreHistory = page.hasMore, isLoadingMore = false)
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isLoadingMore = false,
                    historyPageError = "Couldn't load more points history. Try again."
                )
            }
        }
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
            // Never carry the previous account's rows into this account's listener.
            _uiState.value = PointsUiState(isOnline = _uiState.value.isOnline)
            pointsRepository.observeMyEntries(uid)
                .combine(networkMonitor.isOnline) { rows, online -> rows to online }
                .catch { error -> _uiState.value = _uiState.value.copy(isLoading = false, error = error.message ?: "Couldn't load points.") }
                .collect { (snapshot, online) ->
                    val rows = snapshot.entries
                    if (!online && snapshot.isFromCache && snapshot.lastServerUpdate == null && rows.isEmpty()) {
                        _uiState.value = _uiState.value.copy(
                            isLoading = false,
                            entries = emptyList(),
                            pending = emptyList(),
                            lastUpdated = null,
                            isOnline = false,
                            error = "Could not load your points. Try again"
                        )
                        return@collect
                    }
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
                                    AttendanceStatus.NEEDS_REVIEW -> when (ReviewRules.whoDecides(record.reason)) {
                                        ReviewRules.Who.CLUB, ReviewRules.Who.WAITING -> "Waiting for club decision"
                                        ReviewRules.Who.ADMIN -> "Waiting for s-CPD admin decision"
                                    }
                                    AttendanceStatus.VERIFIED -> if (System.currentTimeMillis() < event.endTime) "Waiting for the event to end" else "Waiting for points processing"
                                    else -> null
                                } ?: return@mapNotNull null
                                val createdAt = when {
                                    record?.status == AttendanceStatus.VERIFIED -> event.endTime
                                    record?.serverSubmittedAt != null -> record.serverSubmittedAt.toDate().time
                                    record != null && record.submittedAt > 0 -> record.submittedAt
                                    else -> event.endTime
                                }
                                val elapsed = (System.currentTimeMillis() - createdAt).coerceAtLeast(0L)
                                val reasonWithWait = if (record?.status == AttendanceStatus.NEEDS_REVIEW || reason == "Waiting for points processing") {
                                    "$reason · waiting ${formatWait(elapsed)}"
                                } else reason
                                PointsEntry(
                                    studentId = uid, eventId = event.id, eventTitle = event.title,
                                    category = event.category.ifBlank { "Other" },
                                    points = event.approvedPoints ?: event.requestedPoints,
                                    status = "PENDING", reason = reasonWithWait, createdAt = createdAt
                                )
                            }
                    }.getOrDefault(emptyList())
                    val currentTitles = runCatching {
                        eventRepository.getEventsByIds(rows.map { it.eventId }).associate { it.id to it.title }
                    }.getOrDefault(emptyMap())
                    val latestRows = rows.map { entry ->
                        entry.copy(eventTitle = currentTitles[entry.eventId]?.takeIf(String::isNotBlank) ?: entry.eventTitle)
                    }
                    val combinedRows = (latestRows + _uiState.value.entries.filter { old -> latestRows.none { it.id == old.id } })
                        .sortedByDescending { it.createdAt }
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        entries = combinedRows,
                        pending = pendingRows,
                        isOnline = online,
                        lastUpdated = snapshot.lastServerUpdate,
                        hasMoreHistory = snapshot.hasMore,
                        isLoadingMore = false,
                        historyPageError = null,
                        error = null
                    )
                }
        }
    }

    private fun formatWait(elapsedMs: Long): String {
        val days = elapsedMs / (24L * 60 * 60 * 1000)
        val hours = (elapsedMs / (60L * 60 * 1000)) % 24
        return if (days > 0) "${days}d ${hours}h" else "${hours}h"
    }
}
