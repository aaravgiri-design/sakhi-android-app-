package com.sakhi.app.ring

/**
 * The single interface the UI layer is allowed to talk to.
 *
 * The screens never touch android.bluetooth directly: they go through
 * [RingAdapterHolder] which is itself a [RingAdapter] and forwards to either
 * [RealRingAdapter] (default) or [DemoRingAdapter] (only while the user has
 * demo mode switched on).
 */
enum class ConnectionState {
    NOT_PAIRED,
    SCANNING,
    CONNECTING,
    CONNECTED,
    DISCONNECTED,
    RECONNECTING,
}

data class RingStatusFlags(
    val sosActive: Boolean = false,
    val charging: Boolean = false,
    val lowBattery: Boolean = false,
)

enum class BatterySource {
    /** Received as a notification from characteristic 0x2A19. */
    NOTIFICATION,

    /** Obtained by the 60 s periodic read used when notifications are unsupported. */
    PERIODIC_READ,

    /** One-off read performed right after the GATT connection was set up. */
    INITIAL_READ,
}

/** One advertisement result, already filtered to SAKHI rings. */
data class ScanDevice(
    val address: String,
    val name: String?,
    val rssi: Int,
    val serviceAdvertised: Boolean,
) {
    val displayName: String
        get() = name?.trim()?.takeIf { it.isNotEmpty() } ?: "Unnamed SAKHI ring"

    /** 1-4 bars for a compact, non-numeric signal indicator. */
    val signalBars: Int
        get() = when {
            rssi >= -55 -> 4
            rssi >= -67 -> 3
            rssi >= -78 -> 2
            else -> 1
        }
}

/** Raw SOS notification bytes, timestamped with the phone's arrival time. */
class SosPayload(
    val bytes: ByteArray,
    val receivedAt: Long,
    /** True only when the packet came from DemoRingAdapter's simulated press. */
    val simulated: Boolean = false,
)

/**
 * Everything the UI needs to know about the ring connection.
 * Values stay null until the ring actually reports them.
 */
data class RingAdapterStatus(
    val connection: ConnectionState = ConnectionState.NOT_PAIRED,
    val deviceName: String? = null,
    val deviceAddress: String? = null,
    val batteryPercent: Int? = null,
    val batteryUpdatedAt: Long? = null,
    val batterySource: BatterySource? = null,
    val protocolVersion: Int? = null,
    val flags: RingStatusFlags? = null,
    val reconnectAttempt: Int = 0,
    val reconnectAttemptDelayMs: Long? = null,
    val bluetoothEnabled: Boolean = true,
    val message: String? = null,
    val lastError: String? = null,
    val lastAckSequence: Long? = null,
    val gattServiceMissing: Boolean = false,
)

interface RingAdapter {

    /** Starts a filtered BLE scan. Results arrive through [setScanCallback]. */
    fun startScan()

    fun stopScan()

    /** Connects to a device address. Handles discover-services + subscribe internally. */
    fun connect(address: String)

    /** User-initiated disconnect. Stops any reconnect loop. */
    fun disconnect()

    /** Drops the saved ring; adapters stop any pending reconnect. */
    fun forgetDevice()

    /** Last battery percentage reported by the ring, or null when none was received. */
    fun getBatteryLevel(): Int?

    fun currentStatus(): RingAdapterStatus

    fun subscribeToSos(listener: (SosPayload) -> Unit)

    fun unsubscribeFromSos(listener: (SosPayload) -> Unit)

    /** Writes the 4-byte little-endian sequence number to the Ack characteristic. */
    fun sendAck(sequence: Long)

    fun setStatusCallback(callback: ((RingAdapterStatus) -> Unit)?)

    fun setScanCallback(callback: ((List<ScanDevice>) -> Unit)?)

    /** Releases system resources, receivers and coroutines. */
    fun release()
}
