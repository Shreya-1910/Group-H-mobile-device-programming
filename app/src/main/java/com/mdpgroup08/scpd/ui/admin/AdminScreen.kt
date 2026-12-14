
package com.mdpgroup08.scpd.ui.admin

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mdpgroup08.scpd.data.model.Appeal
import com.mdpgroup08.scpd.data.model.Attendance
import com.mdpgroup08.scpd.data.model.PointsHistoryItem
import com.mdpgroup08.scpd.data.model.User
import com.mdpgroup08.scpd.viewmodel.AdminUiState
import com.mdpgroup08.scpd.viewmodel.AdminViewModel
import com.mdpgroup08.scpd.viewmodel.AppViewModelProvider
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AdminScreen(
    viewModel: AdminViewModel = viewModel(factory = AppViewModelProvider.Factory)
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var selectedTab by remember { mutableIntStateOf(0) }

    Column(Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = selectedTab) {
            Tab(
                selected = selectedTab == 0,
                onClick = {
                    viewModel.clearMessages()
                    selectedTab = 0
                },
                text = { Text("Admin Tools") }
            )
            Tab(
                selected = selectedTab == 1,
                onClick = {
                    viewModel.clearMessages()
                    selectedTab = 1
                },
                text = { Text("Appeals (${state.appeals.size})") }
            )
            Tab(
                selected = selectedTab == 2,
                onClick = {
                    viewModel.clearMessages()
                    selectedTab = 2
                },
                text = { Text("Flagged (${state.flaggedAccounts.size})") }
            )
            Tab(
                selected = selectedTab == 3,
                onClick = {
                    viewModel.clearMessages()
                    selectedTab = 3
                },
                text = { Text("Points History") }
            )
            Tab(
                selected = selectedTab == 4,
                onClick = { selectedTab = 4 },
                text = { Text("Attendance flags (${state.attendanceFlags.size})") }
            )
        }

        when (selectedTab) {
            0 -> AdminToolsContent(
                state = state,
                on2FaPasscodeChange = viewModel::on2FaPasscodeChange,
                onVerify2Fa = viewModel::verify2Fa,
                onTargetIdChange = viewModel::onTargetIdChange,
                onReasonChange = viewModel::onReasonChange,
                onNewEndYearChange = viewModel::onNewEndYearChange,
                onNewOrganiserEmailChange = viewModel::onNewOrganiserEmailChange,
                onNewRoleChange = viewModel::onNewRoleChange,
                onNewRoleClubIdChange = viewModel::onNewRoleClubIdChange,
                onCreateClubEmailChange = viewModel::onCreateClubEmailChange,
                onCreateClubPasswordChange = viewModel::onCreateClubPasswordChange,
                onCreateClubIdChange = viewModel::onCreateClubIdChange,
                onDeactivateAccount = viewModel::deactivateAccount,
                onReEnableAccount = viewModel::reEnableAccount,
                onUpdateEndYear = viewModel::updateEndYear,
                onReleasePhone = viewModel::releasePhone,
                onReplaceOrganiser = viewModel::replaceClubOrganiser,
                onChangeUserRole = viewModel::changeUserRole,
                onCreateClubAccount = viewModel::createClubAccount,
                onRunDailyCheck = viewModel::runDailyGraduationCheck,
                onInvalidateAttendance = viewModel::invalidateAttendance
            )

            1 -> AppealQueueContent(
                appeals = state.appeals,
                notes = state.appealDecisionNotes,
                error = state.errorMessage,
                onNoteChange = viewModel::onAppealDecisionReason,
                onDecide = viewModel::decideAppeal
            )

            2 -> FlaggedAccountsContent(
                accounts = state.flaggedAccounts,
                onSelectAccount = viewModel::onTargetIdChange
            )

            3 -> PointsHistoryContent(
                state = state,
                onQueryChange = viewModel::onPointsHistoryQueryChange,
                onSearch = viewModel::searchPointsHistory
            )

            4 -> AttendanceFlagQueueContent(
                flags = state.attendanceFlags,
                alerts = state.organiserFlagAlerts,
                reasons = state.attendanceFlagReasons,
                message = state.statusMessage ?: state.errorMessage,
                onReasonChange = viewModel::onAttendanceFlagReasonChange,
                onDecide = viewModel::decideAttendanceFlag
            )
        }
    }
}

