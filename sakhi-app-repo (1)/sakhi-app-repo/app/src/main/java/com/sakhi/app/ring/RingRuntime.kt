package com.sakhi.app.ring

import android.content.Context
import com.sakhi.app.data.SakhiRepository
import com.sakhi.app.data.SosRecord
import com.sakhi.app.notifications.SakhiNotifications
import com.sakhi.app.permissions.SakhiPermissions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.CopyOnWriteArrayList

/** UI-facing outcome of an SOS packet. Delivered to whichever screen is listening. */
sealed interface SosUiEvent {
    data class Received(val record: SosRecord, val ackSent: Boolean) : SosUiEvent
    data class Duplicate(val record: SosRecord, val ackSent: Boolean) : SosUiEvent
}

/**
 * Process-wide owner of the ring connection.
 *
 * It exists because the connection must outlive the Activity: Android may destroy the
 * Activity (and the ViewModel with it) while the user is not looking, and an SOS that
 * arrives afterwards still has to be saved, notified and acknowledged.
 *
 * [RingConnectionService] keeps the process in the foreground while a real ring is in
 * use. The UI never touches the adapter directly; it talks to this object, which in
 * turn only talks to the [RingAdapter] interface.
 */
object RingRuntime {

    private lateinit var appContext: Context

    @Volatile
    private var initialized = false

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var holder: RingAdapterHolder? = null
    private var intake: SosIntake? = null

    lateinit var repository: SakhiRepository
        private set

    lateinit var notifications: SakhiNotifications
        private set

    val rejectedPackets = RejectedPacketLog()

    private val _status = MutableStateFlow(RingAdapterStatus())
    val status: StateFlow<RingAdapterStatus> = _status.asStateFlow()

    private val _scanResults = MutableStateFlow<List<ScanDevice>>(emptyList())
    val scanResults: StateFlow<List<ScanDevice>> = _scanResults.asStateFlow()

    private val _sosEvents = MutableSharedFlow<SosUiEvent>(extraBufferCapacity = 8)
    val sosEvents: SharedFlow<SosUiEvent> = _sosEvents.asSharedFlow()

    private val statusListeners = CopyOnWriteArrayList<(RingAdapterStatus) -> Unit>()

    /**
     * True after the user disconnected or forgot the ring, so a later resume or a
     * sticky service restart does not silently reconnect behind their back.
     */
    @Volatile
    private var userDisconnected = false

    @Volatile
    private var serviceWanted = false

    val isReady: Boolean get() = initialized

    val isDemoActive: Boolean get() = holder?.isDemoActive == true

