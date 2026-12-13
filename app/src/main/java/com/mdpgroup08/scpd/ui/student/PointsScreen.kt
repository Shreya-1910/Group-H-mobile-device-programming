
package com.mdpgroup08.scpd.ui.student

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mdpgroup08.scpd.data.model.Appeal
import com.mdpgroup08.scpd.data.model.PointsEntry
import com.mdpgroup08.scpd.data.gamification.Gamification
import com.mdpgroup08.scpd.viewmodel.AppealViewModel
import com.mdpgroup08.scpd.viewmodel.AppViewModelProvider
import com.mdpgroup08.scpd.viewmodel.PointsViewModel
import java.text.DateFormat
import java.util.Date

private const val SEVEN_DAYS_MS = 7L * 24 * 60 * 60 * 1000

@Composable
fun PointsScreen(
    onBrowse: () -> Unit = {},
    viewModel: PointsViewModel = viewModel(
        factory = AppViewModelProvider.Factory
    ),
    appealViewModel: AppealViewModel = viewModel(
        factory = AppViewModelProvider.Factory
    )
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val appealState by appealViewModel.uiState.collectAsStateWithLifecycle()

    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        Text(
            "My Points",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold
        )

        Text(
            "Your s-CPD credits and progress",
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        appealState.message?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.primary
            )
        }

        appealState.error?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.error
            )
        }

        Spacer(Modifier.height(12.dp))

        if (!state.isOnline) {
            Text(
                text = if (
                    state.entries.isEmpty() &&
                    state.total == 0 &&
                    state.lastUpdated == null
                ) {
                    "Connect to the internet to load your points."
                } else {
                    "Offline — showing your last saved points."
                },
                color = MaterialTheme.colorScheme.tertiary,
                style = MaterialTheme.typography.bodyMedium
            )
        }

        state.lastUpdated?.let { timestamp ->
            Text(
                "Last updated ${
                    DateFormat.getDateTimeInstance().format(Date(timestamp))
                }",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (
                System.currentTimeMillis() - timestamp > SEVEN_DAYS_MS
            ) {
                Text(
                    "This saved points data is more than 7 days old and may be out of date. Connect to the internet to refresh it.",
                    color = MaterialTheme.colorScheme.tertiary,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        when {
            state.isLoading -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator()
                    Text("Loading your points...")
                }
            }

            state.error != null -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "Could not load your points.",
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.SemiBold
                    )

                    Text(
                        state.error.orEmpty(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    TextButton(
                        onClick = viewModel::retry
                    ) {
                        Text("Retry")
                    }
                }
            }

            else -> {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {

                    // S1: Complete points balance.
                    item {
                        Card(
                            Modifier.fillMaxWidth()
                        ) {
                            Column(
                                Modifier.padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    "TOTAL POINTS",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                Text(
                                    "${state.total} pts",
                                    style = MaterialTheme.typography.headlineLarge,
                                    fontWeight = FontWeight.Bold
                                )

                                Text(
                                    if (state.total == 0) {
                                        "Attend approved events and complete verified check-ins to earn points."
                                    } else {
                                        "Your total reflects credited points after any reversals."
                                    },
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }

                    item {
                        var showBadgeDetails by remember { mutableStateOf(false) }
                        val gamification = Gamification.calculate(
                            totalPoints = state.total,
                            creditedEntries = state.entries.count { it.status == "CREDITED" },
                            categoryTotals = state.categories
                        )
                        Card(Modifier.fillMaxWidth()) {
                            Column(
                                Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("Level and badges", style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold)
                                Text("${gamification.level.title} · ${state.total} points")
                                if (gamification.pointsToNext > 0) {
                                    LinearProgressIndicator(
                                        progress = { gamification.progressToNext },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Text("${gamification.pointsToNext} more points to ${Gamification.nextLevelTitle(gamification.level)}")
                                } else {
                                    Text("Highest level reached")
                                }
                                if (gamification.badges.isEmpty()) {
                                    Text("Earn points to unlock badges.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                } else {
                                    gamification.badges.forEach { badge ->
                                        Text("🏅 ${badge.name}: ${badge.description}")
                                    }
                                }
                                TextButton(onClick = { showBadgeDetails = true }) {
                                    Text("Learn more about badges")
                                }
                            }
                        }
                        if (showBadgeDetails) {
                            AlertDialog(
                                onDismissRequest = { showBadgeDetails = false },
                                title = { Text("Badge guide") },
                                text = {
                                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Gamification.badgeGuide.forEach { badge ->
                                            Column {
                                                Text(badge.name, fontWeight = FontWeight.SemiBold)
                                                Text(badge.description, style = MaterialTheme.typography.bodySmall)
                                            }
                                        }
                                        Text(
                                            "Badges are based on credited points and verified participation. Reversals recalculate your badges automatically.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                },
                                confirmButton = {
                                    TextButton(onClick = { showBadgeDetails = false }) { Text("Close") }
                                }
                            )
                        }
                    }

                    // S10: Progress towards the points target and category breakdown.
                    item {
                        val target = state.pointsTarget
                        val progress = target?.let { (state.total.toFloat() / it).coerceIn(0f, 1f) }
                        val percentage = progress?.let { (it * 100).toInt() }
                        val remaining = target?.let { (it - state.total).coerceAtLeast(0) }

                        Card(
                            Modifier.fillMaxWidth()
                        ) {
                            Column(
                                Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    "Progress and categories",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )

                                if (target == null || progress == null || remaining == null || percentage == null) {
                                    Text("No target set", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                } else {
                                    Text("Progress towards $target points", style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("${state.total} / $target pts", fontWeight = FontWeight.SemiBold)
                                        Text("$percentage%", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                    }
                                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(10.dp))
                                    Text(if (remaining > 0) "$remaining more points to reach your target."
                                        else "Congratulations! You have reached your points target.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }

                                Text(
                                    "Category breakdown",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )

                                if (state.categories.isEmpty()) {
                                    Text(
                                        "Category totals will appear when credits are earned.",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else {
                                    state.categories.toSortedMap().forEach {
                                            (category, points) ->

                                        Row(
                                            Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(category)

                                            Text(
                                                "$points pts",
                                                fontWeight = FontWeight.Medium
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // S3: Pending points and explanations.
                    if (state.pending.isNotEmpty()) {
                        item {
                            Text(
                                "Pending points",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )

                            Text(
                                "These points are not included in your total until attendance has been verified and the credit has been processed.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        items(
                            state.pending.sortedByDescending { it.createdAt },
                            key = { "pending_${it.eventId}" }
                        ) { pendingEntry ->

                            PointsHistoryItem(pendingEntry)

                            val waitingTime =
                                System.currentTimeMillis() -
                                        pendingEntry.createdAt

                            if (
                                waitingTime >= SEVEN_DAYS_MS &&
                                pendingEntry.reason != "Event cancelled"
                            ) {
                                Text(
                                    "This item has been pending for more than 7 days.",
                                    color = MaterialTheme.colorScheme.tertiary,
                                    style = MaterialTheme.typography.bodySmall
                                )

                                TextButton(
                                    onClick = {
                                        val intent = Intent(
                                            Intent.ACTION_SENDTO
                                        ).apply {
                                            data = Uri.parse("mailto:")

                                            putExtra(
                                                Intent.EXTRA_SUBJECT,
                                                "Pending s-CPD points for ${pendingEntry.eventTitle}"
                                            )

                                            putExtra(
                                                Intent.EXTRA_TEXT,
                                                "Please review my pending points for ${pendingEntry.eventTitle} (event ID: ${pendingEntry.eventId})."
                                            )
                                        }

                                        runCatching {
                                            context.startActivity(intent)
                                        }
                                    }
                                ) {
                                    Text("Contact s-CPD office")
                                }
                            }
                        }
                    }

                    // S2: Points history.
                    item {
                        Text(
                            "Points history",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    if (state.entries.isEmpty()) {
                        item {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    "No points history yet.",
                                    fontWeight = FontWeight.SemiBold
                                )

                                Text(
                                    "Browse approved events and complete verified check-ins to start earning points.",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                TextButton(
                                    onClick = onBrowse
                                ) {
                                    Text("Browse events")
                                }
                            }
                        }
                    } else {
                        items(
                            state.entries,
                            key = { it.id }
                        ) { entry ->

                            val appeal = appealState.appeals.firstOrNull {
                                it.targetType == "POINTS" &&
                                        it.targetId == entry.id
                            }

                            PointsHistoryItem(
                                entry = entry,
                                appeal = appeal,
                                onAppeal = { note ->
                                    appealViewModel.submit(
                                        "POINTS",
                                        entry.id,
                                        note
                                    )
                                }
                            )
                        }

                        state.historyPageError?.let { pageError ->
                            item {
                                Text(
                                    pageError,
                                    color = MaterialTheme.colorScheme.error
                                )

                                TextButton(
                                    onClick = viewModel::loadMoreHistory
                                ) {
                                    Text("Try again")
                                }
                            }
                        }

                        if (state.hasMoreHistory) {
                            item {
                                TextButton(
                                    onClick = viewModel::loadMoreHistory,
                                    enabled = !state.isLoadingMore
                                ) {
                                    Text(
                                        if (state.isLoadingMore) {
                                            "Loading..."
                                        } else {
                                            "Load 20 more"
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PointsHistoryItem(
    entry: PointsEntry,
    appeal: Appeal? = null,
    onAppeal: ((String) -> Unit)? = null
) {
    var appealNote by remember(entry.id) {
        mutableStateOf("")
    }

    Card(
        Modifier.fillMaxWidth()
    ) {
        Column(
            Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    entry.eventTitle.ifBlank { "Event" },
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )

                Text(
                    when (entry.status) {
                        "REVERSED" ->
                            "-${kotlin.math.abs(entry.points)}"

                        "PENDING" ->
                            "${entry.points} pending"

                        else ->
                            "+${entry.points}"
                    },
                    fontWeight = FontWeight.Bold
                )
            }

            Text(
                DateFormat.getDateInstance().format(Date(entry.createdAt)),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Text(
                entry.status.lowercase().replaceFirstChar {
                    it.uppercase()
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )

            if (entry.reason.isNotBlank()) {
                Text(
                    entry.reason,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Preserve the existing points appeal functionality.
            if (
                entry.status == "REVERSED" &&
                onAppeal != null
            ) {
                if (appeal == null) {
                    OutlinedTextField(
                        value = appealNote,
                        onValueChange = {
                            if (it.length <= 500) {
                                appealNote = it
                            }
                        },
                        label = {
                            Text("Appeal note (up to 500 characters)")
                        },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2
                    )

                    Text(
                        "${appealNote.length}/500",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    TextButton(
                        onClick = {
                            if (appealNote.isNotBlank()) {
                                onAppeal(appealNote.trim())
                            }
                        },
                        enabled = appealNote.isNotBlank()
                    ) {
                        Text("Appeal reversal")
                    }
                } else {
                    Text(
                        "Appeal status: ${
                            if (appeal.locallyQueued) {
                                "Saved on this phone · waiting to send"
                            } else {
                                appeal.status.name.lowercase()
                            }
                        }${
                            appeal.decisionReason?.let {
                                " · $it"
                            }.orEmpty()
                        }",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}
