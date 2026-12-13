package com.mdpgroup08.scpd.ui.navigation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.TextButton
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxWidth
import android.os.StatFs
import android.content.Intent
import android.provider.Settings
import androidx.compose.ui.text.style.TextOverflow
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.mdpgroup08.scpd.ui.admin.AdminApprovalScreen
import com.mdpgroup08.scpd.ui.admin.AdminProfileScreen
import com.mdpgroup08.scpd.ui.admin.AdminScreen
import com.mdpgroup08.scpd.ui.admin.ApprovalQueueScreen
import com.mdpgroup08.scpd.ui.admin.AuditLogScreen
import com.mdpgroup08.scpd.ui.club.AttendanceScreen
import com.mdpgroup08.scpd.ui.club.ClubCheckInScreen
import com.mdpgroup08.scpd.ui.club.ClubProfileScreen
import com.mdpgroup08.scpd.ui.club.CreateEventScreen
import com.mdpgroup08.scpd.ui.club.MyEventsScreen
import com.mdpgroup08.scpd.ui.club.ShowCodeScreen
import com.mdpgroup08.scpd.ui.student.StudentCheckInScreen
import com.mdpgroup08.scpd.ui.student.MarketplaceScreen
import com.mdpgroup08.scpd.ui.student.PointsScreen
import com.mdpgroup08.scpd.ui.student.EventDetailsScreen
import com.mdpgroup08.scpd.ui.student.ProfileScreen
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.mdpgroup08.scpd.viewmodel.AppViewModelProvider
import com.mdpgroup08.scpd.viewmodel.StudentRemindersViewModel
import com.mdpgroup08.scpd.viewmodel.NotificationsViewModel
import com.mdpgroup08.scpd.ScpdApplication
import com.mdpgroup08.scpd.viewmodel.AppealViewModel
import com.mdpgroup08.scpd.viewmodel.PointsViewModel
import com.mdpgroup08.scpd.ui.student.StudentEventsScreen
import com.mdpgroup08.scpd.ui.student.NotificationsScreen
import com.mdpgroup08.scpd.data.local.CheckInSyncScheduler
import com.mdpgroup08.scpd.reminders.ReminderNotifier
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/** One bottom-bar tab. */
data class Tab(
    val route: String,
    val label: String,
    val icon: ImageVector
)

// Student tabs (R6-S4)
private val studentTabs = listOf(
    Tab("student_marketplace", "Marketplace", Icons.Filled.Search),
    Tab("student_my_events", "My events", Icons.Filled.DateRange),
    Tab("student_check_in", "Check-in", Icons.Filled.CheckCircle),
    Tab("student_points", "Points", Icons.Filled.Star),
    Tab("student_profile", "Profile", Icons.Filled.Person)
)

// Club tabs (R6-S5)
private val clubTabs = listOf(
    Tab("club_my_events", "My events", Icons.AutoMirrored.Filled.List),
    Tab("club_create_event", "Create event", Icons.Filled.Add),
    Tab("club_check_in", "Check-in", Icons.Filled.CheckCircle),
    Tab("club_attendance", "Attendance", Icons.Filled.Face),
    Tab("club_profile", "Profile", Icons.Filled.Person)
)

// Admin tabs (R6)
private val adminTabs = listOf(
    Tab("admin_queue", "Queue", Icons.Filled.CheckCircle),
    Tab("admin_accounts", "Accounts", Icons.Filled.Person),
    Tab("admin_audit", "Audit log", Icons.AutoMirrored.Filled.List),
    Tab("admin_profile", "Profile", Icons.Filled.Person)
)

