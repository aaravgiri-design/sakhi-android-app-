package com.sakhi.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sakhi.app.data.SakhiDefaults
import com.sakhi.app.ui.UiState
import com.sakhi.app.ui.components.DemoBadge
import com.sakhi.app.ui.components.KeyValueRow
import com.sakhi.app.ui.components.MutedNote
import com.sakhi.app.ui.components.PrimaryButton
import com.sakhi.app.ui.components.SakhiCard
import com.sakhi.app.ui.components.SecondaryButton
import com.sakhi.app.ui.components.SectionLabel
import com.sakhi.app.ui.components.TextAction
import com.sakhi.app.ui.components.WarningBanner
import com.sakhi.app.ui.theme.SakhiAmber
import com.sakhi.app.ui.theme.SakhiCrimson
import com.sakhi.app.ui.theme.SakhiSurface
import com.sakhi.app.ui.theme.SakhiTeal
import com.sakhi.app.ui.theme.SakhiTextPrimary
import com.sakhi.app.ui.theme.SakhiTextSecondary
import com.sakhi.app.util.TimeFormat

@Composable
fun SettingsScreen(
    state: UiState,
    onSetUserName: (String) -> Unit,
    onSetEmergencyNumber: (String) -> Unit,
    onSetDemoMode: (Boolean) -> Unit,
    onSimulateSos: () -> Unit,
    onTestNotification: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onDeleteAllData: () -> Unit,
    onClearRejected: () -> Unit,
) {
    var editingName by remember { mutableStateOf(false) }
    var editingNumber by remember { mutableStateOf(false) }
    var confirmingDelete by remember { mutableStateOf(false) }
    var showingDiagnostics by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = "Settings",
            style = MaterialTheme.typography.headlineMedium,
            color = SakhiTextPrimary,
        )

        SakhiCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SectionLabel("Ring", modifier = Modifier.weight(1f))
                if (state.demoMode) DemoBadge()
            }
            KeyValueRow("Connection", connectionLabel(state.ringStatus.connection))
            KeyValueRow("Battery reading", state.batteryLabel)
            KeyValueRow(
                label = "Firmware protocol",
                value = state.ringStatus.protocolVersion?.let { "v$it" } ?: "-- (not received)",
            )
            KeyValueRow(
                label = "Paired ring",
                value = state.settings.pairedName
                    ?: state.settings.pairedAddress
                    ?: "None",
            )
            state.ringStatus.flags?.let { flags ->
                KeyValueRow(
                    label = "Ring flags",
                    value = buildString {
                        if (flags.sosActive) append("SOS active · ")
                        if (flags.charging) append("Charging · ")
                        if (flags.lowBattery) append("Low battery")
                    }.trim().trimEnd('·').trim().ifEmpty { "None" },
                )
            }
            MutedNote(
                "Battery and protocol values appear only after the ring reports them. " +
                    "SAKHI never estimates a battery level.",
            )
            state.ringStatus.lastError?.let { error ->
                MutedNote("Last ring error: $error")
            }
        }

        SakhiCard {
            SectionLabel("You")
            TapRow(
                title = "Your name (optional)",
                value = state.settings.userName ?: "Not set",
                actionLabel = "Edit",
                onAction = { editingName = true },
            )
            MutedNote("If set, your name is included in the SOS location message.")
            TapRow(
                title = "Emergency number",
                value = state.settings.emergencyNumber,
                actionLabel = "Change",
                onAction = { editingNumber = true },
            )
            MutedNote(
                "Used by the \"Call\" button on the SOS card. The phone's dialer opens with this " +
                    "number filled in; SAKHI never places the call itself.",
            )
        }

        SakhiCard {
            SectionLabel("Alerts and reliability")
            if (!state.notificationsAvailable) {
                WarningBanner(
                    title = "Notifications are blocked",
                    body = "You may not be alerted when SAKHI is closed.",
                    color = SakhiAmber,
                    actionLabel = "Notification settings",
                    onAction = onOpenNotificationSettings,
                )
            }
            MutedNote(
                "Android may delay or drop notifications, and messages you prepare are only sent when " +
                    "you press Send. SAKHI cannot guarantee that an alert reaches anyone.",
            )
            PrimaryButton(
                text = "Send test notification",
                onClick = onTestNotification,
                modifier = Modifier.fillMaxWidth(),
            )
            SecondaryButton(
                text = "Battery optimization settings",
                onClick = onOpenBatterySettings,
                modifier = Modifier.fillMaxWidth(),
            )
            MutedNote(
                "Choose SAKHI in the list and set it to Unrestricted if Android keeps pausing " +
                    "Bluetooth updates. This cannot guarantee that alerts arrive.",
            )
            TextAction("Open app permissions", onClick = onOpenAppSettings)
        }

        SakhiCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Demo mode",
                            style = MaterialTheme.typography.titleLarge,
                            color = SakhiTextPrimary,
                        )
                        if (state.demoMode) DemoBadge()
                    }
                    MutedNote("Off by default. Simulated battery and SOS data for trying the app.")
                }
                Switch(checked = state.demoMode, onCheckedChange = onSetDemoMode)
            }
            MutedNote(
                "While demo mode is on, every screen is labelled DEMO and no real ring connection exists. " +
                    "The simulated SOS is created only when you tap the button below.",
            )
            SecondaryButton(
                text = "Simulate SOS",
                onClick = onSimulateSos,
                modifier = Modifier.fillMaxWidth(),
                enabled = state.demoMode,
            )
            if (state.demoMode && !state.isConnected) {
                MutedNote("Connect the demo ring on the Dashboard first.")
            }
            if (state.demoMode) {
                state.ringStatus.lastAckSequence?.let { sequence ->
                    MutedNote("Simulated ack written for sequence $sequence.")
                }
            }
        }

        SakhiCard {
            SectionLabel("Privacy")
            MutedNote(
                "SAKHI stores your emergency contacts, SOS history and settings in this app's private " +
                    "storage on this phone. Your agreed location and the prepared message text are saved " +
                    "with the SOS event so you can review them later.",
            )
            MutedNote(
                "Nothing is uploaded. V1 has no accounts, no server, no cloud sync and no analytics. " +
                    "Android backup is disabled for this app.",
            )
            MutedNote(
                "SOS alerts are delivered only as local notifications on this phone. SAKHI cannot " +
                    "notify your contacts; it can only prepare a message for you to send.",
            )
            SecondaryButton(
                text = "Delete all data",
                onClick = { confirmingDelete = true },
                modifier = Modifier.fillMaxWidth(),
                contentColor = SakhiCrimson,
            )
        }

        SakhiCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SectionLabel("Diagnostics", modifier = Modifier.weight(1f))
                TextAction(
                    text = if (showingDiagnostics) "Hide" else "Show",
                    onClick = { showingDiagnostics = !showingDiagnostics },
                )
            }
            MutedNote(
                "Rejected SOS packets: ${state.rejectedPackets.size}. These are never shown as SOS " +
                    "alerts; they are listed here for debugging the ring firmware.",
            )
            if (showingDiagnostics) {
                if (state.rejectedPackets.isEmpty()) {
                    MutedNote("Nothing rejected so far.")
                } else {
                    state.rejectedPackets.forEach { packet ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "${TimeFormat.dateTime(packet.receivedAt)} · ${packet.reason}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = SakhiAmber,
                            )
                            Text(
                                text = packet.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = SakhiTextSecondary,
                            )
                            if (packet.hex.isNotEmpty()) {
                                Text(
                                    text = packet.hex,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    color = SakhiTextSecondary,
                                )
                            }
                        }
                    }
                    TextAction("Clear debug list", onClick = onClearRejected)
                }
                MutedNote(
                    "Debug list is kept in memory only and is cleared when the app process ends.",
                )
            }
        }

        SakhiCard {
            SectionLabel("About")
            KeyValueRow("App version", "1.0.0 (V1)")
            KeyValueRow("Ring protocol", "v1")
            MutedNote("SAKHI is a companion app, not an emergency service. Call your local emergency number if you can.")
        }
    }

    if (editingName) {
        TextInputDialog(
            title = "Your name",
            label = "Name included in prepared messages",
            initial = state.settings.userName.orEmpty(),
            keyboardType = KeyboardType.Text,
            allowEmpty = true,
            onDismiss = { editingName = false },
            onSave = { value ->
                onSetUserName(value)
                editingName = false
            },
        )
    }

    if (editingNumber) {
        TextInputDialog(
            title = "Emergency number",
            label = "Number dialled by the Call button",
            initial = state.settings.emergencyNumber,
            keyboardType = KeyboardType.Phone,
            allowEmpty = false,
            fallback = SakhiDefaults.EMERGENCY_NUMBER,
            onDismiss = { editingNumber = false },
            onSave = { value ->
                onSetEmergencyNumber(value)
                editingNumber = false
            },
        )
    }

    if (confirmingDelete) {
        AlertDialog(
            onDismissRequest = { confirmingDelete = false },
            containerColor = SakhiSurface,
            title = { Text("Delete all SAKHI data?") },
            text = {
                Text(
                    "This removes every contact, the complete SOS history and all settings from this " +
                        "phone, and forgets the paired ring. It cannot be undone. If demo mode is on, it " +
                        "is turned off.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmingDelete = false
                    onDeleteAllData()
                }) {
                    Text("Delete all data", color = SakhiCrimson)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmingDelete = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun TapRow(
    title: String,
    value: String,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = SakhiTextSecondary,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                color = SakhiTextPrimary,
            )
        }
        TextAction(text = actionLabel, onClick = onAction, color = SakhiTeal)
    }
}

@Composable
private fun TextInputDialog(
    title: String,
    label: String,
    initial: String,
    keyboardType: KeyboardType,
    allowEmpty: Boolean,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    fallback: String? = null,
) {
    var value by remember { mutableStateOf(initial) }
    val canSave = allowEmpty || value.isNotBlank() || fallback != null

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SakhiSurface,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    label = { Text(label) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (fallback != null) {
                    MutedNote("Leave empty to use the default $fallback.")
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val finalValue = value.trim().ifEmpty { fallback.orEmpty() }
                    onSave(finalValue)
                },
                enabled = canSave,
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
