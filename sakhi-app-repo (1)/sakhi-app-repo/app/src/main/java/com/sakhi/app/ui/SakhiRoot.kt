package com.sakhi.app.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sakhi.app.permissions.SakhiPermissions
import com.sakhi.app.ring.ConnectionState
import com.sakhi.app.ui.components.DemoBadge
import com.sakhi.app.ui.components.StatusDot
import com.sakhi.app.ui.screens.ContactsScreen
import com.sakhi.app.ui.screens.DashboardScreen
import com.sakhi.app.ui.screens.HistoryDetailScreen
import com.sakhi.app.ui.screens.HistoryScreen
import com.sakhi.app.ui.screens.PairingScreen
import com.sakhi.app.ui.screens.SettingsScreen
import com.sakhi.app.ui.screens.SosFullScreenState
import com.sakhi.app.ui.theme.SakhiAmber
import com.sakhi.app.ui.theme.SakhiBackground
import com.sakhi.app.ui.theme.SakhiCrimson
import com.sakhi.app.ui.theme.SakhiSurface
import com.sakhi.app.ui.theme.SakhiTeal
import com.sakhi.app.ui.theme.SakhiTealDeep
import com.sakhi.app.ui.theme.SakhiTextPrimary
import com.sakhi.app.ui.theme.SakhiTextSecondary
import com.sakhi.app.ui.theme.SakhiTheme

private data class HomeTab(val screen: Screen, val label: String, val icon: ImageVector)

private val homeTabs = listOf(
    HomeTab(Screen.Dashboard, "Dashboard", Icons.Filled.Home),
    HomeTab(Screen.Contacts, "Contacts", Icons.Filled.Person),
    HomeTab(Screen.History, "History", Icons.AutoMirrored.Filled.List),
    HomeTab(Screen.Settings, "Settings", Icons.Filled.Settings),
)

