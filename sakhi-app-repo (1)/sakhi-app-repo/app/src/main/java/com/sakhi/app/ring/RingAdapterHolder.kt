package com.sakhi.app.ring

import java.util.concurrent.CopyOnWriteArrayList

/**
 * The one [RingAdapter] the app's state layer holds.
 *
 * It forwards to [RealRingAdapter] by default and swaps to [DemoRingAdapter]
 * only while demo mode is on. Swapping releases the previous adapter, so the real
 * BLE stack is never left running behind demo data, and demo mode can never be
 * active unless the user turned it on.
 */
class RingAdapterHolder(
    private val realFactory: () -> RingAdapter,
    private val demoFactory: (Long) -> RingAdapter,
) : RingAdapter {

    private var delegate: RingAdapter = realFactory()
    private var demoActive = false
    private var released = false

    private val sosListeners = CopyOnWriteArrayList<(SosPayload) -> Unit>()
    private var statusCallback: ((RingAdapterStatus) -> Unit)? = null
    private var scanCallback: ((List<ScanDevice>) -> Unit)? = null

    private val sosFanOut: (SosPayload) -> Unit = { payload ->
        for (listener in sosListeners) {
            try {
                listener(payload)
            } catch (error: RuntimeException) {
                // One failing listener must not block the rest.
            }
        }
    }

    init {
        wire(delegate)
    }

    val isDemoActive: Boolean get() = demoActive

    /**
     * Activates or deactivates demo mode. [startSequence] keeps simulated sequence
     * numbers from colliding with events already in history.
     */
    fun setDemoMode(enabled: Boolean, startSequence: Long = 1L) {
        if (released || enabled == demoActive) return
        delegate.stopScan()
        delegate.disconnect()
        delegate.release()
        demoActive = enabled
        delegate = if (enabled) demoFactory(startSequence) else realFactory()
        wire(delegate)
        scanCallback?.invoke(emptyList())
        statusCallback?.invoke(delegate.currentStatus())
    }

    /** Returns false when demo mode is not active or the demo ring is not connected. */
    fun simulateSos(): Boolean {
        val demo = delegate as? DemoRingAdapter ?: return false
        return demo.simulateSos()
    }

    private fun wire(adapter: RingAdapter) {
        adapter.setStatusCallback { status -> statusCallback?.invoke(status) }
        adapter.setScanCallback { results -> scanCallback?.invoke(results) }
        adapter.subscribeToSos(sosFanOut)
    }

    override fun startScan() = delegate.startScan()

    override fun stopScan() = delegate.stopScan()

    override fun connect(address: String) = delegate.connect(address)

    override fun disconnect() = delegate.disconnect()

    override fun forgetDevice() = delegate.forgetDevice()

    override fun getBatteryLevel(): Int? = delegate.getBatteryLevel()

    override fun currentStatus(): RingAdapterStatus = delegate.currentStatus()

    override fun subscribeToSos(listener: (SosPayload) -> Unit) {
        sosListeners.addIfAbsent(listener)
    }

    override fun unsubscribeFromSos(listener: (SosPayload) -> Unit) {
        sosListeners.remove(listener)
    }

    override fun sendAck(sequence: Long) = delegate.sendAck(sequence)

    override fun setStatusCallback(callback: ((RingAdapterStatus) -> Unit)?) {
        statusCallback = callback
        callback?.invoke(delegate.currentStatus())
    }

    override fun setScanCallback(callback: ((List<ScanDevice>) -> Unit)?) {
        scanCallback = callback
    }

    override fun release() {
        released = true
        sosListeners.clear()
        statusCallback = null
        scanCallback = null
        delegate.release()
    }
}
