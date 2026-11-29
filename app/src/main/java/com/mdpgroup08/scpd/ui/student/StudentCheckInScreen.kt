package com.mdpgroup08.scpd.ui.student

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mdpgroup08.scpd.data.attendance.ReviewRules
import com.mdpgroup08.scpd.data.model.AttendanceStatus
import com.mdpgroup08.scpd.data.model.AppealStatus
import com.mdpgroup08.scpd.ui.components.CenteredContent
import com.mdpgroup08.scpd.ui.components.ErrorWithRetry
import com.mdpgroup08.scpd.ui.components.OfflineBanner
import com.mdpgroup08.scpd.ui.components.QrScanner
import com.mdpgroup08.scpd.viewmodel.AppViewModelProvider
import com.mdpgroup08.scpd.viewmodel.StudentCheckInUiState
import com.mdpgroup08.scpd.viewmodel.StudentCheckInViewModel
import com.mdpgroup08.scpd.viewmodel.AppealViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Student Check-in tab (R3-S2, R3-S3, R3-S4). */
@Composable
fun StudentCheckInScreen(
    viewModel: StudentCheckInViewModel = viewModel(factory = AppViewModelProvider.Factory),
    appealViewModel: AppealViewModel = viewModel(factory = AppViewModelProvider.Factory)
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val time = remember { SimpleDateFormat("EEE d MMM, HH:mm", Locale.getDefault()) }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        if (!state.isOnline) {
            OfflineBanner("You're offline. Check-ins are saved on your phone and checked when you reconnect.")
            Spacer(Modifier.height(8.dp))
        }
        if (state.otherAccountWaitingCount > 0) {
            Text(
                "${state.otherAccountWaitingCount} offline check-in(s) belong to another account. Sign in with that account to sync them; they have not been uploaded here.",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(Modifier.height(8.dp))
        }
        if (state.selected == null) EventPicker(state, time, viewModel)
        else CodeEntry(state, time, viewModel, appealViewModel)
    }
}

@Composable
private fun EventPicker(state: StudentCheckInUiState, time: SimpleDateFormat, viewModel: StudentCheckInViewModel) {
    Text("Check in", style = MaterialTheme.typography.headlineSmall)
    Text("Choose the event you're at.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(12.dp))
    when {
        state.isLoading -> CenteredContent { CircularProgressIndicator() }
        state.loadError != null -> ErrorWithRetry(state.loadError!!, onRetry = viewModel::loadEvents)
        state.events.isEmpty() -> LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { Text("No booked events to check in to. Book an event in the Marketplace first.") }
            if (state.localRecords.isNotEmpty() || state.serverRecords.isNotEmpty()) {
                item { Text("My attendance", style = MaterialTheme.typography.titleLarge) }
                items(state.localRecords, key = { "record_${it.id}" }) { record ->
                    LocalAttendanceCard(record, time, viewModel::retrySync)
                }
                val localIds = state.localRecords.map { it.id }.toSet()
                val recoveredRecords = state.serverRecords.filterNot { it.id in localIds }
                items(recoveredRecords, key = { "server_${it.id}" }) { attendance ->
                    ServerAttendanceCard(attendance, time)
                }
            }
            item { MissingClaimForm(state, viewModel) }
        }
        else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(state.events, key = { "event_${it.event.id}" }) { item ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(item.event.title, style = MaterialTheme.typography.titleMedium)
                        Text("${time.format(Date(item.event.startTime))} • ${item.event.location}")
                        Text(
                            if (item.isOpen) "✓ Check-in open" else "◷ Check-in opens when the event starts",
                            color = if (item.isOpen) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = { viewModel.select(item.event) },
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) { Text("Check in") }
                    }
                }
            }
            val waiting = state.localRecords.filter { it.uploadedAt == null && it.status in setOf(com.mdpgroup08.scpd.data.local.CheckInStatus.PENDING, com.mdpgroup08.scpd.data.local.CheckInStatus.SYNCING, com.mdpgroup08.scpd.data.local.CheckInStatus.COULDNT_SYNC) }
            if (waiting.isNotEmpty()) {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("${waiting.size} check-in${if (waiting.size == 1) "" else "s"} waiting to sync", style = MaterialTheme.typography.titleMedium)
                            state.localRecords.mapNotNull { it.uploadedAt }.maxOrNull()?.let { syncedAt ->
                                Text("Last synced ${time.format(Date(syncedAt))}", style = MaterialTheme.typography.bodySmall)
                            }
                            Text("Uninstalling or clearing app data will delete check-ins that are not synced.", style = MaterialTheme.typography.bodySmall)
                            OutlinedButton(onClick = viewModel::syncNow, modifier = Modifier.fillMaxWidth()) { Text("Sync now") }
                        }
                    }
                }
            }
            if (state.localRecords.isNotEmpty() || state.serverRecords.isNotEmpty()) {
                item { Text("My attendance", style = MaterialTheme.typography.titleLarge) }
                items(state.localRecords, key = { "record_${it.id}" }) { record ->
                    LocalAttendanceCard(record, time, viewModel::retrySync)
                }
                val localIds = state.localRecords.map { it.id }.toSet()
                val recoveredRecords = state.serverRecords.filterNot { it.id in localIds }
                items(recoveredRecords, key = { "server_${it.id}" }) { attendance ->
                    ServerAttendanceCard(attendance, time)
                }
            }
            item { MissingClaimForm(state, viewModel) }
        }
    }
}