@Composable
fun SakhiRoot(viewModel: SakhiViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    var showNotificationRationale by remember { mutableStateOf(false) }
    var pendingLocationAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    // The full-screen SOS state appears for every newly received event; the user can hide
    // it to reach the rest of the app while it stays on the Dashboard.
    var sosOverlayHidden by remember { mutableStateOf(false) }
    LaunchedEffect(state.activeSos?.id) { sosOverlayHidden = false }

    val blePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        viewModel.refreshPermissions()
        if (result.values.all { it }) viewModel.startScan() else viewModel.onBlePermissionDenied()
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        viewModel.refreshPermissions()
        val action = pendingLocationAction
        pendingLocationAction = null
        // Approximate (coarse) location is still usable; the message reports its accuracy.
        val granted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            result[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
            viewModel.state.value.locationPermissionGranted
        if (granted) {
            action?.invoke()
        } else {
            viewModel.onLocationPermissionDenied()
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        viewModel.refreshPermissions()
        if (granted) viewModel.sendTestNotification() else viewModel.onNotificationPermissionDenied()
    }

    val requestBlePermissions: () -> Unit = {
        blePermissionLauncher.launch(SakhiPermissions.blePermissions().toTypedArray())
    }

    val requestNotifications: () -> Unit = {
        val missingPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !SakhiPermissions.hasNotificationPermission(context)
        when {
            !state.notificationsAvailable && missingPermission -> showNotificationRationale = true
            !state.notificationsAvailable -> viewModel.onNotificationsBlockedInSystem()
            else -> viewModel.sendTestNotification()
        }
    }

    val sendLocation: (Long) -> Unit = { recordId ->
        if (state.locationPermissionGranted) {
            viewModel.prepareLocationMessage(recordId)
        } else {
            pendingLocationAction = { viewModel.prepareLocationMessage(recordId) }
            locationPermissionLauncher.launch(SakhiPermissions.locationPermissions())
        }
    }

    BackHandler(enabled = state.canGoBack) { viewModel.back() }

    LaunchedEffect(state.pendingSms) {
        val pending = state.pendingSms ?: return@LaunchedEffect
        try {
            context.startActivity(pending.intent)
        } catch (notFound: ActivityNotFoundException) {
            viewModel.onSmsAppMissing()
        }
        viewModel.consumePendingSms()
    }

    LaunchedEffect(state.snackbar) {
        val message = state.snackbar ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.consumeSnackbar()
    }

    SakhiTheme {
        Scaffold(
            containerColor = SakhiBackground,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                SakhiTopBar(
                    title = titleFor(state.screen),
                    demo = state.demoMode,
                    connection = state.ringStatus.connection,
                    onBack = if (state.canGoBack) viewModel::back else null,
                )
            },
            bottomBar = {
                SakhiBottomBar(
                    current = state.screen,
                    onSelect = viewModel::navigateToTab,
                )
            },
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (state.activeSos != null && state.screen != Screen.Dashboard) {
                    SosStrip(onClick = { viewModel.navigateToTab(Screen.Dashboard) })
                }
                Box(Modifier.weight(1f)) {
                    when (state.screen) {
                        Screen.Dashboard -> DashboardScreen(
                            state = state,
                            onConnect = viewModel::connectRing,
                            onDisconnect = viewModel::disconnectRing,
                            onPairRing = { viewModel.navigate(Screen.Pairing) },
                            onOpenBluetoothSettings = viewModel::openBluetoothSettings,
                            onOpenAppSettings = viewModel::openAppSettings,
                            onOpenNotificationSettings = {
                                openIntent(context, viewModel.notificationSettingsIntent())
                            },
                            onAcknowledge = viewModel::acknowledgeSos,
                            onDismiss = viewModel::dismissSos,
                            onSendLocation = sendLocation,
                            onCallEmergency = viewModel::callEmergencyNumber,
                            onOpenContacts = { viewModel.navigateToTab(Screen.Contacts) },
                        )

                        Screen.Pairing -> PairingScreen(
                            state = state,
                            onStartScan = viewModel::startScan,
                            onStopScan = viewModel::stopScan,
                            onPair = viewModel::pairWith,
                            onForgetRing = viewModel::forgetRing,
                            onConnect = viewModel::connectRing,
                            onDisconnect = viewModel::disconnectRing,
                            onRequestBlePermissions = requestBlePermissions,
                            onOpenAppSettings = viewModel::openAppSettings,
                            onOpenBluetoothSettings = viewModel::openBluetoothSettings,
                        )

                        Screen.Contacts -> ContactsScreen(
                            state = state,
                            onAdd = viewModel::addContact,
                            onUpdate = viewModel::updateContact,
                            onDelete = viewModel::deleteContact,
                            onToggleReceivesSos = viewModel::toggleReceivesSos,
                        )

                        Screen.History -> HistoryScreen(
                            state = state,
                            onOpen = viewModel::openHistoryDetail,
                            onClear = viewModel::clearHistory,
                        )

                        Screen.HistoryDetail -> HistoryDetailScreen(
                            state = state,
                            onAcknowledge = viewModel::acknowledgeSos,
                            onDismiss = viewModel::dismissSos,
                            onSendLocation = sendLocation,
                            onCallEmergency = viewModel::callEmergencyNumber,
                        )

                        Screen.Settings -> SettingsScreen(
                            state = state,
                            onSetUserName = viewModel::setUserName,
                            onSetEmergencyNumber = viewModel::setEmergencyNumber,
                            onSetDemoMode = viewModel::setDemoMode,
                            onSimulateSos = viewModel::simulateSos,
                            onTestNotification = requestNotifications,
                            onOpenNotificationSettings = {
                                openIntent(context, viewModel.notificationSettingsIntent())
                            },
                            onOpenAppSettings = viewModel::openAppSettings,
                            onOpenBatterySettings = viewModel::openBatteryOptimizationSettings,
                            onDeleteAllData = viewModel::deleteAllData,
                            onClearRejected = viewModel::clearRejectedPackets,
                        )
                    }
                }
            }
        }

        // An unhandled SOS takes over the screen, whichever tab the user is on.
        val activeSos = state.activeSos
        if (activeSos != null && !sosOverlayHidden) {
            SosFullScreenState(
                state = state,
                sos = activeSos,
                onSendLocation = sendLocation,
                onCallEmergency = viewModel::callEmergencyNumber,
                onAcknowledge = viewModel::acknowledgeSos,
                onDismiss = viewModel::dismissSos,
                onOpenContacts = {
                    sosOverlayHidden = true
                    viewModel.navigateToTab(Screen.Contacts)
                },
                onHide = { sosOverlayHidden = true },
            )
        }

        if (state.onboardingVisible) {
            AlertDialog(
                onDismissRequest = { },
                containerColor = SakhiSurface,
                title = { Text("Keep SAKHI running") },
                text = {
                    Text(
                        "Keep SAKHI open or allow it to run in the background. Android may stop " +
                            "Bluetooth updates when apps are closed. Alerts may be delayed or not delivered.",
                    )
                },
                confirmButton = {
                    TextButton(onClick = viewModel::dismissOnboarding) {
                        Text("I understand")
                    }
                },
                dismissButton = {
                    TextButton(onClick = {
                        viewModel.dismissOnboarding()
                        openIntent(context, SakhiPermissions.batteryOptimizationSettingsIntent())
                    }) {
                        Text("Battery settings")
                    }
                },
            )
        }

        if (showNotificationRationale) {
            AlertDialog(
                onDismissRequest = { showNotificationRationale = false },
                containerColor = SakhiSurface,
                title = { Text("Allow notifications?") },
                text = {
                    Text(
                        "SAKHI posts a local notification when the ring sends an SOS, so you notice it " +
                            "when the app is in the background. Notifications are a convenience, not a " +
                            "guarantee: Android can delay or block them, and SAKHI cannot reach your " +
                            "contacts on its own. You can change this later in system settings.",
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        showNotificationRationale = false
                        viewModel.confirmNotificationsExplained()
                        val permission = SakhiPermissions.notificationPermission()
                        if (permission != null) {
                            notificationPermissionLauncher.launch(permission)
                        }
                    }) {
                        Text("Allow")
                    }
                },
                dismissButton = {
                    TextButton(onClick = {
                        showNotificationRationale = false
                        viewModel.onNotificationPermissionDenied()
                    }) {
                        Text("Not now")
                    }
                },
            )
        }
    }
}

