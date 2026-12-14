package com.sakhi.app.ring

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Purely simulated ring, used only while the user has demo mode switched on.
 *
 * It reports a simulated battery that slowly drops, and it emits an SOS *only*
 * when the Settings screen's "Simulate SOS" button calls [simulateSos]. It never
 * generates events on its own, and it is torn down as soon as demo mode is
 * switched off.
 *
 * The simulated SOS is encoded with the real [SosCodec] and pushed through the
 * same validation, dedup, persistence and notification pipeline as real packets.
 */
class DemoRingAdapter(
    initialSequence: Long = 1L,
) : RingAdapter {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var status = RingAdapterStatus(
        connection = ConnectionState.DISCONNECTED,
        deviceName = DEMO_NAME,
        deviceAddress = DEMO_ADDRESS,
        bluetoothEnabled = true,
        message = "Demo mode: simulated data only.",
    )

    private var statusCallback: ((RingAdapterStatus) -> Unit)? = null
    private var scanCallback: ((List<ScanDevice>) -> Unit)? = null
    private val sosListeners = CopyOnWriteArrayList<(SosPayload) -> Unit>()

    private var nextSequence: Long = initialSequence.coerceAtLeast(1L)
    private var battery = INITIAL_BATTERY
    private var connectedAt = 0L
    private var connectJob: Job? = null
    private var batteryJob: Job? = null
    private var released = false

    override fun setStatusCallback(callback: ((RingAdapterStatus) -> Unit)?) {
        statusCallback = callback
        callback?.invoke(status)
    }

    override fun setScanCallback(callback: ((List<ScanDevice>) -> Unit)?) {
        scanCallback = callback
        callback?.invoke(emptyList())
    }

    override fun currentStatus(): RingAdapterStatus = status

    override fun getBatteryLevel(): Int? = status.batteryPercent

    override fun subscribeToSos(listener: (SosPayload) -> Unit) {
        sosListeners.addIfAbsent(listener)
    }

    override fun unsubscribeFromSos(listener: (SosPayload) -> Unit) {
        sosListeners.remove(listener)
    }

    override fun startScan() {
        publish {
            it.copy(
                message = "Demo mode is on. Turn it off to scan for a real SAKHI ring.",
            )
        }
        scanCallback?.invoke(emptyList())
    }

    override fun stopScan() = Unit

    override fun connect(address: String) {
        if (released) return
        connectJob?.cancel()
        publish {
            it.copy(
                connection = ConnectionState.CONNECTING,
                deviceAddress = DEMO_ADDRESS,
                deviceName = DEMO_NAME,
                message = "Demo mode: connecting to the simulated ring.",
            )
        }
        connectJob = scope.launch {
            delay(CONNECT_DELAY_MS)
            if (released) return@launch
            battery = INITIAL_BATTERY
            connectedAt = System.currentTimeMillis()
            publish {
                it.copy(
                    connection = ConnectionState.CONNECTED,
                    batteryPercent = battery,
                    batteryUpdatedAt = System.currentTimeMillis(),
                    batterySource = BatterySource.NOTIFICATION,
                    protocolVersion = RingProtocol.PROTOCOL_VERSION,
                    flags = RingStatusFlags(
                        sosActive = false,
                        charging = false,
                        lowBattery = battery <= RingProtocol.LOW_BATTERY_WARN_PERCENT,
                    ),
                    reconnectAttempt = 0,
                    message = "Demo mode: simulated connection to $DEMO_NAME.",
                )
            }
            startBatteryTicker()
        }
    }

    override fun disconnect() {
        connectJob?.cancel()
        connectJob = null
        batteryJob?.cancel()
        batteryJob = null
        connectedAt = 0L
        publish {
            it.copy(
                connection = ConnectionState.DISCONNECTED,
                batteryPercent = null,
                batteryUpdatedAt = null,
                batterySource = null,
                protocolVersion = null,
                flags = null,
                message = "Demo mode: simulated ring disconnected.",
            )
        }
    }

    override fun forgetDevice() {
        disconnect()
        publish {
            it.copy(
                connection = ConnectionState.NOT_PAIRED,
                message = "Demo mode: nothing to forget. Turn demo mode off to manage your real ring.",
            )
        }
    }

    override fun sendAck(sequence: Long) {
        // No radio involved: remember it so the demo diagnostics can show it.
        publish { it.copy(lastAckSequence = sequence) }
    }

    /**
     * Called only by the Settings "Simulate SOS" button. Returns false when the
     * simulated ring is not connected, so nothing is invented silently.
     */
    fun simulateSos(): Boolean {
        if (released || status.connection != ConnectionState.CONNECTED) return false
        val uptime = (System.currentTimeMillis() - connectedAt).coerceAtLeast(0L)
        val packet = SosCodec.encode(
            sequence = nextSequence,
            ringUptimeMs = uptime,
            batteryPercent = status.batteryPercent ?: battery,
        )
        nextSequence += 1
        val payload = SosPayload(bytes = packet, receivedAt = System.currentTimeMillis(), simulated = true)
        for (listener in sosListeners) {
            try {
                listener(payload)
            } catch (error: RuntimeException) {
                // Keep notifying the remaining listeners.
            }
        }
        publish { it.copy(lastAckSequence = null) }
        return true
    }

    override fun release() {
        released = true
        connectJob?.cancel()
        batteryJob?.cancel()
        scope.cancel()
        statusCallback = null
        scanCallback = null
        sosListeners.clear()
    }

    private fun startBatteryTicker() {
        batteryJob?.cancel()
        batteryJob = scope.launch {
            while (isActive) {
                delay(BATTERY_TICK_MS)
                if (status.connection != ConnectionState.CONNECTED) continue
                battery = (battery - 1).coerceAtLeast(MIN_BATTERY)
                publish {
                    it.copy(
                        batteryPercent = battery,
                        batteryUpdatedAt = System.currentTimeMillis(),
                        batterySource = BatterySource.PERIODIC_READ,
                        flags = it.flags?.copy(
                            lowBattery = battery <= RingProtocol.LOW_BATTERY_WARN_PERCENT,
                        ),
                    )
                }
            }
        }
    }

    private fun publish(transform: (RingAdapterStatus) -> RingAdapterStatus) {
        status = transform(status)
        statusCallback?.invoke(status)
    }

    companion object {
        const val DEMO_ADDRESS = "DEMO-00:00:00:00:00:01"
        const val DEMO_NAME = "SAKHI-RING-DEMO"
        const val INITIAL_BATTERY = 78
        const val MIN_BATTERY = 3
        const val CONNECT_DELAY_MS = 700L
        const val BATTERY_TICK_MS = 120_000L
    }
}
