package com.sakhi.app.ui

import android.content.Intent
import com.sakhi.app.data.Contact
import com.sakhi.app.data.SakhiDefaults
import com.sakhi.app.data.SakhiSettings
import com.sakhi.app.data.SosRecord
import com.sakhi.app.ring.ConnectionState
import com.sakhi.app.ring.RejectedPacket
import com.sakhi.app.ring.RingAdapterStatus
import com.sakhi.app.ring.ScanDevice
import com.sakhi.app.ring.SosCodec

enum class Screen { Dashboard, Pairing, Contacts, History, Settings, HistoryDetail }

/** A message that was prepared and handed to the SMS composer. Never "sent". */
data class PendingSms(
    val message: String,
    val recipients: List<String>,
    val intent: Intent,
)

data class UiState(
    val screen: Screen = Screen.Dashboard,
    val canGoBack: Boolean = false,
    val ringStatus: RingAdapterStatus = RingAdapterStatus(),
    val scanResults: List<ScanDevice> = emptyList(),
    val scanning: Boolean = false,
    val contacts: List<Contact> = emptyList(),
    val history: List<SosRecord> = emptyList(),
    val settings: SakhiSettings = SakhiSettings(),
    val rejectedPackets: List<RejectedPacket> = emptyList(),
    val activeSos: SosRecord? = null,
    val acknowledgedSos: SosRecord? = null,
    val openHistoryId: Long? = null,
    val pendingSms: PendingSms? = null,
    val snackbar: String? = null,
    val preparingLocation: Boolean = false,
    val locationNote: String? = null,
    val onboardingVisible: Boolean = false,
    val blePermissionsGranted: Boolean = true,
    val locationPermissionGranted: Boolean = false,
    val notificationsAvailable: Boolean = true,
    val demoMode: Boolean = false,
    val contactLimit: Int = SakhiDefaults.MAX_CONTACTS,
) {
    val isConnected: Boolean get() = ringStatus.connection == ConnectionState.CONNECTED

    val pairedRingName: String? get() = settings.pairedName ?: settings.pairedAddress

    val openHistory: SosRecord? get() = history.firstOrNull { it.id == openHistoryId }

    val batteryLabel: String
        get() = ringStatus.batteryPercent?.let { "$it%" } ?: "--"

    val contactCount: Int get() = contacts.size

    val sosContacts: List<Contact> get() = contacts.filter { it.receivesSos }

    val sosBatteryLabel: String
        get() = activeSos?.batteryPercent?.let { "$it%" } ?: "--"

    val activeSosUptime: String
        get() = activeSos?.let { SosCodec.formatUptime(it.ringUptimeMs) } ?: "--"
}
