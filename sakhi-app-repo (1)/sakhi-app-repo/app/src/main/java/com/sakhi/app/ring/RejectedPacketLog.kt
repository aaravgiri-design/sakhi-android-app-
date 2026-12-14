package com.sakhi.app.ring

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Rejected SOS packets are never shown as alerts. They are kept in this capped,
 * in-memory list so the Settings diagnostics section can show what was dropped
 * and why. Nothing is sent anywhere.
 */
data class RejectedPacket(
    val receivedAt: Long,
    val reason: String,
    val detail: String,
    val hex: String,
)

class RejectedPacketLog(private val capacity: Int = 25) {

    private val _entries = MutableStateFlow<List<RejectedPacket>>(emptyList())
    val entries: StateFlow<List<RejectedPacket>> = _entries.asStateFlow()

    @Synchronized
    fun record(packet: RejectedPacket) {
        _entries.value = (listOf(packet) + _entries.value).take(capacity)
    }

    fun clear() {
        _entries.value = emptyList()
    }
}
