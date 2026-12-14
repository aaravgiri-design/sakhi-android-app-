package com.sakhi.app.ring

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.sakhi.app.permissions.SakhiPermissions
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
 * Real BLE implementation of the SAKHI ring contract.
 *
 * Rules honoured here:
 *  - battery values are only ever the ones the ring reported (otherwise null)
 *  - an SOS is only emitted from the SOS Event characteristic's notification
 *  - reconnect backoff is 2 s, 5 s, 10 s, 30 s, then every 60 s, and stops after
 *    the user disconnects manually
 *  - nothing is simulated, ever
 */
@SuppressLint("MissingPermission")
class RealRingAdapter(context: Context) : RingAdapter {

    private val appContext = context.applicationContext
    private val bluetoothManager =
        appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter? = bluetoothManager?.adapter

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())

    private var statusCallback: ((RingAdapterStatus) -> Unit)? = null
    private var scanCallback: ((List<ScanDevice>) -> Unit)? = null
    private val sosListeners = CopyOnWriteArrayList<(SosPayload) -> Unit>()

    private var status = RingAdapterStatus(
        connection = ConnectionState.NOT_PAIRED,
        // Reading isEnabled needs BLUETOOTH_CONNECT on Android 12+, which may not be granted yet.
        bluetoothEnabled = isBluetoothEnabledSafely(),
    )

    private var gatt: BluetoothGatt? = null
    private var statusCharacteristic: BluetoothGattCharacteristic? = null
    private var sosCharacteristic: BluetoothGattCharacteristic? = null
    private var ackCharacteristic: BluetoothGattCharacteristic? = null
    private var batteryCharacteristic: BluetoothGattCharacteristic? = null
    private var batteryNotifyEnabled = false
    private var batteryPollJob: Job? = null

    private var requestedAddress: String? = null
    private var reconnectJob: Job? = null
    private var reconnectAttempt = 0
    private var autoReconnect = false
    private var manualDisconnect = false
    private var released = false

    private var scanning = false
    private val scanResults = LinkedHashMap<String, ScanDevice>()

    private val opQueue = ArrayDeque<GattOp>()
    private var currentOp: GattOp? = null
    private val opTimeout = Runnable { finishCurrentOp(timedOut = true) }

    private val connectGuard = Runnable {
        if (status.connection != ConnectionState.CONNECTED && !released) {
            publish {
                it.copy(
                    lastError = "Connection attempt timed out",
                    message = "The ring did not respond.",
                )
            }
            handleUnexpectedDrop()
        }
    }

    private val bluetoothStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != BluetoothAdapter.ACTION_STATE_CHANGED) return
            when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                BluetoothAdapter.STATE_OFF -> onBluetoothTurnedOff()
                BluetoothAdapter.STATE_ON -> onBluetoothTurnedOn()
            }
        }
    }

    init {
        if (bluetoothAdapter == null) {
            status = status.copy(
                connection = ConnectionState.NOT_PAIRED,
                bluetoothEnabled = false,
                message = "This phone does not support Bluetooth Low Energy, so it cannot talk to the ring.",
            )
        }
        try {
            ContextCompat.registerReceiver(
                appContext,
                bluetoothStateReceiver,
                IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
                ContextCompat.RECEIVER_EXPORTED,
            )
        } catch (security: SecurityException) {
            // Losing the receiver only means the Bluetooth state is refreshed on the
            // next app resume; scanning and connecting still guard themselves.
        }
    }

    // ------------------------------------------------------------------ contract

    override fun setStatusCallback(callback: ((RingAdapterStatus) -> Unit)?) {
        statusCallback = callback
        callback?.invoke(status)
    }

    override fun setScanCallback(callback: ((List<ScanDevice>) -> Unit)?) {
        scanCallback = callback
        callback?.invoke(sortedScanResults())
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
        if (released) return
        val adapter = bluetoothAdapter
        if (adapter == null) {
            publish { it.copy(message = "Bluetooth Low Energy is not available on this phone.") }
            return
        }
        if (!hasBlePermissions()) {
            publish {
                it.copy(
                    message = "Bluetooth permissions are needed to scan for your ring.",
                    lastError = "Missing BLE permissions",
                )
            }
            return
        }
        if (!adapter.isEnabled) {
            publish {
                it.copy(
                    bluetoothEnabled = false,
                    message = "Bluetooth is off. Turn it on to scan for your ring.",
                )
            }
            return
        }
        if (scanning) return

        val scanner = adapter.bluetoothLeScanner
        if (scanner == null) {
            publish { it.copy(message = "Bluetooth scanner unavailable. Try turning Bluetooth off and on.") }
            return
        }
        scanResults.clear()
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        try {
            // No ScanFilter on purpose: a ring that advertises only its name must still
            // be listed, so both match rules are applied in handleScanResult.
            scanner.startScan(null, settings, scanCallbackImpl)
            scanning = true
            publish {
                it.copy(
                    connection = ConnectionState.SCANNING,
                    message = null,
                    lastError = null,
                )
            }
            scanCallback?.invoke(emptyList())
        } catch (security: SecurityException) {
            publish { it.copy(message = "Bluetooth permission was denied, so scanning cannot start.") }
        }
    }

    override fun stopScan() {
        if (!scanning) return
        scanning = false
        try {
            bluetoothAdapter?.bluetoothLeScanner?.stopScan(scanCallbackImpl)
        } catch (security: SecurityException) {
            // Nothing to stop if permission was revoked.
        }
        publish {
            if (it.connection == ConnectionState.SCANNING) {
                it.copy(connection = if (requestedAddress == null) ConnectionState.NOT_PAIRED else ConnectionState.DISCONNECTED)
            } else {
                it
            }
        }
    }

    override fun connect(address: String) {
        if (released) return
        if (bluetoothAdapter == null) {
            publish { it.copy(message = "This phone cannot use Bluetooth Low Energy.") }
            return
        }
        if (!hasBlePermissions()) {
            publish {
                it.copy(
                    connection = ConnectionState.DISCONNECTED,
                    message = "Bluetooth permission is needed to connect to the ring.",
                )
            }
            return
        }
        if (bluetoothAdapter.isEnabled.not()) {
            publish {
                it.copy(
                    bluetoothEnabled = false,
                    connection = ConnectionState.DISCONNECTED,
                    message = "Bluetooth is off. Turn it on to connect to the ring.",
                )
            }
            return
        }
        requestedAddress = address
        manualDisconnect = false
        autoReconnect = true
        reconnectAttempt = 0
        reconnectJob?.cancel()
        reconnectJob = null
        stopScan()
        connectInternal(address)
    }

    override fun disconnect() {
        manualDisconnect = true
        autoReconnect = false
        reconnectAttempt = 0
        reconnectJob?.cancel()
        reconnectJob = null
        handler.removeCallbacks(connectGuard)
        stopBatteryPoll()
        opQueue.clear()
        currentOp = null
        handler.removeCallbacks(opTimeout)
        stopScan()
        closeGatt()
        clearCharacteristics()
        publish {
            it.copy(
                connection = ConnectionState.DISCONNECTED,
                reconnectAttempt = 0,
                message = "Disconnected. The app will not try to reconnect until you tap Connect.",
                batteryPercent = null,
                batteryUpdatedAt = null,
                batterySource = null,
                protocolVersion = null,
                flags = null,
            )
        }
    }

    override fun forgetDevice() {
        disconnect()
        requestedAddress = null
        publish {
            it.copy(
                connection = ConnectionState.NOT_PAIRED,
                deviceAddress = null,
                deviceName = null,
                message = "Ring forgotten. Pair again to receive SOS alerts.",
            )
        }
    }

    override fun sendAck(sequence: Long) {
        val characteristic = ackCharacteristic
        if (characteristic == null || gatt == null || status.connection != ConnectionState.CONNECTED) {
            publish { it.copy(lastError = "Ack not sent: the ring is not connected") }
            return
        }
        if (!hasBlePermissions()) {
            publish { it.copy(lastError = "Ack not sent: Bluetooth permission is missing") }
            return
        }
        publish { it.copy(lastAckSequence = sequence) }
        enqueue(GattOp.WriteAck(characteristic, SosCodec.ackPayload(sequence)))
    }

    override fun release() {
        released = true
        manualDisconnect = true
        autoReconnect = false
        reconnectJob?.cancel()
        reconnectJob = null
        scope.cancel()
        handler.removeCallbacks(connectGuard)
        stopBatteryPoll()
        stopScan()
        closeGatt()
        clearCharacteristics()
        opQueue.clear()
        currentOp = null
        handler.removeCallbacksAndMessages(null)
        try {
            appContext.unregisterReceiver(bluetoothStateReceiver)
        } catch (invalid: IllegalArgumentException) {
            // Was never registered.
        }
        statusCallback = null
        scanCallback = null
        sosListeners.clear()
    }

    // -------------------------------------------------------------- connection

    private fun connectInternal(address: String) {
        if (released) return
        closeGatt()
        clearCharacteristics()
        val adapter = bluetoothAdapter ?: return
        val device: BluetoothDevice? = try {
            adapter.getRemoteDevice(address)
        } catch (invalid: IllegalArgumentException) {
            null
        } catch (security: SecurityException) {
            null
        }
        if (device == null) {
            publish {
                it.copy(
                    connection = ConnectionState.DISCONNECTED,
                    message = "The saved ring address is not valid. Pair your ring again.",
                )
            }
            return
        }

        publish {
            it.copy(
                connection = if (it.connection == ConnectionState.RECONNECTING) {
                    ConnectionState.RECONNECTING
                } else {
                    ConnectionState.CONNECTING
                },
                deviceAddress = address,
                deviceName = device.safeName() ?: it.deviceName,
                message = null,
                lastError = null,
                gattServiceMissing = false,
                batteryPercent = null,
                batteryUpdatedAt = null,
                batterySource = null,
                protocolVersion = null,
                flags = null,
            )
        }

        val newGatt = try {
            device.connectGatt(appContext, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        } catch (security: SecurityException) {
            null
        }
        if (newGatt == null) {
            publish {
                it.copy(
                    connection = ConnectionState.DISCONNECTED,
                    message = "Could not start a BLE connection. Check Bluetooth and permissions.",
                )
            }
            return
        }
        gatt = newGatt
        handler.removeCallbacks(connectGuard)
        handler.postDelayed(connectGuard, CONNECT_TIMEOUT_MS)
    }

    private fun handleUnexpectedDrop() {
        handler.removeCallbacks(connectGuard)
        stopBatteryPoll()
        closeGatt()
        clearCharacteristics()
        val address = requestedAddress
        if (released || manualDisconnect) {
            publish { it.copy(connection = ConnectionState.DISCONNECTED, reconnectAttempt = 0) }
            return
        }
        val bluetoothOn = try {
            bluetoothAdapter?.isEnabled == true
        } catch (security: SecurityException) {
            false
        }
        if (!autoReconnect || address == null || !bluetoothOn) {
            publish {
                it.copy(
                    connection = ConnectionState.DISCONNECTED,
                    reconnectAttempt = 0,
                    message = when {
                        !bluetoothOn -> "Bluetooth is off. Turn it on to reconnect."
                        else -> "Ring disconnected."
                    },
                )
            }
            return
        }
        scheduleReconnect()
    }

    private fun scheduleReconnect() {
        val address = requestedAddress ?: return
        reconnectAttempt += 1
        val attempt = reconnectAttempt
        val delayMs = ReconnectPolicy.delayForAttempt(attempt)
        publish {
            it.copy(
                connection = ConnectionState.RECONNECTING,
                reconnectAttempt = attempt,
                reconnectAttemptDelayMs = delayMs,
                message = "Ring disconnected. Reconnecting (${ReconnectPolicy.describeNextDelay(attempt)}).",
            )
        }
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(delayMs)
            if (released || manualDisconnect) return@launch
            val bluetoothOn = try {
                bluetoothAdapter?.isEnabled == true
            } catch (security: SecurityException) {
                false
            }
            if (!bluetoothOn) {
                publish {
                    it.copy(
                        connection = ConnectionState.RECONNECTING,
                        message = "Waiting for Bluetooth to be turned on.",
                    )
                }
                return@launch
            }
            connectInternal(address)
        }
    }

    private fun onBluetoothTurnedOff() {
        handler.removeCallbacks(connectGuard)
        reconnectJob?.cancel()
        reconnectJob = null
        stopBatteryPoll()
        stopScan()
        closeGatt()
        clearCharacteristics()
        publish {
            it.copy(
                bluetoothEnabled = false,
                connection = ConnectionState.DISCONNECTED,
                batteryPercent = null,
                batteryUpdatedAt = null,
                batterySource = null,
                protocolVersion = null,
                flags = null,
                reconnectAttempt = 0,
                message = "Bluetooth is off, so the ring cannot send SOS alerts. Turn Bluetooth on and reconnect.",
            )
        }
    }

    private fun onBluetoothTurnedOn() {
        publish { it.copy(bluetoothEnabled = true, message = null) }
        val address = requestedAddress
        if (address != null && !manualDisconnect && autoReconnect && !released) {
            reconnectAttempt = 0
            connectInternal(address)
        }
    }

    private fun closeGatt() {
        val current = gatt ?: return
        gatt = null
        try {
            current.disconnect()
        } catch (security: SecurityException) {
            // Ignore: closing below is what matters.
        }
        try {
            current.close()
        } catch (security: SecurityException) {
            // Ignore.
        }
    }

    private fun clearCharacteristics() {
        statusCharacteristic = null
        sosCharacteristic = null
        ackCharacteristic = null
        batteryCharacteristic = null
        batteryNotifyEnabled = false
    }

    // ------------------------------------------------------------ GATT callback

    private val gattCallback = object : BluetoothGattCallback() {

        override fun onConnectionStateChange(gatt: BluetoothGatt, gattStatus: Int, newState: Int) {
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    handler.removeCallbacks(connectGuard)
                    if (gattStatus != BluetoothGatt.GATT_SUCCESS) {
                        publish { it.copy(lastError = "Connection failed (status $gattStatus)") }
                        handleUnexpectedDrop()
                        return
                    }
                    this@RealRingAdapter.gatt = gatt
                    reconnectAttempt = 0
                    publish {
                        it.copy(
                            connection = ConnectionState.CONNECTED,
                            reconnectAttempt = 0,
                            reconnectAttemptDelayMs = null,
                            lastError = null,
                            message = null,
                        )
                    }
                    try {
                        gatt.discoverServices()
                    } catch (security: SecurityException) {
                        publish { it.copy(lastError = "Bluetooth permission was revoked") }
                    }
                }

                BluetoothProfile.STATE_DISCONNECTED -> {
                    handler.removeCallbacks(connectGuard)
                    if (gattStatus != BluetoothGatt.GATT_SUCCESS) {
                        publish { it.copy(lastError = "Disconnected with GATT status $gattStatus") }
                    }
                    if (manualDisconnect) {
                        closeGatt()
                        clearCharacteristics()
                        publish {
                            it.copy(
                                connection = ConnectionState.DISCONNECTED,
                                reconnectAttempt = 0,
                                message = "Disconnected. The app will not try to reconnect until you tap Connect.",
                            )
                        }
                    } else {
                        handleUnexpectedDrop()
                    }
                }
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, gattStatus: Int) {
            if (gattStatus != BluetoothGatt.GATT_SUCCESS) {
                publish {
                    it.copy(
                        lastError = "Service discovery failed (status $gattStatus)",
                        message = "Could not read the ring's services.",
                    )
                }
                handleUnexpectedDrop()
                return
            }
            val sakhiService = gatt.getService(RingProtocol.SAKHI_SERVICE)
            if (sakhiService == null) {
                publish {
                    it.copy(
                        gattServiceMissing = true,
                        message = "This device does not expose the SAKHI ring service. " +
                            "Make sure you selected your own ring.",
                    )
                }
                autoReconnect = false
                manualDisconnect = true
                closeGatt()
                clearCharacteristics()
                publish { it.copy(connection = ConnectionState.DISCONNECTED, reconnectAttempt = 0) }
                return
            }

            sosCharacteristic = sakhiService.getCharacteristic(RingProtocol.SOS_EVENT)
            statusCharacteristic = sakhiService.getCharacteristic(RingProtocol.RING_STATUS)
            ackCharacteristic = sakhiService.getCharacteristic(RingProtocol.SOS_ACK)
            val batteryService = gatt.getService(RingProtocol.BATTERY_SERVICE)
            batteryCharacteristic = batteryService?.getCharacteristic(RingProtocol.BATTERY_LEVEL)

            val sos = sosCharacteristic
            if (sos == null) {
                publish {
                    it.copy(
                        gattServiceMissing = true,
                        message = "The ring does not expose the SOS characteristic. Firmware may be older than protocol 1.",
                    )
                }
                autoReconnect = false
                manualDisconnect = true
                closeGatt()
                clearCharacteristics()
                publish { it.copy(connection = ConnectionState.DISCONNECTED, reconnectAttempt = 0) }
                return
            }

            reconnectAttempt = 0
            publish {
                it.copy(
                    connection = ConnectionState.CONNECTED,
                    reconnectAttempt = 0,
                    reconnectAttemptDelayMs = null,
                    message = null,
                )
            }

            // Re-subscribe first, then read the current Ring Status.
            if (sos.supportsNotification()) enqueue(GattOp.EnableNotify(sos))
            statusCharacteristic?.takeIf { it.supportsNotification() }?.let {
                enqueue(GattOp.EnableNotify(it))
            }
            batteryCharacteristic?.let { battery ->
                if (battery.supportsNotification()) enqueue(GattOp.EnableNotify(battery))
                enqueue(GattOp.ReadBattery(battery))
            }
            statusCharacteristic?.let { enqueue(GattOp.ReadStatus(it)) }
            startBatteryPollIfNeeded()
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            handleNotification(characteristic, value)
        }

        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
        ) {
            @Suppress("DEPRECATION")
            handleNotification(characteristic, characteristic.value ?: ByteArray(0))
        }

        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int,
        ) {
            handleRead(characteristic, value, status)
        }

        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            @Suppress("DEPRECATION")
            handleRead(characteristic, characteristic.value ?: ByteArray(0), status)
        }

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                publish { it.copy(lastError = "Ack write failed (status $status)") }
            }
            handler.post { finishCurrentOp(timedOut = false) }
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int,
        ) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                publish { it.copy(lastError = "Could not enable notifications (status $status)") }
            } else if (descriptor.characteristic?.uuid == RingProtocol.BATTERY_LEVEL) {
                batteryNotifyEnabled = true
            }
            handler.post { finishCurrentOp(timedOut = false) }
        }
    }

    // ----------------------------------------------------------- characteristics

    private fun handleNotification(characteristic: BluetoothGattCharacteristic, value: ByteArray) {
        when (characteristic.uuid) {
            RingProtocol.SOS_EVENT -> dispatchSos(value)
            RingProtocol.RING_STATUS -> applyRingStatus(value)
            RingProtocol.BATTERY_LEVEL -> {
                batteryNotifyEnabled = true
                applyBattery(value, BatterySource.NOTIFICATION)
            }
        }
    }

    private fun handleRead(characteristic: BluetoothGattCharacteristic, value: ByteArray, gattStatus: Int) {
        if (gattStatus == BluetoothGatt.GATT_SUCCESS) {
            when (characteristic.uuid) {
                RingProtocol.RING_STATUS -> applyRingStatus(value)
                RingProtocol.BATTERY_LEVEL -> {
                    val source = if (status.batteryPercent == null) {
                        BatterySource.INITIAL_READ
                    } else {
                        BatterySource.PERIODIC_READ
                    }
                    applyBattery(value, source)
                }
            }
        } else {
            publish { it.copy(lastError = "Read failed (status $gattStatus)") }
        }
        handler.post { finishCurrentOp(timedOut = false) }
    }

    private fun applyRingStatus(value: ByteArray) {
        val snapshot = RingStatusParser.parse(value) ?: return
        if (!snapshot.isProtocolSupported) {
            publish {
                it.copy(
                    protocolVersion = snapshot.protocolVersion,
                    flags = snapshot.flags,
                    lastError = "Ring reports protocol ${snapshot.protocolVersion}; this app speaks protocol 1.",
                )
            }
            return
        }
        publish { it.copy(protocolVersion = snapshot.protocolVersion, flags = snapshot.flags) }
    }

    private fun applyBattery(value: ByteArray, source: BatterySource) {
        if (value.isEmpty()) return
        val percent = value[0].toInt() and 0xFF
        if (percent !in 0..100) {
            publish { it.copy(lastError = "Ring reported an invalid battery value ($percent)") }
            return
        }
        publish {
            it.copy(
                batteryPercent = percent,
                batteryUpdatedAt = System.currentTimeMillis(),
                batterySource = source,
            )
        }
    }

    private fun dispatchSos(value: ByteArray) {
        val payload = SosPayload(bytes = value.copyOf(), receivedAt = System.currentTimeMillis())
        for (listener in sosListeners) {
            try {
                listener(payload)
            } catch (error: RuntimeException) {
                // One bad listener must not stop the others.
            }
        }
    }

    private fun startBatteryPollIfNeeded() {
        val characteristic = batteryCharacteristic ?: return
        if (characteristic.supportsNotification()) return
        batteryPollJob?.cancel()
        batteryPollJob = scope.launch {
            while (isActive) {
                delay(RingProtocol.BATTERY_POLL_INTERVAL_MS)
                if (status.connection != ConnectionState.CONNECTED) continue
                enqueue(GattOp.ReadBattery(characteristic))
            }
        }
    }

    private fun stopBatteryPoll() {
        batteryPollJob?.cancel()
        batteryPollJob = null
    }

    // --------------------------------------------------------------- GATT queue

    private sealed interface GattOp {
        data class EnableNotify(val characteristic: BluetoothGattCharacteristic) : GattOp
        data class ReadStatus(val characteristic: BluetoothGattCharacteristic) : GattOp
        data class ReadBattery(val characteristic: BluetoothGattCharacteristic) : GattOp
        data class WriteAck(
            val characteristic: BluetoothGattCharacteristic,
            val payload: ByteArray,
        ) : GattOp
    }

    /** Android allows one outstanding GATT operation per connection, so queue them. */
    private fun enqueue(op: GattOp) {
        handler.post {
            if (released) return@post
            opQueue.addLast(op)
            pumpOps()
        }
    }

    private fun pumpOps() {
        if (currentOp != null) return
        val activeGatt = gatt ?: return
        val next = opQueue.removeFirstOrNull() ?: return
        currentOp = next
        val started = try {
            execute(activeGatt, next)
        } catch (security: SecurityException) {
            publish { it.copy(lastError = "Bluetooth permission was revoked") }
            false
        }
        if (!started) {
            // Skip just this operation: a missing CCCD must not stop the status read,
            // and a temporarily busy GATT must not drop queued acks.
            currentOp = null
            handler.post { pumpOps() }
            return
        }
        handler.removeCallbacks(opTimeout)
        handler.postDelayed(opTimeout, OP_TIMEOUT_MS)
    }

    private fun execute(gatt: BluetoothGatt, op: GattOp): Boolean = when (op) {
        is GattOp.EnableNotify -> enableNotifications(gatt, op.characteristic)
        is GattOp.ReadStatus -> readCharacteristic(gatt, op.characteristic)
        is GattOp.ReadBattery -> readCharacteristic(gatt, op.characteristic)
        is GattOp.WriteAck -> writeCharacteristic(gatt, op.characteristic, op.payload)
    }

    private fun finishCurrentOp(timedOut: Boolean) {
        handler.removeCallbacks(opTimeout)
        if (timedOut) {
            publish { it.copy(lastError = "The ring did not answer a GATT operation in time") }
        }
        currentOp = null
        pumpOps()
    }

    private fun enableNotifications(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic): Boolean {
        gatt.setCharacteristicNotification(characteristic, true)
        val descriptor = characteristic.getDescriptor(RingProtocol.CLIENT_CHARACTERISTIC_CONFIG)
            ?: return false
        val value = if (characteristic.supportsIndication() && !characteristic.supportsNotification()) {
            BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
        } else {
            BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeDescriptor(descriptor, value) == BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            descriptor.value = value
            @Suppress("DEPRECATION")
            gatt.writeDescriptor(descriptor)
        }
    }

    private fun readCharacteristic(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic): Boolean {
        @Suppress("DEPRECATION")
        return gatt.readCharacteristic(characteristic)
    }

    private fun writeCharacteristic(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        payload: ByteArray,
    ): Boolean {
        val writeType = if (characteristic.properties and
            BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0
        ) {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeCharacteristic(characteristic, payload, writeType) == BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            characteristic.writeType = writeType
            @Suppress("DEPRECATION")
            characteristic.value = payload
            @Suppress("DEPRECATION")
            gatt.writeCharacteristic(characteristic)
        }
    }

    // --------------------------------------------------------------------- scan

    private val scanCallbackImpl = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            handleScanResult(result)
        }

        override fun onBatchScanResults(results: MutableList<ScanResult>) {
            results.forEach(::handleScanResult)
        }

        override fun onScanFailed(errorCode: Int) {
            scanning = false
            publish {
                it.copy(
                    connection = if (it.connection == ConnectionState.SCANNING) {
                        if (requestedAddress == null) ConnectionState.NOT_PAIRED else ConnectionState.DISCONNECTED
                    } else {
                        it.connection
                    },
                    message = "Bluetooth scan failed (code $errorCode). Turn Bluetooth off and on, then retry.",
                    lastError = "scan failed code $errorCode",
                )
            }
        }
    }

    private fun handleScanResult(result: ScanResult) {
        val record = result.scanRecord
        val device = result.device ?: return
        val advertisedServices = record?.serviceUuids ?: emptyList()
        val serviceMatch = advertisedServices.any { it.uuid == RingProtocol.SAKHI_SERVICE }
        val advertisedName = record?.deviceName ?: device.safeName()
        val nameMatch = RingProtocol.matchesName(advertisedName)
        if (!serviceMatch && !nameMatch) return

        val previous = scanResults[device.address]
        scanResults[device.address] = ScanDevice(
            address = device.address,
            name = advertisedName?.takeIf { it.isNotBlank() } ?: previous?.name,
            rssi = result.rssi,
            serviceAdvertised = serviceMatch || previous?.serviceAdvertised == true,
        )
        scanCallback?.invoke(sortedScanResults())
    }

    private fun sortedScanResults(): List<ScanDevice> =
        scanResults.values.sortedByDescending { it.rssi }

    private fun hasBlePermissions(): Boolean = SakhiPermissions.hasBlePermissions(appContext)

    private fun isBluetoothEnabledSafely(): Boolean = try {
        bluetoothAdapter?.isEnabled == true
    } catch (security: SecurityException) {
        false
    }

    private fun BluetoothDevice.safeName(): String? = try {
        name
    } catch (security: SecurityException) {
        null
    }

    private fun BluetoothGattCharacteristic.supportsNotification(): Boolean =
        properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0

    private fun BluetoothGattCharacteristic.supportsIndication(): Boolean =
        properties and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0

    private fun publish(transform: (RingAdapterStatus) -> RingAdapterStatus) {
        status = transform(status)
        statusCallback?.invoke(status)
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 12_000L
        private const val OP_TIMEOUT_MS = 2_000L
    }
}
