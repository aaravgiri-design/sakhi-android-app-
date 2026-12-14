package com.sakhi.app.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sakhi.app.data.SosRecord
import com.sakhi.app.ring.ConnectionState
import com.sakhi.app.ring.RingProtocol
import com.sakhi.app.ring.SosCodec
import com.sakhi.app.ui.UiState
import com.sakhi.app.ui.components.DemoBadge
import com.sakhi.app.ui.components.DemoBanner
import com.sakhi.app.ui.components.KeyValueRow
import com.sakhi.app.ui.components.MutedNote
import com.sakhi.app.ui.components.PrimaryButton
import com.sakhi.app.ui.components.SakhiCard
import com.sakhi.app.ui.components.SecondaryButton
import com.sakhi.app.ui.components.SectionLabel
import com.sakhi.app.ui.components.StatusDot
import com.sakhi.app.ui.components.TextAction
import com.sakhi.app.ui.components.WarningBanner
import com.sakhi.app.ui.theme.SakhiAmber
import com.sakhi.app.ui.theme.SakhiCrimson
import com.sakhi.app.ui.theme.SakhiCrimsonDeep
import com.sakhi.app.ui.theme.SakhiTeal
import com.sakhi.app.ui.theme.SakhiTextPrimary
import com.sakhi.app.ui.theme.SakhiTextSecondary
import com.sakhi.app.util.TimeFormat

@Composable
fun DashboardScreen(
    state: UiState,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onPairRing: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onAcknowledge: (Long) -> Unit,
    onDismiss: (Long) -> Unit,
    onSendLocation: (Long) -> Unit,
    onCallEmergency: () -> Unit,
    onOpenContacts: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (state.demoMode) {
            DemoBanner()
        }

        state.activeSos?.let { sos ->
            SosActivePanel(
                state = state,
                sos = sos,
                onSendLocation = onSendLocation,
                onCallEmergency = onCallEmergency,
                onAcknowledge = onAcknowledge,
                onDismiss = onDismiss,
                onOpenContacts = onOpenContacts,
            )
        }

        if (state.activeSos == null) {
            SakhiCard {
                SectionLabel("SOS status")
                Text(
                    text = "No active SOS",
                    style = MaterialTheme.typography.headlineSmall,
                    color = SakhiTextPrimary,
                )
                MutedNote(
                    "If your ring sends an SOS, this card turns red, shows the time this phone " +
                        "received it, and offers a location message and a call button.",
                )
            }
        }

        if (!state.ringStatus.bluetoothEnabled) {
            WarningBanner(
                title = "Bluetooth is off",
                body = "The ring cannot send SOS events while Bluetooth is off. Turn it on, then reconnect.",
                color = SakhiAmber,
                actionLabel = "Open Bluetooth settings",
                onAction = onOpenBluetoothSettings,
            )
        }

        BatteryBanner(state)

        if (!state.demoMode && !state.blePermissionsGranted) {
            WarningBanner(
                title = "Bluetooth permission not granted",
                body = "Without it SAKHI cannot scan, connect or receive SOS events. You can grant it in system settings.",
                color = SakhiAmber,
                actionLabel = "Open app settings",
                onAction = onOpenAppSettings,
            )
        }

        if (!state.notificationsAvailable) {
            WarningBanner(
                title = "Notifications are blocked",
                body = "SAKHI can still show an SOS while it is open, but you may not be alerted when it is closed. " +
                    "Alerts are never guaranteed.",
                color = SakhiAmber,
                actionLabel = "Notification settings",
                onAction = onOpenNotificationSettings,
            )
        }

        RingStatusCard(
            state = state,
            onConnect = onConnect,
            onDisconnect = onDisconnect,
            onPairRing = onPairRing,
        )

        state.acknowledgedSos?.let { sos ->
            SakhiCard {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    StatusDot(color = SakhiTeal, pulsing = false, size = 9.dp)
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "SOS acknowledged",
                            style = MaterialTheme.typography.titleLarge,
                            color = SakhiTextPrimary,
                        )
                        Text(
                            text = "Received ${TimeFormat.dateTime(sos.arrivalTime)}. Dismiss to clear this summary.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = SakhiTextSecondary,
                        )
                    }
                }
                TextAction("Dismiss", onClick = { onDismiss(sos.id) })
            }
        }

        MutedNote(
            "SAKHI never contacts anyone automatically and cannot guarantee that an alert reaches someone. " +
                "It shows what the ring reported and helps you contact people yourself.",
        )
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun BatteryBanner(state: UiState) {
    val percent = state.ringStatus.batteryPercent
    val ringReportedLow = state.ringStatus.flags?.lowBattery == true
    when {
        percent != null && percent <= RingProtocol.LOW_BATTERY_CRITICAL_PERCENT -> WarningBanner(
            title = "Ring battery critical: $percent%",
            body = "Charge the ring now. If the battery runs out, the ring cannot send SOS events.",
            color = SakhiCrimson,
        )

        (percent != null && percent <= RingProtocol.LOW_BATTERY_WARN_PERCENT) || ringReportedLow -> WarningBanner(
            title = if (percent != null) "Ring battery low: $percent%" else "Ring reports low battery",
            body = "Charge your ring soon so it can keep sending SOS events.",
            color = SakhiAmber,
        )
    }
}

