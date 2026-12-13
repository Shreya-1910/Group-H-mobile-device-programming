

package com.mdpgroup08.scpd.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mdpgroup08.scpd.data.attendance.ReviewRules
import com.mdpgroup08.scpd.data.model.AttendanceStatus
import com.mdpgroup08.scpd.data.model.BookingStatus
import com.mdpgroup08.scpd.data.model.EventStatus
import com.mdpgroup08.scpd.data.model.PointsEntry
import com.mdpgroup08.scpd.data.network.NetworkMonitor
import com.mdpgroup08.scpd.data.repository.AttendanceRepository
import com.mdpgroup08.scpd.data.repository.AuthRepository
import com.mdpgroup08.scpd.data.repository.BookingRepository
import com.mdpgroup08.scpd.data.repository.EventRepository
import com.mdpgroup08.scpd.data.repository.PointsRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onStart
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
    val historyPageError: String? = null,
    val totalPoints: Int = 0,
    val categoryTotals: Map<String, Int> = emptyMap(),
    val pointsTarget: Int? = null
) {
    val total: Int get() = totalPoints
    val categories: Map<String, Int> get() = categoryTotals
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

    private var loadJob: Job? = null

    init {
        viewModelScope.launch {
            networkMonitor.isOnline.collect { online ->
                _uiState.value = _uiState.value.copy(isOnline = online)
            }
        }
        loadPoints()
    }

    fun retry() {
        loadPoints()
    }

    private var displayedCount = 20
    private var history = emptyList<PointsEntry>()

    fun loadMoreHistory() {
        displayedCount += 20
        _uiState.value = _uiState.value.copy(
            entries = history.take(displayedCount),
            hasMoreHistory = history.size > displayedCount
        )
    }

    private fun loadPoints() {
        loadJob?.cancel()

        loadJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isLoading = true,
                error = null
            )

            val uid = authRepository.currentUserId()
            if (uid == null) {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = "Sign in to load your points."
                )
                return@launch
            }

            val pointsTarget = authRepository.currentUser()?.pointsTarget?.takeIf { it > 0 }

            _uiState.value = PointsUiState(
                isOnline = _uiState.value.isOnline,
                pointsTarget = pointsTarget
            )

            val attendance = attendanceRepository.observeMyCheckIns(uid)
                .catch { emit(emptyList()) }.onStart { emit(emptyList()) }
            combine(pointsRepository.observeMyEntries(uid), networkMonitor.isOnline, attendance,
                bookingRepository.getMyBookings().onStart { emit(emptyList()) }
            ) { snapshot, online, records, bookings ->
                Triple(snapshot, online, records.associateBy { it.eventId } to bookings)
            }
                .catch { error ->
                    val current = _uiState.value
                    val online = networkMonitor.isOnline.value

                    val hasPreviouslyLoadedData =
                        current.lastUpdated != null ||
                                current.entries.isNotEmpty() ||
                                current.totalPoints != 0 ||
                                current.categoryTotals.isNotEmpty()

                    _uiState.value = if (hasPreviouslyLoadedData) {
                        current.copy(
                            isLoading = false,
                            isOnline = online,
                            error = null
                        )
                    } else {
                        current.copy(
                            isLoading = false,
                            isOnline = online,
                            error = if (!online) {
                                "Connect to the internet to load your points."
                            } else {
                                "Could not load your points. Try again"
                            }
                        )
                    }
                }
                .collect { (snapshot, online, pendingData) ->

                    if (
                        !online &&
                        snapshot.isFromCache &&
                        snapshot.lastServerUpdate == null &&
                        snapshot.entries.isEmpty()
                    ) {
                        _uiState.value = _uiState.value.copy(
                            isLoading = false,
                            entries = emptyList(),
                            pending = emptyList(),
                            totalPoints = 0,
                            categoryTotals = emptyMap(),
                            lastUpdated = null,
                            isOnline = false,
                            error = "Connect to the internet to load your points."
                        )
                        return@collect
                    }

                    val refreshedSnapshot = snapshot
                    val rows = refreshedSnapshot.entries
                    val processedEventIds = refreshedSnapshot.processedEventIds

                    val pendingRows = runCatching {
                        pendingData.second
                            .filter { it.status == BookingStatus.CONFIRMED }
                            .mapNotNull { booking ->

                                val event = eventRepository
                                    .getEvent(booking.eventId)
                                    .first()
                                    ?: return@mapNotNull null

                                if (event.id in processedEventIds) {
                                    return@mapNotNull null
                                }

                                if (event.status == EventStatus.CANCELLED) {
                                    return@mapNotNull PointsEntry(
                                        studentId = uid,
                                        eventId = event.id,
                                        eventTitle = event.title,
                                        category = event.category.ifBlank { "Other" },
                                        points = event.approvedPoints ?: event.requestedPoints,
                                        status = "PENDING",
                                        reason = "Event cancelled",
                                        createdAt = event.endTime
                                    )
                                }

                                val record = pendingData.first[event.id]

                                val reason = when (record?.status) {
                                    AttendanceStatus.PENDING ->
                                        "Waiting for check-in to sync"

                                    AttendanceStatus.NEEDS_REVIEW ->
                                        when (ReviewRules.whoDecides(record.reason)) {
                                            ReviewRules.Who.CLUB,
                                            ReviewRules.Who.WAITING ->
                                                "Waiting for club decision"

                                            ReviewRules.Who.ADMIN ->
                                                "Waiting for s-CPD admin decision"
                                        }

                                    AttendanceStatus.VERIFIED ->
                                        if (System.currentTimeMillis() < event.endTime) {
                                            "Waiting for the event to end"
                                        } else {
                                            "Waiting for points processing"
                                        }

                                    else -> null
                                } ?: return@mapNotNull null

                                val createdAt = when {
                                    record?.status == AttendanceStatus.VERIFIED ->
                                        event.endTime

                                    record?.serverSubmittedAt != null ->
                                        record.serverSubmittedAt.toDate().time

                                    record != null && record.submittedAt > 0 ->
                                        record.submittedAt

                                    else -> event.endTime
                                }

                                val elapsed = (
                                        System.currentTimeMillis() - createdAt
                                        ).coerceAtLeast(0L)

                                val reasonWithWait =
                                    if (
                                        record?.status == AttendanceStatus.NEEDS_REVIEW ||
                                        reason == "Waiting for points processing"
                                    ) {
                                        "$reason · waiting ${formatWait(elapsed)}"
                                    } else {
                                        reason
                                    }

                                PointsEntry(
                                    studentId = uid,
                                    eventId = event.id,
                                    eventTitle = event.title,
                                    category = event.category.ifBlank { "Other" },
                                    points = event.approvedPoints ?: event.requestedPoints,
                                    status = "PENDING",
                                    reason = reasonWithWait,
                                    createdAt = createdAt
                                )
                            }
                    }.getOrDefault(emptyList())

                    val currentTitles = if (!online) emptyMap() else runCatching {
                        eventRepository.getEventsByIds(
                            rows.map { it.eventId }
                        ).associate { it.id to it.title }
                    }.getOrDefault(emptyMap())

                    val latestRows = rows.map { entry ->
                        entry.copy(
                            eventTitle = currentTitles[entry.eventId]
                                ?.takeIf(String::isNotBlank)
                                ?: entry.eventTitle
                        )
                    }

                    history = latestRows.distinctBy { it.id }.sortedByDescending { it.createdAt }
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        entries = history.take(displayedCount),
                        pending = pendingRows,
                        isOnline = online,
                        lastUpdated = refreshedSnapshot.lastServerUpdate,
                        hasMoreHistory = history.size > displayedCount,
                        totalPoints = refreshedSnapshot.totalPoints,
                        categoryTotals = refreshedSnapshot.categoryTotals,
                        pointsTarget = pointsTarget,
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
