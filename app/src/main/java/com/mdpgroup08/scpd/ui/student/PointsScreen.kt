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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mdpgroup08.scpd.data.model.PointsEntry
import com.mdpgroup08.scpd.viewmodel.AppViewModelProvider
import com.mdpgroup08.scpd.viewmodel.PointsViewModel
import java.text.DateFormat
import java.util.Date

@Composable
fun PointsScreen(
    onBrowse: () -> Unit = {},
    viewModel: PointsViewModel = viewModel(factory = AppViewModelProvider.Factory)
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 16.dp)) {
        Text("My Points", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text("Your s-CPD credits and progress", color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                    items(state.pending, key = { "pending_${it.eventId}" }) { entry -> PointsHistoryItem(entry) }
                }
                item { Text("Points history", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
                if (state.entries.isEmpty()) {
                    item {
                        Text("No points yet. Browse approved events and check in to start earning.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = onBrowse) { Text("Browse events") }
                    }
                } else {
                    items(state.entries, key = { it.id }) { entry -> PointsHistoryItem(entry) }
                }
            }
        }
    }
}

@Composable
private fun PointsHistoryItem(entry: PointsEntry) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(entry.eventTitle.ifBlank { "Event" }, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(if (entry.status == "REVERSED") "-${kotlin.math.abs(entry.points)}" else "+${entry.points}", fontWeight = FontWeight.Bold)
            }
            Text(DateFormat.getDateInstance().format(Date(entry.createdAt)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(entry.status.lowercase().replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            if (entry.reason.isNotBlank()) Text(entry.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