@Composable
private fun SosActivePanel(
    state: UiState,
    sos: SosRecord,
    onSendLocation: (Long) -> Unit,
    onCallEmergency: () -> Unit,
    onAcknowledge: (Long) -> Unit,
    onDismiss: (Long) -> Unit,
    onOpenContacts: () -> Unit,
) {
    SakhiCard(
        containerColor = SakhiCrimsonDeep,
        borderColor = SakhiCrimson.copy(alpha = 0.7f),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            StatusDot(color = SakhiCrimson, pulsing = true, size = 12.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    text = "SOS RECEIVED",
                    style = MaterialTheme.typography.labelSmall,
                    color = SakhiCrimson,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Possible emergency",
                    style = MaterialTheme.typography.headlineMedium,
                    color = SakhiTextPrimary,
                )
            }
        }

        Text(
            text = "Received on this phone at ${TimeFormat.dateTime(sos.arrivalTime)}",
            style = MaterialTheme.typography.bodyLarge,
            color = SakhiTextPrimary,
        )

        KeyValueRow("Battery at event", sos.batteryPercent?.let { "$it%" } ?: "--")
        KeyValueRow("Sequence", sos.sequence.toString(), monospace = true)
        KeyValueRow("Ring uptime", SosCodec.formatUptime(sos.ringUptimeMs))

        if (state.preparingLocation) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = SakhiCrimson,
                trackColor = SakhiCrimson.copy(alpha = 0.2f),
            )
            MutedNote("Getting a location fix. This can take up to 15 seconds.")
        }

        PrimaryButton(
            text = "Send my location to contacts",
            onClick = { onSendLocation(sos.id) },
            modifier = Modifier.fillMaxWidth(),
            enabled = !state.preparingLocation,
            containerColor = SakhiCrimson,
        )

        if (state.sosContacts.isEmpty()) {
            MutedNote("No contact is marked to receive SOS messages yet.")
            TextAction("Choose a contact", onClick = onOpenContacts, color = SakhiCrimson)
        } else {
            MutedNote("Prepared for: " + state.sosContacts.joinToString { it.name })
        }

        SecondaryButton(
            text = "Call ${state.settings.emergencyNumber}",
            onClick = onCallEmergency,
            modifier = Modifier.fillMaxWidth(),
            contentColor = SakhiCrimson,
        )

        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextAction(
                text = "Acknowledge",
                onClick = { onAcknowledge(sos.id) },
                color = SakhiTextPrimary,
            )
            TextAction(
                text = "Dismiss",
                onClick = { onDismiss(sos.id) },
                color = SakhiTextSecondary,
            )
        }

        MutedNote(
            "Nothing was sent automatically. You choose what to share and must press Send in your messaging app. " +
                "Alerts are not guaranteed to reach anyone.",
        )
    }
}

/**
 * The SOS state cannot be missed: while an SOS is unhandled it covers the whole screen,
 * on top of the Dashboard card, until the user acknowledges or dismisses it.
 */
