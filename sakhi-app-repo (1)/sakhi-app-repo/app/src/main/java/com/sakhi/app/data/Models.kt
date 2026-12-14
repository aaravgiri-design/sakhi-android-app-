package com.sakhi.app.data

/** An emergency contact. Maximum 5 in V1. */
data class Contact(
    val id: Long = 0L,
    val name: String,
    val phone: String,
    val relationship: String? = null,
    /** Whether this contact is included when the user prepares an SOS location message. */
    val receivesSos: Boolean = false,
)

enum class SosUserState {
    /** Received and not yet handled by the user. */
    NEW,
    ACKNOWLEDGED,
    DISMISSED;

    val label: String
        get() = when (this) {
            NEW -> "Not acknowledged"
            ACKNOWLEDGED -> "Acknowledged"
            DISMISSED -> "Dismissed"
        }

    companion object {
        fun fromRaw(raw: String?): SosUserState =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: NEW
    }
}

/**
 * Records that a message was *prepared* and handed to the SMS composer.
 * It never records or implies delivery.
 */
data class PreparedMessage(
    val text: String,
    val recipients: List<String>,
    val preparedAt: Long,
    val locationOlder: Boolean,
    val fixTime: Long?,
)

/** One received SOS event, stored on this device. */
data class SosRecord(
    val id: Long = 0L,
    val sequence: Long,
    val arrivalTime: Long,
    val ringUptimeMs: Long,
    /** Null when the ring reported a value outside 0-100 or none at all. */
    val batteryPercent: Int?,
    val protocolVersion: Int,
    val userState: SosUserState = SosUserState.NEW,
    /** True when the ack write was handed to the BLE layer (no delivery confirmation exists). */
    val ringAckSent: Boolean = false,
    /** True only for events produced by demo mode. Hidden whenever demo mode is off. */
    val isSimulated: Boolean = false,
    val preparedMessage: PreparedMessage? = null,
)

data class InsertOutcome(
    val record: SosRecord,
    val inserted: Boolean,
)

data class SakhiSettings(
    val demoMode: Boolean = false,
    val emergencyNumber: String = SakhiDefaults.EMERGENCY_NUMBER,
    val userName: String? = null,
    val onboardingSeen: Boolean = false,
    val pairedAddress: String? = null,
    val pairedName: String? = null,
    val notificationsExplained: Boolean = false,
)

object SakhiDefaults {
    const val EMERGENCY_NUMBER = "112"
    const val MAX_CONTACTS = 5
}

sealed interface ContactWriteResult {
    data class Success(val contact: Contact) : ContactWriteResult
    data class Invalid(val message: String) : ContactWriteResult
    data object LimitReached : ContactWriteResult
    data object NotFound : ContactWriteResult
}