/** Student home. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudentHome(onLogOut: () -> Unit) {
    val tabNav = rememberNavController()
    val context = LocalContext.current
    val container = (context.applicationContext as ScpdApplication).container
    val online by container.networkMonitor.isOnline.collectAsStateWithLifecycle()
    val notificationsViewModel: NotificationsViewModel = viewModel(factory = AppViewModelProvider.Factory)
    val appealViewModel: AppealViewModel = viewModel(factory = AppViewModelProvider.Factory)
    val pointsViewModel: PointsViewModel = viewModel(factory = AppViewModelProvider.Factory)
    val pointsState by pointsViewModel.uiState.collectAsStateWithLifecycle()
    val notifications by notificationsViewModel.uiState.collectAsStateWithLifecycle()
    var waitingCheckIns by remember { mutableIntStateOf(0) }
    var waitingCountLoaded by remember { mutableStateOf(false) }
    var couldntSyncCount by remember { mutableIntStateOf(0) }
    var showLogoutWarning by remember { mutableStateOf(false) }
    var showNotificationsDisabledDialog by remember { mutableStateOf(false) }
    var syncRequested by remember { mutableStateOf(false) }
    var syncStarting by remember { mutableStateOf(false) }
    var syncError by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        val uid = container.authRepository.currentUserId()
        if (uid != null) {
            launch {
                container.checkInDao.observeWaitingCount(uid).collect {
                    waitingCheckIns = it
                    waitingCountLoaded = true
                }
            }
            launch { container.checkInDao.observeCouldntSyncCount(uid).collect { couldntSyncCount = it } }
        } else waitingCountLoaded = true
    }
    val requestLogout = {
        if (!waitingCountLoaded) showLogoutWarning = true
        else if (waitingCheckIns > 0) showLogoutWarning = true
        else onLogOut()
    }
    LaunchedEffect(showLogoutWarning, waitingCountLoaded, waitingCheckIns) {
        if (showLogoutWarning && waitingCountLoaded && waitingCheckIns == 0 && !syncRequested) {
            showLogoutWarning = false
            onLogOut()
        }
    }
    LaunchedEffect(syncRequested, waitingCountLoaded, waitingCheckIns) {
        if (syncRequested && waitingCountLoaded && waitingCheckIns == 0) onLogOut()
    }
    LaunchedEffect(syncRequested, couldntSyncCount) {
        if (syncRequested && couldntSyncCount > 0) {
            syncError = true
            syncRequested = false
        }
    }

    // R4-S21: keep the 3-hour reminders in step with this student's bookings
    viewModel<StudentRemindersViewModel>(factory = AppViewModelProvider.Factory)

    // Android 13+ asks before showing notifications
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) {
            val prefs = context.getSharedPreferences("notification_prompt", android.content.Context.MODE_PRIVATE)
            if (!prefs.getBoolean("shown", false)) {
                prefs.edit().putBoolean("shown", true).apply()
                showNotificationsDisabledDialog = true
            }
        }
    }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    if (showNotificationsDisabledDialog) {
        AlertDialog(
            onDismissRequest = { showNotificationsDisabledDialog = false },
            title = { Text("Notifications are off") },
            text = { Text("Important credits, reversals, and booking updates will remain in the in-app Notifications list, but you may miss alerts while away from the app.") },
            confirmButton = {
                TextButton(onClick = {
                    showNotificationsDisabledDialog = false
                    context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                }) { Text("Open settings") }
            },
            dismissButton = { TextButton(onClick = { showNotificationsDisabledDialog = false }) { Text("Later") } }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Student Portal")
                        when {
                            pointsState.isLoading -> {
                                Text(
                                    "Loading points...",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }

                            pointsState.error != null -> {
                                TextButton(onClick = { pointsViewModel.retry() }) {
                                    Text("Could not load your points. Try again")
                                }
                            }

                            else -> {
                                Text(
                                    if (!pointsState.isOnline) "${pointsState.totalPoints} points · Offline"
                                    else if (pointsState.totalPoints == 0) "0 points · Attend events to earn points"
                                    else "${pointsState.totalPoints} points",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { tabNav.navigate("student_notifications") }) {
                        BadgedBox(badge = {
                            if (notifications.unreadCount > 0) Badge { Text(notifications.unreadCount.toString()) }
                        }) {
                            Icon(Icons.Filled.Notifications, contentDescription = "Notifications")
                        }
                    }
                    IconButton(onClick = {
                        requestLogout()
                    }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ExitToApp,
                            contentDescription = "Log out"
                        )
                    }
                }
            )
        },
        bottomBar = {
            BottomBar(tabNav, studentTabs)
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            ConnectivityBanner()
            if (!ReminderNotifier.canNotify(context)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "System notifications are off. Important updates remain in Notifications.",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall
                    )
                    TextButton(onClick = {
                        context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                    }) { Text("Settings") }
                }
            }
            NavHost(
                tabNav,
                startDestination = studentTabs.first().route,
                modifier = Modifier.weight(1f)
            ) {
                // R4-S10: the student's bookings and waitlists, also offline
                composable("student_my_events") {
                    StudentEventsScreen(
                        onOpenEvent = { id -> tabNav.navigate("student_event/$id") },
                        onBrowse = { tabNav.navigate("student_marketplace") { launchSingleTop = true } }
                    )
                }

                // R3-S2, R3-S3, R3-S4: check in with the organiser's 6-digit code
                composable("student_check_in") {
                    StudentCheckInScreen(appealViewModel = appealViewModel)
                }

                composable("student_points") {
                    PointsScreen(onBrowse = { tabNav.navigate("student_marketplace") }, appealViewModel = appealViewModel)
                }

                composable("student_notifications") {
                    NotificationsScreen(onOpenTarget = { target ->
                        tabNav.navigate(if (target == "student_my_events") target else "student_points") { launchSingleTop = true }
                    })
                }

                composable("student_profile") {
                    ProfileScreen(onLogOut = { requestLogout() })
                }

                // R2-S1, R2-S2: browse and search approved events
                composable("student_marketplace") {
                    MarketplaceScreen(onOpenEvent = { id -> tabNav.navigate("student_event/$id") })
                }

                // R2-S3: event details with the state-aware main button
                composable("student_event/{eventId}") {
                    EventDetailsScreen(onBack = { tabNav.popBackStack() })
                }
            }
        }
    }

    if (showLogoutWarning) {
        AlertDialog(
            onDismissRequest = { showLogoutWarning = false },
            title = { Text("Check-ins still waiting to sync") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (!waitingCountLoaded) Text("Checking for check-ins that are still waiting to sync…")
                    else Text("You have $waitingCheckIns check-in${if (waitingCheckIns == 1) "" else "s"} not synced yet. Uninstalling or clearing app data will delete check-ins that are not synced.")
                    if (!online) Text("Reconnect first. Your check-ins will stay on this phone.", color = MaterialTheme.colorScheme.error)
                    if (syncError) Text("Couldn't sync. You're still signed in, and your check-ins are saved on this phone. Check your connection and retry.", color = MaterialTheme.colorScheme.error)
                    else if (syncStarting || syncRequested) Text("Syncing… You will stay signed in if syncing fails.")
                }
            },
            confirmButton = {
                TextButton(enabled = waitingCountLoaded && waitingCheckIns > 0 && online && !syncRequested && !syncStarting, onClick = {
                    syncStarting = true
                    scope.launch {
                        container.authRepository.currentUserId()?.let { container.checkInRepository.resetFailedForRetry(it) }
                        syncError = false
                        syncStarting = false
                        syncRequested = true
                        CheckInSyncScheduler.enqueue(context)
                    }
                }) { Text(if (syncStarting || syncRequested) "Syncing" else if (syncError) "Retry sync" else "Sync now") }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutWarning = false; syncRequested = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun ConnectivityBanner() {
    val context = LocalContext.current
    val app = context.applicationContext as ScpdApplication
    val online by app.container.networkMonitor.isOnline.collectAsStateWithLifecycle()
    var availableBytes by remember { mutableLongStateOf(StatFs(context.filesDir.path).availableBytes) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) availableBytes = StatFs(context.filesDir.path).availableBytes
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    if (!online || availableBytes < 50L * 1024 * 1024) {
        Card(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            colors = CardDefaults.cardColors(containerColor = if (availableBytes < 50L * 1024 * 1024) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.tertiaryContainer)
        ) {
            Text(
                if (availableBytes < 50L * 1024 * 1024) "Phone storage is low. Free space before check-in; unsynced check-ins are kept." else "You're offline. Saved information is available; changes sync when connected.",
                Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}


/** Club home. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClubHome(onLogOut: () -> Unit) {
    val tabNav = rememberNavController()
    val app = LocalContext.current.applicationContext as? ScpdApplication
    LaunchedEffect(Unit) { app?.container?.startPointsProcessingChecks() }

    val notificationsViewModel: NotificationsViewModel =
        viewModel(factory = AppViewModelProvider.Factory)
    val notifications by notificationsViewModel.uiState.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Club Portal") },
                actions = {
                    IconButton(
                        onClick = { tabNav.navigate("club_notifications") }
                    ) {
                        BadgedBox(badge = {
                            if (notifications.unreadCount > 0) {
                                Badge {
                                    Text(notifications.unreadCount.toString())
                                }
                            }
                        }) {
                            Icon(
                                Icons.Filled.Notifications,
                                contentDescription = "Notifications"
                            )
                        }
                    }

                    IconButton(onClick = onLogOut) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ExitToApp,
                            contentDescription = "Log out"
                        )
                    }
                }
            )
        },
        bottomBar = {
            BottomBar(tabNav, clubTabs)
        }
    ) { padding ->
        NavHost(
            tabNav,
            startDestination = clubTabs.first().route,
            modifier = Modifier.padding(padding)
        ) {
            composable("club_my_events") {
                MyEventsScreen(
                    onCreateEvent = {
                        tabNav.navigate("club_create_event")
                    },
                    onEditDraft = { draftId ->
                        tabNav.navigate("club_create_event/$draftId")
                    },
                    onGenerateQr = { eventId ->
                        tabNav.navigate("club_check_in/$eventId")
                    },
                    onCopyEvent = { eventId ->
                        tabNav.navigate("club_copy_event/$eventId")
                    }
                )
            }

            composable("club_create_event") {
                CreateEventScreen(
                    onSaved = {
                        tabNav.navigate("club_my_events")
                    }
                )
            }

            composable("club_create_event/{draftId}") { backStackEntry ->
                val draftId =
                    backStackEntry.arguments?.getString("draftId") ?: ""

                CreateEventScreen(
                    draftId = draftId,
                    onSaved = {
                        tabNav.navigate("club_my_events")
                    }
                )
            }

            // R1-S11: Copy a rejected, cancelled or expired event.
            composable("club_copy_event/{eventId}") { backStackEntry ->
                val eventId =
                    backStackEntry.arguments?.getString("eventId") ?: ""

                CreateEventScreen(
                    copyFromId = eventId,
                    onSaved = {
                        tabNav.navigate("club_my_events")
                    }
                )
            }

            // R3-S1, R4-S23: Rotating signed check-in code.
            composable("club_check_in/{eventId}") { backStackEntry ->
                val eventId =
                    backStackEntry.arguments?.getString("eventId") ?: ""

                ShowCodeScreen(
                    onBack = {
                        tabNav.popBackStack()
                    },
                    onViewList = {
                        tabNav.navigate("club_attendance/$eventId")
                    }
                )
            }

            composable("club_check_in") {
                ClubCheckInScreen(
                    onOpenEvent = { id ->
                        tabNav.navigate("club_check_in/$id")
                    }
                )
            }

            // R3-S5, R3-S6: Attendance list.
            composable("club_attendance") {
                ClubCheckInScreen(
                    onOpenEvent = { id ->
                        tabNav.navigate("club_attendance/$id")
                    },
                    title = "Attendance",
                    subtitle = "See who has checked in, and mark students present by hand.",
                    buttonLabel = "View attendance"
                )
            }

            composable("club_attendance/{eventId}") {
                AttendanceScreen(
                    onBack = {
                        tabNav.popBackStack()
                    }
                )
            }

            composable("club_profile") {
                ClubProfileScreen(onLogOut = onLogOut)
            }

            // R5-S17: In-app notifications for club organisers.
            composable("club_notifications") {
                NotificationsScreen(
                    onOpenTarget = {
                        tabNav.navigate("club_my_events") {
                            launchSingleTop = true
                        }
                    }
                )
            }
        }
    }
}

/** Admin home. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminHome(onLogOut: () -> Unit) {
    val tabNav = rememberNavController()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Admin Portal") },
                actions = {
                    IconButton(onClick = onLogOut) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ExitToApp,
                            contentDescription = "Log out"
                        )
                    }
                }
            )
        },
        bottomBar = {
            BottomBar(tabNav, adminTabs)
        }
    ) { padding ->
        NavHost(
            tabNav,
            startDestination = adminTabs.first().route,
            modifier = Modifier.padding(padding)
        ) {
            composable("admin_queue") {
                ApprovalQueueScreen()
            }

            composable("admin_accounts") {
                AdminScreen()
            }

            composable("admin_audit") {
                AuditLogScreen()
            }

            composable("admin_profile") {
                AdminProfileScreen(onLogOut = onLogOut)
            }
        }
    }
}

@Composable
private fun BottomBar(
    navController: NavHostController,
    tabs: List<Tab>
) {
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination

    NavigationBar {
        tabs.forEach { tab ->
            val selected = currentDestination?.hierarchy?.any { it.route == tab.route } == true
            NavigationBarItem(
                icon = { Icon(tab.icon, contentDescription = tab.label) },
                label = {
                    Text(
                        text = tab.label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                alwaysShowLabel = true,
                selected = selected,
                onClick = {
                    navController.navigate(tab.route) {
                        popUpTo(navController.graph.findStartDestination().id) {
                            saveState = true
                        }
                        launchSingleTop = true
                        restoreState = true
                    }
                }
            )
        }
    }
}