@Composable
fun SosFullScreenState(
    state: UiState,
    sos: SosRecord,
    onSendLocation: (Long) -> Unit,
    onCallEmergency: () -> Unit,
    onAcknowledge: (Long) -> Unit,
    onDismiss: (Long) -> Unit,
    onOpenContacts: () -> Unit,
    onHide: () -> Unit,
) {
    Dialog(
        onDismissRequest = { },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF17070C)) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    StatusDot(color = SakhiCrimson, pulsing = true, size = 14.dp)
                    Text(
                        text = "SOS RECEIVED",
                        style = MaterialTheme.typography.labelSmall,
                        color = SakhiCrimson,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.weight(1f))
                    if (state.demoMode) DemoBadge()
                    TextAction(
                        text = "Hide",
                        onClick = onHide,
                        color = SakhiTextSecondary,
                    )
                }

                Text(
                    text = "Possible emergency",
                    style = MaterialTheme.typography.displaySmall,
                    color = SakhiTextPrimary,
                )
                Text(
                    text = "Received on this phone at ${TimeFormat.dateTime(sos.arrivalTime)}",
                    style = MaterialTheme.typography.bodyLarge,
                    color = SakhiTextPrimary,
                )

                KeyValueRow("Battery at event", sos.batteryPercent?.let { "$it%" } ?: "--")
                KeyValueRow("Sequence", sos.sequence.toString(), monospace = true)
                KeyValueRow("Ring uptime", SosCodec.formatUptime(sos.ringUptimeMs))

                if (state.preparingLocation) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = SakhiCrimson,
                        trackColor = SakhiCrimson.copy(alpha = 0.2f),
                    )
                    MutedNote("Getting a location fix. This can take up to 15 seconds.")
                }

                PrimaryButton(
                    text = "Send my location to contacts",
                    onClick = { onSendLocation(sos.id) },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !state.preparingLocation,
                    containerColor = SakhiCrimson,
                )
                if (state.sosContacts.isEmpty()) {
                    MutedNote("No contact is marked to receive SOS messages yet.")
                    TextAction("Choose a contact", onClick = onOpenContacts, color = SakhiCrimson)
                }
                SecondaryButton(
                    text = "Call ${state.settings.emergencyNumber}",
                    onClick = onCallEmergency,
                    modifier = Modifier.fillMaxWidth(),
                    contentColor = SakhiCrimson,
                )

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextAction(
                        text = "Acknowledge",
                        onClick = { onAcknowledge(sos.id) },
                        color = SakhiTextPrimary,
                    )
                    TextAction(
                        text = "Dismiss",
                        onClick = { onDismiss(sos.id) },
                        color = SakhiTextSecondary,
                    )
                }

                MutedNote(
                    "Nothing was sent automatically. You choose what to share and must press Send in " +
                        "your messaging app. Alerts are not guaranteed to reach anyone.",
                )
            }
        }
    }
}

