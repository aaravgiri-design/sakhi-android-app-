package com.sakhi.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import com.sakhi.app.data.SosRecord
import com.sakhi.app.data.SosUserState
import com.sakhi.app.ring.SosCodec
import com.sakhi.app.ui.UiState
import com.sakhi.app.ui.components.KeyValueRow
import com.sakhi.app.ui.components.MutedNote
import com.sakhi.app.ui.components.Pill
import com.sakhi.app.ui.components.PrimaryButton
import com.sakhi.app.ui.components.SakhiCard
import com.sakhi.app.ui.components.SecondaryButton
import com.sakhi.app.ui.components.SectionLabel
import com.sakhi.app.ui.components.TextAction
import com.sakhi.app.ui.theme.SakhiAmber
import com.sakhi.app.ui.theme.SakhiCrimson
import com.sakhi.app.ui.theme.SakhiOutline
import com.sakhi.app.ui.theme.SakhiSurface
import com.sakhi.app.ui.theme.SakhiSurfaceHigh
import com.sakhi.app.ui.theme.SakhiTeal
import com.sakhi.app.ui.theme.SakhiTextPrimary
import com.sakhi.app.ui.theme.SakhiTextSecondary
import com.sakhi.app.util.TimeFormat

@Composable
fun HistoryScreen(
    state: UiState,
    onOpen: (SosRecord) -> Unit,
    onClear: () -> Unit,
) {
    var confirmClear by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "SOS history",
                    style = MaterialTheme.typography.headlineMedium,
                    color = SakhiTextPrimary,
                )
                MutedNote("Newest first. Times are when this phone received the event.")
            }
            if (state.history.isNotEmpty()) {
                TextAction("Clear", onClick = { confirmClear = true }, color = SakhiCrimson)
            }
        }

        if (state.history.isEmpty()) {
            SakhiCard {
                Text(
                    text = "No SOS events yet",
                    style = MaterialTheme.typography.titleMedium,
                    color = SakhiTextPrimary,
                )
                MutedNote(
                    "When your ring sends an SOS, it is saved here with the phone's arrival time, " +
                        "the ring uptime, the battery at that moment and the sequence number.",
                )
            }
        }

        state.history.forEach { record ->
            HistoryRow(record = record, onClick = { onOpen(record) })
        }

        if (state.history.isNotEmpty()) {
            MutedNote("History is stored on this phone only. SAKHI has no server in V1.")
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            containerColor = SakhiSurface,
            title = { Text("Clear SOS history?") },
            text = {
                Text(
                    "All saved SOS events, including prepared messages, will be deleted from this phone. " +
                        "This cannot be undone.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    onClear()
                }) {
                    Text("Clear history", color = SakhiCrimson)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun HistoryRow(record: SosRecord, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = SakhiSurface,
        border = BorderStroke(1.dp, SakhiOutline),
    ) {
        Column(
            modifier = Modifier
                .clickable(onClick = onClick)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = TimeFormat.dateTime(record.arrivalTime),
                    style = MaterialTheme.typography.titleMedium,
                    color = SakhiTextPrimary,
                    modifier = Modifier.weight(1f),
                )
                UserStatePill(record.userState)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(text = "#${record.sequence}", color = SakhiTeal)
                Pill(
                    text = record.batteryPercent?.let { "Battery $it%" } ?: "Battery --",
                    color = SakhiTextSecondary,
                )
                Pill(text = SosCodec.formatUptime(record.ringUptimeMs), color = SakhiTextSecondary)
                if (record.isSimulated) {
                    Pill(text = "SIMULATED", color = SakhiAmber)
                }
            }
            Text(
                text = "Tap for details" + if (record.preparedMessage != null) " · message prepared" else "",
                style = MaterialTheme.typography.bodySmall,
                color = SakhiTextSecondary,
            )
        }
    }
}

@Composable
internal fun UserStatePill(state: SosUserState) {
    val color = when (state) {
        SosUserState.NEW -> SakhiCrimson
        SosUserState.ACKNOWLEDGED -> SakhiTeal
        SosUserState.DISMISSED -> SakhiTextSecondary
    }
    Pill(text = state.label, color = color)
}

