package com.sakhi.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.unit.dp
import com.sakhi.app.ring.ScanDevice
import com.sakhi.app.ui.UiState
import com.sakhi.app.ui.components.DemoBanner
import com.sakhi.app.ui.components.KeyValueRow
import com.sakhi.app.ui.components.MutedNote
import com.sakhi.app.ui.components.PrimaryButton
import com.sakhi.app.ui.components.SakhiCard
import com.sakhi.app.ui.components.SecondaryButton
import com.sakhi.app.ui.components.SectionLabel
import com.sakhi.app.ui.components.SignalBars
import com.sakhi.app.ui.components.TextAction
import com.sakhi.app.ui.components.WarningBanner
import com.sakhi.app.ui.theme.SakhiAmber
import com.sakhi.app.ui.theme.SakhiCrimson
import com.sakhi.app.ui.theme.SakhiOutline
import com.sakhi.app.ui.theme.SakhiSurface
import com.sakhi.app.ui.theme.SakhiSurfaceHigh
import com.sakhi.app.ui.theme.SakhiTeal
import com.sakhi.app.ui.theme.SakhiTextPrimary
import com.sakhi.app.ui.theme.SakhiTextSecondary

@Composable
fun PairingScreen(
    state: UiState,
    onStartScan: () -> Unit,
    onStopScan: () -> Unit,
    onPair: (ScanDevice) -> Unit,
    onForgetRing: () -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onRequestBlePermissions: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
) {
    var confirmForget by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (state.demoMode) {
            DemoBanner()
            WarningBanner(
                title = "Pairing is unavailable in demo mode",
                body = "Turn demo mode off in Settings to scan for and pair a real SAKHI ring.",
                color = SakhiAmber,
            )
        }

        Text(
            text = "Pair your ring",
            style = MaterialTheme.typography.headlineMedium,
            color = SakhiTextPrimary,
        )
        MutedNote(
            "SAKHI lists nearby devices that advertise the SAKHI service " +
                "5A4B0001-0000-4000-8000-00000000F001, or whose name starts with SAKHI-RING.",
        )

        if (!state.demoMode && !state.blePermissionsGranted) {
            WarningBanner(
                title = "Bluetooth permission needed",
                body = "Scanning and connecting need Bluetooth permission. On Android 11 and older, " +
                    "scan results also require location permission.",
                color = SakhiAmber,
                actionLabel = "Grant permissions",
                onAction = onRequestBlePermissions,
            )
            TextAction("Open app settings", onClick = onOpenAppSettings)
        }

        val pairedAddress = state.settings.pairedAddress
        if (pairedAddress != null) {
            SakhiCard {
                SectionLabel("Saved ring")
                Text(
                    text = state.settings.pairedName ?: "SAKHI ring",
                    style = MaterialTheme.typography.titleLarge,
                    color = SakhiTextPrimary,
                )
                Text(
                    text = pairedAddress,
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = FontFamily.Monospace,
                    color = SakhiTextSecondary,
                )
                KeyValueRow("Status", connectionLabel(state.ringStatus.connection))
                if (state.isConnected) {
                    SecondaryButton(
                        text = "Disconnect",
                        onClick = onDisconnect,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    PrimaryButton(
                        text = "Connect",
                        onClick = onConnect,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                TextAction(
                    text = "Forget ring",
                    onClick = { confirmForget = true },
                    color = SakhiCrimson,
                )
            }
        }

        if (!state.demoMode) {
            SakhiCard {
                SectionLabel("Nearby SAKHI rings")

                if (!state.blePermissionsGranted) {
                    MutedNote("Grant Bluetooth permission to start a scan.")
                } else if (!state.ringStatus.bluetoothEnabled) {
                    WarningBanner(
                        title = "Bluetooth is off",
                        body = "Turn Bluetooth on to scan for your ring.",
                        color = SakhiAmber,
                        actionLabel = "Open Bluetooth settings",
                        onAction = onOpenBluetoothSettings,
                    )
                } else {
                    if (state.scanning) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = SakhiTeal,
                                strokeWidth = 2.dp,
                            )
                            Text(
                                text = "Scanning…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = SakhiTextSecondary,
                            )
                        }
                    }
                    PrimaryButton(
                        text = if (state.scanning) "Stop scan" else "Start scan",
                        onClick = if (state.scanning) onStopScan else onStartScan,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                if (state.scanResults.isEmpty() && !state.scanning) {
                    MutedNote(
                        "No SAKHI rings found yet. Bring the ring close, make sure it is awake, then scan again.",
                    )
                }

                state.scanResults.forEach { device ->
                    ScanRow(device = device, onPair = onPair)
                }
            }
        }

        MutedNote(
            "The ring address is saved on this phone so SAKHI can reconnect later. " +
                "Nothing is uploaded anywhere.",
        )
        Spacer(Modifier.width(1.dp))
    }

    if (confirmForget) {
        AlertDialog(
            onDismissRequest = { confirmForget = false },
            containerColor = SakhiSurface,
            title = { Text("Forget this ring?") },
            text = {
                Text(
                    "SAKHI will stop trying to reconnect. Contacts and SOS history stay on this phone. " +
                        "You can pair the ring again at any time.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmForget = false
                    onForgetRing()
                }) {
                    Text("Forget", color = SakhiCrimson)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmForget = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun ScanRow(device: ScanDevice, onPair: (ScanDevice) -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = SakhiSurfaceHigh,
        border = BorderStroke(1.dp, SakhiOutline),
    ) {
        Row(
            modifier = Modifier
                .clickable { onPair(device) }
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = device.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    color = SakhiTextPrimary,
                )
                Text(
                    text = device.address,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = SakhiTextSecondary,
                )
                Text(
                    text = if (device.serviceAdvertised) {
                        "Advertises the SAKHI service"
                    } else {
                        "Matched by name"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = SakhiTextSecondary,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                SignalBars(bars = device.signalBars)
                Text(
                    text = "${device.rssi} dBm",
                    style = MaterialTheme.typography.bodySmall,
                    color = SakhiTextSecondary,
                )
            }
        }
    }
}