@Composable
private fun ServerAttendanceCard(
    attendance: com.mdpgroup08.scpd.data.model.Attendance,
    time: SimpleDateFormat
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Event ${attendance.eventId}", style = MaterialTheme.typography.titleMedium)
            Text(time.format(Date(attendance.submittedAt)), style = MaterialTheme.typography.bodySmall)
            Text(attendance.status.name.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }, color = MaterialTheme.colorScheme.primary)
            attendance.reason?.let { Text(it) }
        }
    }
}

@Composable
private fun LocalAttendanceCard(
    record: com.mdpgroup08.scpd.data.local.CheckInRecord,
    time: SimpleDateFormat,
    onRetrySync: () -> Unit
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(record.eventTitle.ifBlank { record.eventId }, style = MaterialTheme.typography.titleMedium)
            Text(time.format(Date(record.scannedAtLocal)), style = MaterialTheme.typography.bodySmall)
            Text(
                when (record.status) {
                    com.mdpgroup08.scpd.data.local.CheckInStatus.PENDING -> if (record.uploadedAt == null) "Pending · waiting to sync" else "Pending · waiting for verification"
                    com.mdpgroup08.scpd.data.local.CheckInStatus.SYNCING -> "Syncing"
                    com.mdpgroup08.scpd.data.local.CheckInStatus.VERIFIED -> "Verified"
                    com.mdpgroup08.scpd.data.local.CheckInStatus.NEEDS_REVIEW -> "Needs review"
                    com.mdpgroup08.scpd.data.local.CheckInStatus.REJECTED -> "Rejected"
                    com.mdpgroup08.scpd.data.local.CheckInStatus.COULDNT_SYNC -> "Couldn't sync"
                },
                color = MaterialTheme.colorScheme.primary
            )
            record.reason?.let { Text(it) }
            if (record.status == com.mdpgroup08.scpd.data.local.CheckInStatus.COULDNT_SYNC) {
                TextButton(onClick = onRetrySync) { Text("Retry") }
                if (record.syncDeadlineAt - System.currentTimeMillis() < 12L * 60 * 60 * 1000) {
                    Text("Less than 12 hours remain to sync this check-in.", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun MissingClaimForm(state: StudentCheckInUiState, viewModel: StudentCheckInViewModel) {
    var eventId by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Missing check-in?", style = MaterialTheme.typography.titleMedium)
            Text("If you attended but your unsynced check-in was lost, submit a claim within 7 days of the event.", style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(value = eventId, onValueChange = { eventId = it }, label = { Text("Event ID") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(value = note, onValueChange = { note = it.take(500) }, label = { Text("What happened? (optional)") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
            Button(onClick = { viewModel.submitMissingClaim(eventId, note) }, enabled = !state.claimSubmitting, modifier = Modifier.fillMaxWidth()) {
                Text(if (state.claimSubmitting) "Sending…" else "Submit claim")
            }
            state.claimMessage?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            state.claimError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
private fun CodeEntry(state: StudentCheckInUiState, time: SimpleDateFormat, viewModel: StudentCheckInViewModel, appealViewModel: AppealViewModel) {
    val event = state.selected ?: return
    val checkIn = state.checkIn
    val appealState by appealViewModel.uiState.collectAsStateWithLifecycle()
    var appealNote by remember(checkIn?.id) { mutableStateOf("") }
    val context = LocalContext.current
    // Verified, or a final rejection by the organiser: no new code, the student appeals instead
    val canTryAgain = checkIn?.status != AttendanceStatus.VERIFIED &&
        !ReviewRules.isFinalRejection(checkIn?.status?.name, checkIn?.nextStep)
    // R3-S2: ask for the camera only when the student taps Scan
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.startScan()
        else viewModel.cameraUnavailable("Camera permission is needed to scan. You can type the 6-digit code instead.")
    }
    val openScanner = {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            viewModel.startScan()
        } else {
            cameraPermission.launch(Manifest.permission.CAMERA)
        }
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TextButton(onClick = viewModel::back) { Text("Back") }
        Text(event.title, style = MaterialTheme.typography.headlineSmall)
        Text("${time.format(Date(event.startTime))} • ${event.location}", color = MaterialTheme.colorScheme.onSurfaceVariant)

        // Straight after tapping Check in: the code is being checked
        if (state.checking) {
            Card(Modifier.fillMaxWidth().testTag("checking")) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator()
                    Text("Checking your code…", style = MaterialTheme.typography.titleMedium)
                    if (!state.isOnline) {
                        Text("You're offline. It's saved and will be checked when you reconnect.")
                    } else if (state.slowToConfirm) {
                        Text("Still waiting. The organiser's Show code screen must be open to check codes.")
                    }
                }
            }
        }

        // Result of the last check-in (R3-S2 AC1, R3-S4)
        if (!state.checking) checkIn?.let { c ->
            val (title, color) = when (c.status) {
                AttendanceStatus.VERIFIED -> "✓ Checked in" to Color(0xFF2E7D32)
                AttendanceStatus.PENDING -> "◷ Pending: being checked" to Color(0xFFB45309)
                AttendanceStatus.NEEDS_REVIEW -> "! Needs review" to Color(0xFF1565C0)
                AttendanceStatus.REJECTED -> "✕ ${c.reason ?: "Not checked in"}" to Color(0xFFC62828)
            }
            Card(
                Modifier.fillMaxWidth().testTag("checkInResult"),
                colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.12f))
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, color = color, style = MaterialTheme.typography.titleMedium)
                    if (c.status != AttendanceStatus.REJECTED) c.reason?.let { Text(it) }
                    c.nextStep?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    if (c.status == AttendanceStatus.PENDING && !c.online) {
                        Text("Saved on this phone, waiting to sync · ${time.format(Date(c.submittedAt))}")
                    }
                    if (c.status == AttendanceStatus.PENDING && state.slowToConfirm) {
                        Text("Still waiting for the organiser's phone to confirm. Keep this screen open.")
                    }
                }
            }
            val appeal = appealState.appeals.firstOrNull { it.targetType == "ATTENDANCE" && it.targetId == c.id }
            if (appeal != null || (c.status == AttendanceStatus.REJECTED && ReviewRules.isFinalRejection(c.status.name, c.nextStep))) {
                if (appeal == null) {
                    OutlinedTextField(
                        value = appealNote,
                        onValueChange = { if (it.length <= 500) appealNote = it },
                        label = { Text("Appeal note (up to 500 characters)") },
                        modifier = Modifier.fillMaxWidth(), minLines = 2
                    )
                    Button(
                        onClick = { appealViewModel.submit("ATTENDANCE", c.id, appealNote) },
                        enabled = appealState.submittingTarget != "ATTENDANCE:${c.id}",
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (appealState.submittingTarget == "ATTENDANCE:${c.id}") "Sending…" else "Appeal to s-CPD admin") }
                } else {
                    Text("Appeal status: ${if (appeal.locallyQueued) "saved on this phone · waiting to send" else appeal.status.name.lowercase()}${appeal.decisionReason?.let { " · $it" }.orEmpty()}")
                    if (appeal.status == AppealStatus.PENDING && System.currentTimeMillis() > appeal.dueAt) {
                        Text("Your appeal is taking longer than expected.", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }

        appealState.message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        appealState.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        state.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("checkInError"))
        }

        if (state.scanning) {
            Text("Point the camera at the QR code on the organiser's screen.")
            QrScanner(
                onScanned = viewModel::onQrScanned,
                onError = viewModel::cameraUnavailable,
                modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.medium).testTag("qrScanner")
            )
            OutlinedButton(
                onClick = viewModel::stopScan,
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) { Text("Cancel scan") }
        } else if (canTryAgain && !state.checking) {
            Button(
                onClick = openScanner,
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("scanButton")
            ) { Text("Scan QR code") }
        }

        if (!state.scanning && canTryAgain) {
            Text("Or type the 6-digit code shown on the organiser's screen.")
            OutlinedTextField(
                value = state.code,
                onValueChange = viewModel::onCodeChange,
                label = { Text("6-digit code") },
                singleLine = true,
                isError = state.formatError != null,
                supportingText = state.formatError?.let { { Text(it) } },
                enabled = state.lockoutSeconds == 0,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                modifier = Modifier.fillMaxWidth().testTag("codeField")
            )
            if (state.lockoutSeconds > 0) {
                Text(
                    "Too many incorrect codes. Try again in ${state.lockoutSeconds} s.",
                    color = MaterialTheme.colorScheme.error
                )
            } else if (state.attemptsRemaining < 5) {
                Text("${state.attemptsRemaining} attempts left", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Button(
                onClick = viewModel::submit,
                enabled = state.lockoutSeconds == 0 &&
                    ((!state.checking && checkIn?.status != AttendanceStatus.PENDING) || state.slowToConfirm),
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("checkInButton")
            ) { Text("Check in") }
        }
    }
}
