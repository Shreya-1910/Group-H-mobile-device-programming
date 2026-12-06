
package com.mdpgroup08.scpd.ui.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mdpgroup08.scpd.data.model.Event
import com.mdpgroup08.scpd.viewmodel.AppViewModelProvider
import com.mdpgroup08.scpd.viewmodel.ApprovalQueueViewModel
import com.mdpgroup08.scpd.viewmodel.ReviewDeadline
import java.text.SimpleDateFormat
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

@Composable
fun SummaryCard(
    title: String,
    count: Int,
    countColor: Color,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier.padding(12.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.Start
        ) {
            Text(
                text = count.toString(),
                color = countColor,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun ApprovalQueueScreen(
    viewModel: ApprovalQueueViewModel = viewModel(
        factory = AppViewModelProvider.Factory
    )
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        Text(
            "Approval Queue",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 16.dp, top = 16.dp)
        )

        Text(
            "Admin Console",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, bottom = 16.dp)
        )

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SummaryCard(
                title = "Pending",
                count = state.pendingEvents.size,
                countColor = Color(0xFFE65100),
                modifier = Modifier.weight(1f)
            )

            SummaryCard(
                title = "Approved today",
                count = state.approvedTodayCount,
                countColor = Color(0xFF2E7D32),
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (state.isOffline) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .testTag("offline_banner")
            ) {
                Text(
                    "You're offline. You can review the queue, but approving, rejecting and correcting points need a connection.",
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        state.statusMessage?.let { message ->
            Text(
                message,
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }

        if (state.isLoading) {
            Box(
                Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Existing pending approval queue.
                item {
                    Text(
                        "Pending Events",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (state.pendingEvents.isEmpty()) {
                    item {
                        Text(
                            "No events are currently waiting for approval.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    }
                } else {
                    items(
                        state.pendingEvents,
                        key = { it.id }
                    ) { event ->
                        PendingEventCard(
                            event = event,
                            isOffline = state.isOffline,
                            isSaving = state.isSaving,
                            onApprove = {
                                viewModel.openApproveDialog(event)
                            },
                            onReject = {
                                viewModel.openRejectDialog(event)
                            }
                        )
                    }
                }

                // R5-S14: Approved upcoming events and point correction.
                item {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Approved Upcoming Events",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Correct approved points before an event starts.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (state.approvedUpcomingEvents.isEmpty()) {
                    item {
                        Text(
                            "No approved upcoming events available for correction.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    }
                } else {
                    items(
                        state.approvedUpcomingEvents,
                        key = { "approved_${it.id}" }
                    ) { event ->
                        ApprovedEventCard(
                            event = event,
                            isOffline = state.isOffline,
                            isSaving = state.isSaving,
                            onCorrect = {
                                viewModel.openCorrectionDialog(event)
                            }
                        )
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(100.dp))
                }
            }
        }
    }

    // Existing approval dialog.
    state.selectedEventForApprove?.let { event ->
        AlertDialog(
            onDismissRequest = viewModel::dismissApproveDialog,
            title = { Text("Approve event") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Requested points: ${event.requestedPoints}")

                    OutlinedTextField(
                        value = state.approvedPointsInput,
                        onValueChange = viewModel::onApprovedPointsChange,
                        label = { Text("Approved points") },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = state.approveReasonInput,
                        onValueChange = viewModel::onApproveReasonChange,
                        label = { Text("Note / Reason (Optional)") },
                        modifier = Modifier.fillMaxWidth()
                    )

                    state.approveError?.let { error ->
                        Text(
                            error,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = viewModel::confirmApprove,
                    enabled = !state.isSaving && !state.isOffline
                ) {
                    Text("Approve")
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissApproveDialog) {
                    Text("Cancel")
                }
            }
        )
    }

    // Existing rejection dialog.
    state.selectedEventForReject?.let { event ->
        AlertDialog(
            onDismissRequest = viewModel::dismissRejectDialog,
            title = { Text("Reject event") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Event: ${event.title}")

                    OutlinedTextField(
                        value = state.rejectReasonInput,
                        onValueChange = viewModel::onRejectReasonChange,
                        label = { Text("Reason for rejection (Required)") },
                        modifier = Modifier.fillMaxWidth()
                    )

                    state.rejectError?.let { error ->
                        Text(
                            error,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = viewModel::confirmReject,
                    enabled = !state.isSaving && !state.isOffline,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text("Reject")
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissRejectDialog) {
                    Text("Cancel")
                }
            }
        )
    }

    // R5-S14 correction dialog.
    state.selectedEventForCorrection?.let { event ->
        AlertDialog(
            onDismissRequest = viewModel::dismissCorrectionDialog,
            title = {
                Text("Correct approved points")
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        event.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )

                    Text(
                        "Currently approved: ${event.approvedPoints ?: "Not set"} points"
                    )

                    Text(
                        "Originally requested: ${event.requestedPoints} points"
                    )

                    OutlinedTextField(
                        value = state.correctedPointsInput,
                        onValueChange = viewModel::onCorrectedPointsChange,
                        label = { Text("New approved points") },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number
                        ),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = state.correctionReasonInput,
                        onValueChange = viewModel::onCorrectionReasonChange,
                        label = { Text("Correction reason (Required)") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                        maxLines = 4
                    )

                    Text(
                        "Points must be between 1 and ${event.requestedPoints}. Corrections are only permitted before the event starts.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    state.correctionError?.let { error ->
                        Text(
                            error,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = viewModel::confirmCorrection,
                    enabled = !state.isSaving && !state.isOffline
                ) {
                    if (state.isSaving) {
                        CircularProgressIndicator(
                            modifier = Modifier.height(18.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Text("Save correction")
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = viewModel::dismissCorrectionDialog,
                    enabled = !state.isSaving
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun PendingEventCard(
    event: Event,
    isOffline: Boolean,
    isSaving: Boolean,
    onApprove: () -> Unit,
    onReject: () -> Unit
) {
    val dateFmt = remember {
        SimpleDateFormat("EEE d MMM, h:mm a", Locale.getDefault())
    }

    val dateText = if (event.startTime > 0) {
        dateFmt.format(Date(event.startTime))
    } else {
        "Date not set"
    }

    val dueFormat = remember {
        DateTimeFormatter.ofPattern("EEE d MMM")
    }

    val zone = remember {
        java.time.ZoneId.systemDefault()
    }

    val today = remember {
        java.time.LocalDate.now(zone)
    }

    val dueDate = remember(event.submittedAt, event.createdAt) {
        ReviewDeadline.dueDate(
            event.submittedAt ?: event.createdAt,
            zone
        )
    }

    val isOverdue = remember(dueDate, today) {
        today.isAfter(dueDate)
    }

    val dueText = if (isOverdue) {
        "Overdue (${dueDate.format(dueFormat)})"
    } else {
        "Due ${dueDate.format(dueFormat)}"
    }

    val badgeContainerColor =
        if (isOverdue) MaterialTheme.colorScheme.errorContainer
        else MaterialTheme.colorScheme.tertiaryContainer

    val badgeContentColor =
        if (isOverdue) MaterialTheme.colorScheme.onErrorContainer
        else MaterialTheme.colorScheme.onTertiaryContainer

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    event.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )

                Surface(
                    color = badgeContainerColor,
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text(
                        dueText,
                        modifier = Modifier.padding(
                            horizontal = 8.dp,
                            vertical = 4.dp
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeContentColor
                    )
                }
            }

            Spacer(Modifier.height(4.dp))

            Text(
                event.clubName.ifBlank { "Club" },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary
            )

            Text(
                dateText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Text(
                "${event.location} • Capacity ${event.capacity} • ${event.requestedPoints} points requested",
                style = MaterialTheme.typography.bodySmall
            )

            Spacer(Modifier.height(12.dp))

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onApprove,
                    enabled = !isOffline && !isSaving,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Approve")
                }

                OutlinedButton(
                    onClick = onReject,
                    enabled = !isOffline && !isSaving,
                    colors = ButtonDefaults.buttonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Reject")
                }
            }
        }
    }
}

@Composable
private fun ApprovedEventCard(
    event: Event,
    isOffline: Boolean,
    isSaving: Boolean,
    onCorrect: () -> Unit
) {
    val dateFmt = remember {
        SimpleDateFormat("EEE d MMM, h:mm a", Locale.getDefault())
    }

    val dateText = if (event.startTime > 0) {
        dateFmt.format(Date(event.startTime))
    } else {
        "Date not set"
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                event.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            Spacer(Modifier.height(4.dp))

            Text(
                event.clubName.ifBlank { "Club" },
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodyMedium
            )

            Text(
                dateText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Text(
                "Approved points: ${event.approvedPoints ?: "Not set"}",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )

            Text(
                "Requested points: ${event.requestedPoints}",
                style = MaterialTheme.typography.bodySmall
            )

            Spacer(Modifier.height(12.dp))

            OutlinedButton(
                onClick = onCorrect,
                enabled = !isOffline && !isSaving,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Correct Points")
            }
        }
    }
}