    fun init(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            appContext = context.applicationContext
            repository = SakhiRepository(appContext)
            notifications = SakhiNotifications(appContext)
            val created = RingAdapterHolder(
                realFactory = { RealRingAdapter(appContext) },
                demoFactory = { startSequence -> DemoRingAdapter(initialSequence = startSequence) },
            )
            created.setStatusCallback(::onRingStatus)
            created.setScanCallback { devices -> _scanResults.value = devices }
            created.subscribeToSos(::onSosPayload)
            intake = SosIntake(
                store = repository,
                notifier = notifications,
                ackSender = { sequence ->
                    // Write-without-response: success means "handed to the GATT layer".
                    val connected = created.currentStatus().connection == ConnectionState.CONNECTED
                    created.sendAck(sequence)
                    connected
                },
                debugLog = rejectedPackets,
            )
            holder = created
            notifications.ensureChannels()
            _status.value = created.currentStatus()
            initialized = true
        }
    }

    private fun requireHolder(): RingAdapterHolder =
        holder ?: error("RingRuntime.init() must be called before using the ring")

    // ---------------------------------------------------------------- observers

    fun addStatusListener(listener: (RingAdapterStatus) -> Unit) {
        statusListeners.addIfAbsent(listener)
        listener(_status.value)
    }

    fun removeStatusListener(listener: (RingAdapterStatus) -> Unit) {
        statusListeners.remove(listener)
    }

    fun currentStatus(): RingAdapterStatus = requireHolder().currentStatus()

    // ------------------------------------------------------------------ actions

    fun connect(address: String) {
        val current = requireHolder().currentStatus()
        val alreadyActive = current.connection == ConnectionState.CONNECTED ||
            current.connection == ConnectionState.CONNECTING ||
            current.connection == ConnectionState.RECONNECTING
        if (alreadyActive && address.equals(current.deviceAddress, ignoreCase = true)) {
            serviceWanted = true
            ensureServiceRunning()
            return
        }
        userDisconnected = false
        serviceWanted = true
        requireHolder().connect(address)
        ensureServiceRunning()
    }

    fun connectDemoRing() {
        // Demo mode never holds a foreground service: there is no radio to keep alive.
        requireHolder().connect(DemoRingAdapter.DEMO_ADDRESS)
    }

    fun disconnect() {
        userDisconnected = true
        serviceWanted = false
        requireHolder().disconnect()
        stopService()
    }

    fun forgetDevice() {
        userDisconnected = true
        serviceWanted = false
        requireHolder().forgetDevice()
        stopService()
    }

    fun startScan() = requireHolder().startScan()

    fun stopScan() = requireHolder().stopScan()

    fun sendAck(sequence: Long) = requireHolder().sendAck(sequence)

    fun simulateSos(): Boolean = requireHolder().simulateSos()

    /**
     * Swaps between the real and demo adapters. Demo mode stops the service, so no
     * real BLE connection is ever kept alive behind simulated data.
     */
    fun setDemoMode(enabled: Boolean, startSequence: Long) {
        if (enabled) {
            serviceWanted = false
            stopService()
        }
        requireHolder().setDemoMode(enabled, startSequence)
        _scanResults.value = emptyList()
        if (!enabled) {
            userDisconnected = false
            repository.prefs.pairedAddress?.let { address ->
                serviceWanted = true
                requireHolder().connect(address)
                ensureServiceRunning()
            }
        }
    }

    /** Forget everything and stop the service: used by Settings → Delete all data. */
    fun reset() {
        userDisconnected = true
        serviceWanted = false
        stopService()
        requireHolder().forgetDevice()
        requireHolder().setDemoMode(false, 1L)
        _scanResults.value = emptyList()
        _status.value = requireHolder().currentStatus()
    }

    // ------------------------------------------------------------------ service

    /**
     * Called whenever the UI becomes visible, which is the only situation where Android
     * allows a foreground service to be started.
     */
    fun syncService() {
        if (!initialized) return
        if (isDemoActive) {
            stopService()
            return
        }
        val current = requireHolder().currentStatus()
        val active = current.connection == ConnectionState.CONNECTED ||
            current.connection == ConnectionState.CONNECTING ||
            current.connection == ConnectionState.RECONNECTING
        if (active) serviceWanted = true
        if (serviceWanted) ensureServiceRunning() else stopService()
    }

    /**
     * Called by the service on start and on a sticky restart: reconnects the saved ring so
     * the SOS path survives the process being recreated.
     */
    fun ensureConnected() {
        if (!initialized || isDemoActive || userDisconnected) return
        val address = repository.prefs.pairedAddress ?: return
        val current = requireHolder().currentStatus()
        if (current.connection == ConnectionState.NOT_PAIRED ||
            current.connection == ConnectionState.DISCONNECTED
        ) {
            serviceWanted = true
            requireHolder().connect(address)
        }
    }

    private fun ensureServiceRunning() {
        if (!initialized || isDemoActive) return
        // Holding a connectedDevice foreground service needs the Bluetooth runtime grant.
        if (!SakhiPermissions.hasBlePermissions(appContext)) return
        RingConnectionService.start(appContext)
    }

    private fun stopService() {
        if (initialized) RingConnectionService.stop(appContext)
    }

    // ---------------------------------------------------------------- internals

    private fun onRingStatus(status: RingAdapterStatus) {
        _status.value = status
        if (status.connection == ConnectionState.CONNECTED) {
            userDisconnected = false
            persistPairing(status)
        }
        for (listener in statusListeners) {
            try {
                listener(status)
            } catch (error: RuntimeException) {
                // One listener (for example a destroyed screen) must not break the others.
            }
        }
    }

    private fun persistPairing(status: RingAdapterStatus) {
        if (isDemoActive) return
        val address = status.deviceAddress ?: return
        if (address.equals(repository.prefs.pairedAddress, ignoreCase = true)) return
        scope.launch(Dispatchers.IO) {
            repository.savePairing(address, status.deviceName)
        }
    }

    private fun onSosPayload(payload: SosPayload) {
        val pipeline = intake ?: return
        scope.launch {
            // Saving, notifying and acking happen whether or not a screen exists.
            val result = withContext(Dispatchers.IO) { pipeline.handle(payload) }
            when (result) {
                is SosIntakeResult.Accepted ->
                    _sosEvents.tryEmit(SosUiEvent.Received(result.record, result.record.ringAckSent))
                is SosIntakeResult.Duplicate ->
                    _sosEvents.tryEmit(SosUiEvent.Duplicate(result.record, result.ackSent))
                is SosIntakeResult.Rejected -> Unit
            }
        }
    }
}
