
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
    val categoryTotals: Map<String, Int> = emptyMap()
) {
    val total: Int
        get() = totalPoints

    val categories: Map<String, Int>
        get() = categoryTotals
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
                _uiState.value = _uiState.value.copy(
                    isOnline = online
                )
            }
        }

        loadPoints()
    }

    fun retry() {
        loadPoints()
    }

    fun loadMoreHistory() {
        val state = _uiState.value

        if (!state.hasMoreHistory || state.isLoadingMore) {
            return
        }

        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isLoadingMore = true,
                historyPageError = null
            )

            try {
                val uid = authRepository.currentUserId()
                    ?: throw IllegalStateException(
                        "Sign in to load points history."
                    )

                val page = pointsRepository.loadNextPage(uid)

                val titles = runCatching {
                    eventRepository.getEventsByIds(
                        page.entries.map { it.eventId }
                    ).associate { it.id to it.title }
                }.getOrDefault(emptyMap())

                val current = _uiState.value

                val merged = (current.entries + page.entries)
                    .distinctBy { it.id }
                    .map { entry ->
                        entry.copy(
                            eventTitle = titles[entry.eventId]
                                ?.takeIf(String::isNotBlank)
                                ?: entry.eventTitle
                        )
                    }
                    .sortedByDescending { it.createdAt }

                _uiState.value = current.copy(
                    entries = merged,
                    hasMoreHistory = page.hasMore,
                    isLoadingMore = false,
                    historyPageError = null
                )

            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isLoadingMore = false,
                    historyPageError =
                        "Couldn't load more points history. Try again."
                )
            }
        }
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

            // Reset the state when the signed-in account changes.
            // This prevents another account's points from appearing.
            _uiState.value = PointsUiState(
                isOnline = _uiState.value.isOnline
            )

            pointsRepository.observeMyEntries(uid)
                .combine(networkMonitor.isOnline) { snapshot, online ->
                    snapshot to online
                }
                .catch { error ->

                    val current = _uiState.value
                    val online = networkMonitor.isOnline.value

                    // A saved timestamp also counts as previously loaded
                    // data, even when the student's confirmed balance is 0.
                    val hasPreviouslyLoadedData =
                        current.lastUpdated != null ||
                                current.entries.isNotEmpty() ||
                                current.totalPoints != 0 ||
                                current.categoryTotals.isNotEmpty()

                    if (hasPreviouslyLoadedData) {
                        // Preserve the cached balance and history if the
                        // Firestore listener fails while offline.
                        _uiState.value = current.copy(
                            isLoading = false,
                            isOnline = online,
                            error = null
                        )
                    } else {
                        // Do not display an unconfirmed zero balance when
                        // the student has never loaded their points.
                        _uiState.value = current.copy(
                            isLoading = false,
                            isOnline = online,
                            error = if (!online) {
                                "Connect to the internet to load your points."
                            } else {
                                error.message
                                    ?: "Couldn't load your points. Please try again."
                            }
                        )
                    }
                }
                .collect { (snapshot, online) ->

                    val rows = snapshot.entries

                    // No previously loaded data is available offline.
                    if (
                        !online &&
                        snapshot.isFromCache &&
                        snapshot.lastServerUpdate == null &&
                        rows.isEmpty()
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

                    // Use complete-ledger event IDs supplied by the repository.
                    val processedEventIds =
                        snapshot.processedEventIds

                    // Derive pending points from confirmed bookings
                    // and their attendance records.
                    val pendingRows = runCatching {
                        bookingRepository.getMyBookings()
                            .first()
                            .filter {
                                it.status == BookingStatus.CONFIRMED
                            }
                            .mapNotNull { booking ->

                                val event = eventRepository
                                    .getEvent(booking.eventId)
                                    .first()
                                    ?: return@mapNotNull null

                                if (event.id in processedEventIds) {
                                    return@mapNotNull null
                                }

                                if (
                                    event.status ==
                                    EventStatus.CANCELLED
                                ) {
                                    return@mapNotNull PointsEntry(
                                        studentId = uid,
                                        eventId = event.id,
                                        eventTitle = event.title,
                                        category = event.category.ifBlank {
                                            "Other"
                                        },
                                        points = event.approvedPoints
                                            ?: event.requestedPoints,
                                        status = "PENDING",
                                        reason = "Event cancelled",
                                        createdAt = event.endTime
                                    )
                                }

                                val record = attendanceRepository
                                    .observeMyCheckIn(event.id, uid)
                                    .first()

                                val reason = when (record?.status) {

                                    AttendanceStatus.PENDING ->
                                        "Waiting for check-in to sync"

                                    AttendanceStatus.NEEDS_REVIEW ->
                                        when (
                                            ReviewRules.whoDecides(
                                                record.reason
                                            )
                                        ) {
                                            ReviewRules.Who.CLUB,
                                            ReviewRules.Who.WAITING ->
                                                "Waiting for club decision"

                                            ReviewRules.Who.ADMIN ->
                                                "Waiting for s-CPD admin decision"
                                        }

                                    AttendanceStatus.VERIFIED ->
                                        if (
                                            System.currentTimeMillis() <
                                            event.endTime
                                        ) {
                                            "Waiting for the event to end"
                                        } else {
                                            "Waiting for points processing"
                                        }

                                    else -> null
                                } ?: return@mapNotNull null

                                val createdAt = when {
                                    record?.status ==
                                            AttendanceStatus.VERIFIED ->
                                        event.endTime

                                    record?.serverSubmittedAt != null ->
                                        record.serverSubmittedAt
                                            .toDate().time

                                    record != null &&
                                            record.submittedAt > 0 ->
                                        record.submittedAt

                                    else -> event.endTime
                                }

                                val elapsed = (
                                        System.currentTimeMillis() - createdAt
                                        ).coerceAtLeast(0L)

                                val reasonWithWait =
                                    if (
                                        record?.status ==
                                        AttendanceStatus.NEEDS_REVIEW ||
                                        reason ==
                                        "Waiting for points processing"
                                    ) {
                                        "$reason · waiting ${formatWait(elapsed)}"
                                    } else {
                                        reason
                                    }

                                PointsEntry(
                                    studentId = uid,
                                    eventId = event.id,
                                    eventTitle = event.title,
                                    category = event.category.ifBlank {
                                        "Other"
                                    },
                                    points = event.approvedPoints
                                        ?: event.requestedPoints,
                                    status = "PENDING",
                                    reason = reasonWithWait,
                                    createdAt = createdAt
                                )
                            }
                    }.getOrDefault(emptyList())

                    // Refresh event titles without changing ledger dates
                    // or credited/reversed point values.
                    val currentTitles = runCatching {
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

                    // Preserve previously loaded history pages when
                    // the live first-page listener receives an update.
                    val combinedRows = (
                            latestRows +
                                    _uiState.value.entries.filter { old ->
                                        latestRows.none { it.id == old.id }
                                    }
                            )
                        .distinctBy { it.id }
                        .sortedByDescending { it.createdAt }

                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        entries = combinedRows,
                        pending = pendingRows,
                        isOnline = online,
                        lastUpdated = snapshot.lastServerUpdate,
                        hasMoreHistory = snapshot.hasMore,
                        totalPoints = snapshot.totalPoints,
                        categoryTotals = snapshot.categoryTotals,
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

        return if (days > 0) {
            "${days}d ${hours}h"
        } else {
            "${hours}h"
        }
    }
}