@Composable
fun HistoryDetailScreen(
    state: UiState,
    onAcknowledge: (Long) -> Unit,
    onDismiss: (Long) -> Unit,
    onSendLocation: (Long) -> Unit,
    onCallEmergency: () -> Unit,
) {
    val record = state.openHistory

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (record == null) {
            SakhiCard {
                Text(
                    text = "Event not available",
                    style = MaterialTheme.typography.titleMedium,
                    color = SakhiTextPrimary,
                )
                MutedNote("This SOS event is no longer in history.")
            }
            return@Column
        }

        SakhiCard {
            SectionLabel("SOS event")
            Text(
                text = TimeFormat.dateTime(record.arrivalTime),
                style = MaterialTheme.typography.headlineMedium,
                color = SakhiTextPrimary,
            )
            UserStatePill(record.userState)
            KeyValueRow("Received on phone", TimeFormat.dateTime(record.arrivalTime))
            KeyValueRow("Ring uptime", SosCodec.formatUptime(record.ringUptimeMs))
            KeyValueRow("Battery at event", record.batteryPercent?.let { "$it%" } ?: "--")
            KeyValueRow("Sequence number", record.sequence.toString(), monospace = true)
            KeyValueRow("Protocol version", "v${record.protocolVersion}")
            KeyValueRow(
                label = "Source",
                value = if (record.isSimulated) "Simulated (demo mode)" else "SAKHI ring",
                valueColor = if (record.isSimulated) SakhiAmber else SakhiTextPrimary,
            )
            KeyValueRow(
                label = "Ack to ring",
                value = if (record.ringAckSent) "Written" else "Not written",
            )
            KeyValueRow("Your status", record.userState.label)
        }

        MutedNote(
            "The ack is written without a response, so the ring cannot confirm that it was received. " +
                "It only tells the ring to stop resending that event.",
        )

        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (record.userState == SosUserState.NEW) {
                TextAction("Acknowledge", onClick = { onAcknowledge(record.id) })
            }
            if (record.userState != SosUserState.DISMISSED) {
                TextAction(
                    text = "Dismiss",
                    onClick = { onDismiss(record.id) },
                    color = SakhiTextSecondary,
                )
            }
        }

        PrimaryButton(
            text = "Send my location to contacts",
            onClick = { onSendLocation(record.id) },
            modifier = Modifier.fillMaxWidth(),
            enabled = !state.preparingLocation,
        )
        SecondaryButton(
            text = "Call ${state.settings.emergencyNumber}",
            onClick = onCallEmergency,
            modifier = Modifier.fillMaxWidth(),
        )

        SakhiCard {
            SectionLabel("Prepared message")
            val prepared = record.preparedMessage
            if (prepared == null) {
                MutedNote(
                    "No message was prepared for this event. SAKHI does not send messages by itself.",
                )
            } else {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = SakhiSurfaceHigh,
                    border = BorderStroke(1.dp, SakhiOutline),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = prepared.text,
                        style = MaterialTheme.typography.bodySmall,
                        color = SakhiTextPrimary,
                        modifier = Modifier.padding(12.dp),
                    )
                }
                KeyValueRow("Recipients", prepared.recipients.joinToString(", "))
                KeyValueRow("Prepared at", TimeFormat.dateTime(prepared.preparedAt))
                KeyValueRow(
                    label = "Location",
                    value = if (prepared.locationOlder) {
                        "Last known fix" + (prepared.fixTime?.let { " (${TimeFormat.dateTime(it)})" } ?: "")
                    } else {
                        "Fresh fix"
                    },
                )
                MutedNote(
                    "Prepared, not delivered. SAKHI handed this text to your messaging app. " +
                        "Only you can press Send there.",
                )
            }
        }

        if (state.preparingLocation) {
            MutedNote("Getting a location fix. This can take up to 15 seconds.")
        }
        state.locationNote?.let { MutedNote(it) }
        Text(
            text = "SAKHI cannot confirm that anyone received this alert.",
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.SansSerif,
            color = SakhiTextSecondary,
        )
    }
}