@Composable
private fun RingStatusCard(
    state: UiState,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onPairRing: () -> Unit,
) {
    val status = state.ringStatus
    // Without a saved ring there is nothing to be "disconnected" from yet.
    val connection = if (!state.demoMode &&
        state.settings.pairedAddress == null &&
        status.connection == ConnectionState.DISCONNECTED
    ) {
        ConnectionState.NOT_PAIRED
    } else {
        status.connection
    }
    val pulsing = connection == ConnectionState.SCANNING ||
        connection == ConnectionState.CONNECTING ||
        connection == ConnectionState.RECONNECTING
    val statusColor by animateColorAsState(
        targetValue = when (connection) {
            ConnectionState.CONNECTED -> SakhiTeal
            ConnectionState.SCANNING,
            ConnectionState.CONNECTING,
            ConnectionState.RECONNECTING,
            -> SakhiAmber

            else -> SakhiTextSecondary
        },
        animationSpec = tween(durationMillis = 450),
        label = "ring-status-colour",
    )

    SakhiCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            StatusDot(color = statusColor, pulsing = pulsing, size = 11.dp)
            Column(Modifier.weight(1f)) {
                SectionLabel("Ring connection")
                Text(
                    text = connectionLabel(connection),
                    style = MaterialTheme.typography.headlineMedium,
                    color = SakhiTextPrimary,
                )
                Text(
                    text = connectionSubtitle(state),
                    style = MaterialTheme.typography.bodyMedium,
                    color = SakhiTextSecondary,
                )
            }
            if (state.demoMode) DemoBadge()
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(Modifier.weight(1f)) {
                SectionLabel("Ring battery")
                Text(
                    text = state.batteryLabel,
                    style = MaterialTheme.typography.headlineSmall,
                    color = if (status.batteryPercent != null &&
                        status.batteryPercent <= RingProtocol.LOW_BATTERY_WARN_PERCENT
                    ) {
                        SakhiAmber
                    } else {
                        SakhiTextPrimary
                    },
                )
                Text(
                    text = batteryHint(state),
                    style = MaterialTheme.typography.bodySmall,
                    color = SakhiTextSecondary,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                SectionLabel("Protocol")
                Text(
                    text = status.protocolVersion?.let { "v$it" } ?: "--",
                    style = MaterialTheme.typography.headlineSmall,
                    color = SakhiTextPrimary,
                )
                Text(
                    text = if (status.protocolVersion == null) "not received" else "firmware",
                    style = MaterialTheme.typography.bodySmall,
                    color = SakhiTextSecondary,
                )
            }
        }

        when {
            state.isConnected -> SecondaryButton(
                text = "Disconnect",
                onClick = onDisconnect,
                modifier = Modifier.fillMaxWidth(),
            )

            state.demoMode -> PrimaryButton(
                text = "Connect demo ring",
                onClick = onConnect,
                modifier = Modifier.fillMaxWidth(),
            )

            state.settings.pairedAddress == null -> PrimaryButton(
                text = "Pair your ring",
                onClick = onPairRing,
                modifier = Modifier.fillMaxWidth(),
            )

            else -> {
                PrimaryButton(
                    text = "Connect",
                    onClick = onConnect,
                    modifier = Modifier.fillMaxWidth(),
                )
                TextAction("Pair a different ring", onClick = onPairRing)
            }
        }

        if (connection == ConnectionState.RECONNECTING) {
            MutedNote(
                "Retry ${status.reconnectAttempt}. The app keeps trying with longer gaps and stops " +
                    "when you tap Disconnect.",
            )
        }
        status.message?.let { message ->
            if (connection != ConnectionState.CONNECTED) {
                MutedNote(message)
            }
        }
    }
}

internal fun connectionLabel(state: ConnectionState): String = when (state) {
    ConnectionState.NOT_PAIRED -> "Not paired"
    ConnectionState.SCANNING -> "Scanning"
    ConnectionState.CONNECTING -> "Connecting"
    ConnectionState.CONNECTED -> "Connected"
    ConnectionState.DISCONNECTED -> "Disconnected"
    ConnectionState.RECONNECTING -> "Reconnecting"
}

private fun connectionSubtitle(state: UiState): String {
    val status = state.ringStatus
    return when (status.connection) {
        ConnectionState.CONNECTED -> buildString {
            append(status.deviceName ?: "SAKHI ring")
            status.deviceAddress?.let { append(" · $it") }
        }

        ConnectionState.DISCONNECTED ->
            if (state.settings.pairedAddress == null) {
                "Pair your SAKHI ring to receive SOS events."
            } else {
                "Tap Connect to reach your saved ring."
            }

        ConnectionState.NOT_PAIRED -> "Pair your SAKHI ring to receive SOS events."
        ConnectionState.SCANNING -> "Looking for SAKHI rings nearby…"
        ConnectionState.CONNECTING -> "Opening a BLE connection…"
        ConnectionState.RECONNECTING -> "Connection lost. Retrying automatically."
    }
}

private fun batteryHint(state: UiState): String {
    val status = state.ringStatus
    if (status.batteryPercent == null) {
        return if (state.demoMode) "Not received yet" else "Not received yet"
    }
    val updated = status.batteryUpdatedAt?.let { TimeFormat.ago(it) } ?: "just now"
    val source = if (state.demoMode) "simulated" else "from ring"
    return "$source · $updated"
}
