package com.sakhi.app.ring

import java.util.UUID

/**
 * Byte-exact definition of the SAKHI ring BLE contract.
 *
 * Service:        5A4B0001-0000-4000-8000-00000000F001
 * Ring Status:    5A4B0001-0000-4000-8000-00000000F002  read + notify
 * SOS Event:      5A4B0001-0000-4000-8000-00000000F003  notify only
 * Ack:            5A4B0001-0000-4000-8000-00000000F004  write without response
 * Battery:        standard Battery Service 0x180F / characteristic 0x2A19
 *
 * Nothing in this file depends on the Android framework so the contract can be
 * verified with plain JVM tests.
 */
object RingProtocol {

    /** Protocol version this app speaks. Firmware byte 1 must equal this. */
    const val PROTOCOL_VERSION: Int = 0x01

    const val SOS_TYPE: Int = 0x01

    /** SOS notification payload is exactly 12 bytes. */
    const val SOS_PACKET_LENGTH: Int = 12

    /** Ack payload is the 4-byte little-endian sequence number. */
    const val ACK_PACKET_LENGTH: Int = 4

    /** Battery characteristic read interval used when the ring has no notify property. */
    const val BATTERY_POLL_INTERVAL_MS: Long = 60_000L

    /** Secondary scan match: advertised name starts with this prefix. */
    const val DEVICE_NAME_PREFIX: String = "SAKHI-RING"

    /** How long the app waits for one fresh GPS fix before falling back to last known. */
    const val FRESH_LOCATION_TIMEOUT_MS: Long = 15_000L

    val SAKHI_SERVICE: UUID = UUID.fromString("5A4B0001-0000-4000-8000-00000000F001")
    val RING_STATUS: UUID = UUID.fromString("5A4B0001-0000-4000-8000-00000000F002")
    val SOS_EVENT: UUID = UUID.fromString("5A4B0001-0000-4000-8000-00000000F003")
    val SOS_ACK: UUID = UUID.fromString("5A4B0001-0000-4000-8000-00000000F004")

    val BATTERY_SERVICE: UUID = UUID.fromString("0000180F-0000-1000-8000-00805F9B34FB")
    val BATTERY_LEVEL: UUID = UUID.fromString("00002A19-0000-1000-8000-00805F9B34FB")
    val CLIENT_CHARACTERISTIC_CONFIG: UUID = UUID.fromString("00002902-0000-1000-8000-00805F9B34FB")

    /** Ring Status byte 1 flag bits. */
    const val FLAG_SOS_ACTIVE: Int = 0x01
    const val FLAG_CHARGING: Int = 0x02
    const val FLAG_LOW_BATTERY: Int = 0x04

    /** Dashboard battery warning thresholds. */
    const val LOW_BATTERY_WARN_PERCENT: Int = 20
    const val LOW_BATTERY_CRITICAL_PERCENT: Int = 10

    fun isValidBatteryPercent(value: Int?): Boolean = value != null && value in 0..100

    fun matchesName(advertisedName: String?): Boolean =
        advertisedName?.trim()?.startsWith(DEVICE_NAME_PREFIX, ignoreCase = true) == true
}

/** Decoded Ring Status characteristic (5A4B…F002). */
data class RingStatusSnapshot(
    val protocolVersion: Int,
    val flags: RingStatusFlags?,
) {
    val isProtocolSupported: Boolean get() = protocolVersion == RingProtocol.PROTOCOL_VERSION
}

object RingStatusParser {
    /**
     * Byte 0 = protocol version, byte 1 = flags (bit0 SOS active, bit1 charging,
     * bit2 low battery). Returns null for an empty value.
     */
    fun parse(bytes: ByteArray): RingStatusSnapshot? {
        if (bytes.isEmpty()) return null
        val version = bytes[0].toInt() and 0xFF
        val flags = if (bytes.size >= 2) {
            val raw = bytes[1].toInt() and 0xFF
            RingStatusFlags(
                sosActive = raw and RingProtocol.FLAG_SOS_ACTIVE != 0,
                charging = raw and RingProtocol.FLAG_CHARGING != 0,
                lowBattery = raw and RingProtocol.FLAG_LOW_BATTERY != 0,
            )
        } else {
            null
        }
        return RingStatusSnapshot(protocolVersion = version, flags = flags)
    }
}