@Composable
private fun AttendanceFlagQueueContent(
    flags: List<Attendance>,
    alerts: List<com.mdpgroup08.scpd.data.model.OrganiserFlagAlert>,
    reasons: Map<String, String>,
    message: String?,
    onReasonChange: (String, String) -> Unit,
    onDecide: (Attendance, Boolean) -> Unit
) {
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        message?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
        items(alerts, key = { "alert_${it.id}" }) { alert ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("High attendance flag rate · Event ${alert.eventId}", fontWeight = FontWeight.Bold)
                    Text("${alert.flaggedCount} of ${alert.attendeeCount} checked-in attendees were flagged; review organiser use.")
                }
            }
        }
        if (flags.isEmpty()) item { Text("No attendance flags waiting for review.") }
        items(flags.sortedBy { it.reviewDueAt ?: Long.MAX_VALUE }, key = { it.id }) { flag ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Event ${flag.eventId} · Student ${flag.studentId}", fontWeight = FontWeight.SemiBold)
                    Text("Club ${flag.clubId} · Flagged by ${flag.flaggedBy.orEmpty()}")
                    Text("Organiser note: ${flag.flagNote.orEmpty()}")
                    flag.reviewDueAt?.let { dueAt ->
                        val overdue = System.currentTimeMillis() > dueAt
                        Text(
                            (if (overdue) "OVERDUE · " else "") + "Review due ${DateFormat.getDateTimeInstance().format(Date(dueAt))}",
                            color = if (overdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedTextField(
                        value = reasons[flag.id].orEmpty(),
                        onValueChange = { onReasonChange(flag.id, it) },
                        label = { Text("Admin decision reason") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { onDecide(flag, true) }) { Text("Clear flag") }
                        Button(onClick = { onDecide(flag, false) }) { Text("Invalidate attendance") }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppealQueueContent(
    appeals: List<Appeal>,
    notes: Map<String, String>,
    error: String?,
    onNoteChange: (String, String) -> Unit,
    onDecide: (String, Boolean) -> Unit
) {
    val dateFormat = remember {
        SimpleDateFormat("EEE d MMM, HH:mm", Locale.getDefault())
    }

    if (appeals.isEmpty()) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            error?.let {
                Text(it, color = MaterialTheme.colorScheme.error)
            }
            Text("No pending appeals.")
        }
    } else {
        LazyColumn(
            Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            error?.let { message ->
                item {
                    Text(message, color = MaterialTheme.colorScheme.error)
                }
            }

            items(appeals, key = { it.id }) { appeal ->
                Card(Modifier.fillMaxWidth()) {
                    Column(
                        Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            "${appeal.targetType} appeal · ${appeal.eventTitle.ifBlank { appeal.eventId }}",
                            fontWeight = FontWeight.Bold
                        )

                        Text("Student: ${appeal.studentId}")
                        Text("Submitted: ${dateFormat.format(Date(appeal.createdAt))}")

                        Text(
                            if (System.currentTimeMillis() > appeal.dueAt) {
                                "OVERDUE · due ${dateFormat.format(Date(appeal.dueAt))}"
                            } else {
                                "Due ${dateFormat.format(Date(appeal.dueAt))}"
                            },
                            color = if (System.currentTimeMillis() > appeal.dueAt) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )

                        Text("Student note: ${appeal.reason}")

                        OutlinedTextField(
                            value = notes[appeal.id].orEmpty(),
                            onValueChange = {
                                onNoteChange(appeal.id, it)
                            },
                            label = { Text("Decision reason") },
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { onDecide(appeal.id, true) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Accept")
                            }

                            OutlinedButton(
                                onClick = { onDecide(appeal.id, false) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Decline")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AdminToolsContent(
    state: AdminUiState,
    on2FaPasscodeChange: (String) -> Unit,
    onVerify2Fa: () -> Unit,
    onTargetIdChange: (String) -> Unit,
    onReasonChange: (String) -> Unit,
    onNewEndYearChange: (String) -> Unit,
    onNewOrganiserEmailChange: (String) -> Unit,
    onNewRoleChange: (String) -> Unit,
    onNewRoleClubIdChange: (String) -> Unit,
    onCreateClubEmailChange: (String) -> Unit,
    onCreateClubPasswordChange: (String) -> Unit,
    onCreateClubIdChange: (String) -> Unit,
    onDeactivateAccount: () -> Unit,
    onReEnableAccount: () -> Unit,
    onUpdateEndYear: () -> Unit,
    onReleasePhone: () -> Unit,
    onReplaceOrganiser: () -> Unit,
    onChangeUserRole: () -> Unit,
    onCreateClubAccount: () -> Unit,
    onRunDailyCheck: () -> Unit,
    onInvalidateAttendance: (String, String, String) -> Unit
) {
    var invalidationEventId by remember { mutableStateOf("") }
    var invalidationStudentId by remember { mutableStateOf("") }
    var invalidationReason by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "Admin Security & Action Center",
            style = MaterialTheme.typography.titleLarge
        )

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant
            )
        ) {
            Column(
                Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Step 1: Admin 2-Step Verification",
                    style = MaterialTheme.typography.titleMedium
                )

                Text(
                    if (state.is2FaVerified) "STATUS: VERIFIED" else "STATUS: NOT VERIFIED",
                    color = if (state.is2FaVerified) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                    fontWeight = FontWeight.Bold
                )

                if (!state.is2FaVerified) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = state.passcode2Fa,
                            onValueChange = on2FaPasscodeChange,
                            label = { Text("2FA Passcode (e.g. 123456)") },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Number
                            ),
                            modifier = Modifier.weight(1f)
                        )

                        Button(onClick = onVerify2Fa) {
                            Text("Verify")
                        }
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Step 2: Target & Justification",
                    style = MaterialTheme.typography.titleMedium
                )

                OutlinedTextField(
                    value = state.targetId,
                    onValueChange = onTargetIdChange,
                    label = { Text("Target ID (User ID / Event ID / Appeal ID)") },
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = state.reason,
                    onValueChange = onReasonChange,
                    label = { Text("Reason (Required for audit log)") },
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = state.newEndYearInput,
                    onValueChange = onNewEndYearChange,
                    label = { Text("New End Year (for resit/extension)") },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = state.newOrganiserEmailInput,
                    onValueChange = onNewOrganiserEmailChange,
                    label = { Text("New Organiser Email (for Replace Club)") },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Email
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = state.newRoleInput,
                    onValueChange = onNewRoleChange,
                    label = { Text("New Role (STUDENT / CLUB / ADMIN)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                if (state.newRoleInput.trim() == "CLUB") {
                    OutlinedTextField(
                        value = state.newRoleClubIdInput,
                        onValueChange = onNewRoleClubIdChange,
                        label = { Text("Club ID (required for CLUB role)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                }
            }
        }

        Text(
            "Invalidate Attendance",
            style = MaterialTheme.typography.titleMedium
        )

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Invalidate a student's attendance record",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold
                )

                Text(
                    "The original points credit is retained. If points were credited, a separate reversal is created and the student is notified."
                )

                OutlinedTextField(
                    value = invalidationEventId,
                    onValueChange = { invalidationEventId = it },
                    label = { Text("Event ID") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                OutlinedTextField(
                    value = invalidationStudentId,
                    onValueChange = { invalidationStudentId = it },
                    label = { Text("Student ID") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                OutlinedTextField(
                    value = invalidationReason,
                    onValueChange = { invalidationReason = it.take(500) },
                    label = { Text("Reason for invalidation") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2
                )

                Button(
                    onClick = {
                        onInvalidateAttendance(
                            invalidationEventId.trim(),
                            invalidationStudentId.trim(),
                            invalidationReason.trim()
                        )
                    },
                    enabled = state.is2FaVerified &&
                            !state.isLoading &&
                            invalidationEventId.isNotBlank() &&
                            invalidationStudentId.isNotBlank() &&
                            invalidationReason.trim().length >= 3,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text("Invalidate Attendance and Reverse Points")
                }

                Text(
                    "Requires admin verification and a reason of at least 3 characters.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Text(
            "Admin Actions (Target & Reason Required)",
            style = MaterialTheme.typography.titleMedium
        )

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onDeactivateAccount,
                enabled = state.is2FaVerified && !state.isLoading,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error
                ),
                modifier = Modifier.weight(1f)
            ) {
                Text("Disable Account")
            }

            Button(
                onClick = onReEnableAccount,
                enabled = state.is2FaVerified && !state.isLoading,
                modifier = Modifier.weight(1f)
            ) {
                Text("Re-enable Account")
            }

            Button(
                onClick = onChangeUserRole,
                enabled = state.is2FaVerified && !state.isLoading,
                modifier = Modifier.weight(1f)
            ) {
                Text("Change Role")
            }
        }

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onUpdateEndYear,
                enabled = state.is2FaVerified && !state.isLoading,
                modifier = Modifier.weight(1f)
            ) {
                Text("Extend Study")
            }

            Button(
                onClick = onReleasePhone,
                enabled = state.is2FaVerified && !state.isLoading,
                modifier = Modifier.weight(1f)
            ) {
                Text("Release Phone Key")
            }

            Button(
                onClick = onReplaceOrganiser,
                enabled = state.is2FaVerified && !state.isLoading,
                modifier = Modifier.weight(1f)
            ) {
                Text("Replace Organiser")
            }
        }

        Text(
            "Create Club Account",
            style = MaterialTheme.typography.titleMedium
        )

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Provision a new club account",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold
                )

                Text(
                    "Club accounts are created by the admin tool and linked to a specific club ID. They are not bound by university email domain restrictions."
                )

                OutlinedTextField(
                    value = state.createClubEmail,
                    onValueChange = onCreateClubEmailChange,
                    label = { Text("Club Login Email") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                OutlinedTextField(
                    value = state.createClubPassword,
                    onValueChange = onCreateClubPasswordChange,
                    label = { Text("Default Password") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                OutlinedTextField(
                    value = state.createClubId,
                    onValueChange = onCreateClubIdChange,
                    label = { Text("Club ID (e.g. club_robotics)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                Button(
                    onClick = onCreateClubAccount,
                    enabled = state.is2FaVerified &&
                            !state.isLoading &&
                            state.createClubEmail.isNotBlank() &&
                            state.createClubPassword.isNotBlank() &&
                            state.createClubId.isNotBlank() &&
                            state.reason.trim().length >= 3,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Create Club Account")
                }

                Text(
                    "Requires admin 2FA verification and a justification reason of at least 3 characters in the Reason field above.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Button(
            onClick = onRunDailyCheck,
            enabled = !state.isLoading,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Run Daily Check")
        }

        if (state.isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
        }

        state.statusMessage?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodyMedium
            )
        }

        state.errorMessage?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium
            )
        }

        Spacer(modifier = Modifier.height(100.dp))
    }
}

@Composable
private fun PointsHistoryContent(
    state: AdminUiState,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit
) {
    val dateFormat = remember {
        SimpleDateFormat("EEE d MMM yyyy, HH:mm", Locale.getDefault())
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        Text(
            "Credit and Reversal History",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            "Search using an exact student ID or event ID. Results include credit entries, reversals, appeal submissions and appeal decisions.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(12.dp))

        OutlinedTextField(
            value = state.pointsHistoryQuery,
            onValueChange = onQueryChange,
            label = { Text("Student ID or Event ID") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )

        Spacer(modifier = Modifier.height(8.dp))

        Button(
            onClick = onSearch,
            enabled = !state.isPointsHistoryLoading &&
                    state.pointsHistoryQuery.isNotBlank(),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Search History")
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (state.isPointsHistoryLoading) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator()
                Text("Loading points history...")
            }
        } else {
            state.pointsHistoryError?.let {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            if (
                state.hasSearchedPointsHistory &&
                state.pointsHistory.isEmpty() &&
                state.pointsHistoryError == null
            ) {
                Text(
                    "No points or appeal history found for this ID.",
                    modifier = Modifier.padding(vertical = 16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (state.pointsHistory.isNotEmpty()) {
                Text(
                    "${state.pointsHistory.size} history entries · Oldest first",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(8.dp))

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(
                        items = state.pointsHistory,
                        key = { it.id }
                    ) { entry ->
                        PointsHistoryCard(
                            entry = entry,
                            formattedDate = dateFormat.format(
                                Date(entry.timestamp)
                            )
                        )
                    }

                    item {
                        Spacer(modifier = Modifier.height(24.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PointsHistoryCard(
    entry: PointsHistoryItem,
    formattedDate: String
) {
    val isReversal = entry.type.equals("REVERSED", ignoreCase = true)
    val isCredit = entry.type.equals("CREDITED", ignoreCase = true)

    val statusColor = when {
        isReversal -> MaterialTheme.colorScheme.error
        isCredit -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.secondary
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                entry.type.replace("_", " "),
                fontWeight = FontWeight.Bold,
                color = statusColor,
                style = MaterialTheme.typography.titleMedium
            )

            Text(
                "${if (isReversal) "−" else if (isCredit) "+" else ""}${entry.points} points",
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleLarge,
                color = statusColor
            )

            Text("Student ID: ${entry.studentId}")
            Text("Event: ${entry.eventTitle.ifBlank { entry.eventId }}")
            Text("Event ID: ${entry.eventId}")

            if (entry.reason.isNotBlank()) {
                Text("Reason: ${entry.reason}")
            }

            Text(
                formattedDate,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Text(
                "Record: ${entry.id}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun AuditLogScreen(
    viewModel: AdminViewModel = viewModel(factory = AppViewModelProvider.Factory)
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val logs = state.auditLogs.filter { it.action.isNotBlank() }

    val dateFormat = remember {
        SimpleDateFormat("HH:mm", Locale.getDefault())
    }

    val dateGroupFormat = remember {
        SimpleDateFormat("EEEE, d MMM", Locale.getDefault())
    }

    val groupedLogs = logs.groupBy {
        dateGroupFormat.format(Date(it.timestamp))
    }

    Column(Modifier.fillMaxSize()) {
        Text(
            "Audit Log",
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

        if (logs.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    "No audit log entries yet",
                    style = MaterialTheme.typography.bodyLarge
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                groupedLogs.forEach { (date, dailyLogs) ->
                    item {
                        Text(
                            text = date,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }

                    items(dailyLogs) { entry ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    entry.action,
                                    fontWeight = FontWeight.SemiBold,
                                    style = MaterialTheme.typography.bodyLarge
                                )

                                Text(
                                    "Actor: ${entry.actorId} • Target: ${entry.targetId}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                Spacer(modifier = Modifier.height(4.dp))

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        dateFormat.format(Date(entry.timestamp)),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )

                                    Card(
                                        colors = CardDefaults.cardColors(
                                            containerColor = MaterialTheme.colorScheme.secondaryContainer
                                        ),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Text(
                                            if (entry.verified2Fa) {
                                                "2FA Verified"
                                            } else {
                                                "No 2FA"
                                            },
                                            modifier = Modifier.padding(
                                                horizontal = 8.dp,
                                                vertical = 2.dp
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    Spacer(Modifier.height(16.dp))

                    OutlinedButton(
                        onClick = { /* Export CSV */ },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(24.dp)
                    ) {
                        Text("Export log (CSV)")
                    }

                    Spacer(modifier = Modifier.height(100.dp))
                }
            }
        }
    }
}

@Composable
fun FlaggedAccountsContent(
    accounts: List<User>,
    onSelectAccount: ((String) -> Unit)? = null
) {
    val validAccounts = accounts.filter {
        it.email.isNotBlank() && !it.accountStatus.equals("ACTIVE", ignoreCase = true)
    }
    if (validAccounts.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                "No flagged accounts",
                style = MaterialTheme.typography.bodyLarge
            )
        }
    } else {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(validAccounts) { user ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { onSelectAccount?.invoke(user.id) }
                ) {
                    Column(Modifier.padding(12.dp)) {
                        if (user.name.isNotBlank()) {
                            Text(
                                user.name,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleMedium
                            )
                            Spacer(Modifier.height(4.dp))
                        }

                        Text(
                            "Email: ${user.email}",
                            style = MaterialTheme.typography.bodyMedium
                        )

                        Text(
                            "Target ID: ${user.id}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        val displayStatus = when (user.accountStatus.uppercase()) {
                            "DISABLED" -> "DEACTIVATED"
                            else -> user.accountStatus
                        }

                        Text(
                            "Status: $displayStatus",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.Bold
                        )

                        user.expectedEndYear?.let {
                            Text(
                                "Expected End Year: $it",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(100.dp))
            }
        }
    }
}