@Composable
private fun SakhiTopBar(
    title: String,
    demo: Boolean,
    connection: ConnectionState,
    onBack: (() -> Unit)?,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SakhiBackground)
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (onBack != null) {
                IconButton(onClick = onBack, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = SakhiTextPrimary,
                    )
                }
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = "SAKHI",
                    style = MaterialTheme.typography.labelSmall,
                    color = SakhiTeal,
                    letterSpacing = 3.sp,
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = SakhiTextPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (demo) {
                DemoBadge(modifier = Modifier.padding(end = 6.dp))
            }
            StatusDot(
                color = when (connection) {
                    ConnectionState.CONNECTED -> SakhiTeal
                    ConnectionState.SCANNING,
                    ConnectionState.CONNECTING,
                    ConnectionState.RECONNECTING,
                    -> SakhiAmber

                    else -> SakhiTextSecondary
                },
                pulsing = connection == ConnectionState.CONNECTING ||
                    connection == ConnectionState.RECONNECTING ||
                    connection == ConnectionState.SCANNING,
                size = 8.dp,
            )
        }
    }
}

@Composable
private fun SosStrip(onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(SakhiCrimson.copy(alpha = 0.18f))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        StatusDot(color = SakhiCrimson, pulsing = true, size = 8.dp)
        Text(
            text = "SOS received — open the Dashboard",
            style = MaterialTheme.typography.labelLarge,
            color = SakhiCrimson,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "View",
            style = MaterialTheme.typography.labelLarge,
            color = SakhiCrimson,
        )
    }
}

@Composable
private fun SakhiBottomBar(current: Screen, onSelect: (Screen) -> Unit) {
    NavigationBar(containerColor = SakhiSurface, tonalElevation = 0.dp) {
        homeTabs.forEach { tab ->
            NavigationBarItem(
                selected = current == tab.screen ||
                    (tab.screen == Screen.History && current == Screen.HistoryDetail),
                onClick = { onSelect(tab.screen) },
                icon = {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = tab.label,
                    )
                },
                label = {
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.bodySmall,
                    )
                },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = SakhiTeal,
                    selectedTextColor = SakhiTeal,
                    indicatorColor = SakhiTealDeep,
                    unselectedIconColor = SakhiTextSecondary,
                    unselectedTextColor = SakhiTextSecondary,
                ),
            )
        }
    }
}

private fun titleFor(screen: Screen): String = when (screen) {
    Screen.Dashboard -> "Dashboard"
    Screen.Pairing -> "Pair ring"
    Screen.Contacts -> "Contacts"
    Screen.History -> "History"
    Screen.HistoryDetail -> "SOS detail"
    Screen.Settings -> "Settings"
}

private fun openIntent(context: Context, intent: Intent) {
    try {
        context.startActivity(intent)
    } catch (notFound: ActivityNotFoundException) {
        // Nothing else to do: the settings screen simply does not exist here.
    }
}
