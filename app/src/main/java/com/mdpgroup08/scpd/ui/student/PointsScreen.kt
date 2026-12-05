package com.mdpgroup08.scpd.ui.student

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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mdpgroup08.scpd.data.model.PointsEntry
import com.mdpgroup08.scpd.viewmodel.AppViewModelProvider
import com.mdpgroup08.scpd.viewmodel.PointsViewModel
import com.mdpgroup08.scpd.viewmodel.AppealViewModel
import com.mdpgroup08.scpd.data.model.Appeal
import java.text.DateFormat
import java.util.Date
import android.content.Intent
import android.net.Uri

@Composable
fun PointsScreen(
    onBrowse: () -> Unit = {},
    viewModel: PointsViewModel = viewModel(factory = AppViewModelProvider.Factory),
    appealViewModel: AppealViewModel = viewModel(factory = AppViewModelProvider.Factory)
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val appealState by appealViewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 16.dp)) {
        Text("My Points", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text("Your s-CPD credits and progress", color = MaterialTheme.colorScheme.onSurfaceVariant)
        appealState.message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        appealState.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Spacer(Modifier.height(12.dp))
        if (!state.isOnline) {
            Text(
                if (state.entries.isEmpty() && state.lastUpdated == null) "Connect to the internet to load your points." else "Offline - showing your last saved points.",
                color = MaterialTheme.colorScheme.tertiary,
                style = MaterialTheme.typography.bodyMedium
            )
        }
        state.lastUpdated?.let {
            Text("Last updated ${DateFormat.getDateTimeInstance().format(Date(it))}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (System.currentTimeMillis() - it > 7L * 24 * 60 * 60 * 1000) {
                Text("This saved points data is more than 7 days old and may be out of date.", color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.bodySmall)
            }
        }
        when {
            state.isLoading -> CircularProgressIndicator()
            state.error != null -> Column {
                Text("Could not load your points. Try again", color = MaterialTheme.colorScheme.error)
                TextButton(onClick = viewModel::retry) { Text("Retry") }
            }
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(20.dp)) {
                            Text("TOTAL POINTS", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("${state.total} pts", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                            Text(if (state.total == 0) "Attend approved events and check in to earn points." else "Your confirmed attendance adds to this total.", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Progress and categories", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text("No target set", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (state.categories.isEmpty()) Text("Category totals will appear when credits are earned.")
                            state.categories.toSortedMap().forEach { (category, points) ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(category)
                                    Text("$points pts", fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                    }
                }
                if (state.pending.isNotEmpty()) {
                    item { Text("Pending points", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
                    items(state.pending, key = { "pending_${it.eventId}" }) {
                        PointsHistoryItem(it)
                        if (System.currentTimeMillis() - it.createdAt >= 7L * 24 * 60 * 60 * 1000) {
                            TextButton(onClick = {
                                val intent = Intent(Intent.ACTION_SENDTO).apply {
                                    data = Uri.parse("mailto:")
                                    putExtra(Intent.EXTRA_SUBJECT, "Pending s-CPD points for ${it.eventTitle}")
                                    putExtra(Intent.EXTRA_TEXT, "Please review my pending points for ${it.eventTitle} (event ID: ${it.eventId}).")
                                }
                                runCatching { context.startActivity(intent) }
                            }) { Text("Contact s-CPD office") }
                        }
                    }
                }
                item { Text("Points history", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
                if (state.entries.isEmpty()) {
                    item {
                        Text("No points yet. Browse approved events and check in to start earning.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = onBrowse) { Text("Browse events") }
                    }
                } else {
                    items(state.entries, key = { it.id }) { entry ->
                        val appeal = appealState.appeals.firstOrNull { it.targetType == "POINTS" && it.targetId == entry.id }
                        PointsHistoryItem(entry, appeal) { note -> appealViewModel.submit("POINTS", entry.id, note) }
                    }
                    state.historyPageError?.let { pageError -> item {
                        Text(pageError, color = MaterialTheme.colorScheme.error)
                    } }
                    if (state.hasMoreHistory) item {
                        TextButton(onClick = viewModel::loadMoreHistory, enabled = !state.isLoadingMore) {
                            Text(if (state.isLoadingMore) "Loading…" else "Load 20 more")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PointsHistoryItem(entry: PointsEntry, appeal: Appeal? = null, onAppeal: ((String) -> Unit)? = null) {
    var appealNote by remember(entry.id) { mutableStateOf("") }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(entry.eventTitle.ifBlank { "Event" }, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(if (entry.status == "REVERSED") "-${kotlin.math.abs(entry.points)}" else "+${entry.points}", fontWeight = FontWeight.Bold)
            }
            Text(DateFormat.getDateInstance().format(Date(entry.createdAt)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(entry.status.lowercase().replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            if (entry.reason.isNotBlank()) Text(entry.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (entry.status == "REVERSED" && onAppeal != null) {
                if (appeal == null) {
                    OutlinedTextField(
                        value = appealNote,
                        onValueChange = { if (it.length <= 500) appealNote = it },
                        label = { Text("Appeal note (up to 500 characters)") },
                        modifier = Modifier.fillMaxWidth(), minLines = 2
                    )
                    TextButton(onClick = { onAppeal(appealNote) }) { Text("Appeal reversal") }
                } else {
                    Text(
                        "Appeal status: ${if (appeal.locallyQueued) "saved on this phone · waiting to send" else appeal.status.name.lowercase()}${appeal.decisionReason?.let { " · $it" }.orEmpty()}",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}
