package com.sakhi.app.ring

/**
 * Decoding and encoding of the 12-byte SOS Event payload and the 4-byte ack.
 *
 * Payload layout:
 *   byte 0      type (0x01 = SOS)
 *   byte 1      protocol version (0x01)
 *   bytes 2-5   sequence number, uint32 little-endian
 *   bytes 6-9   ring uptime in ms, uint32 little-endian
 *   byte 10     battery percent
 *   byte 11     XOR of bytes 0-10
 *
 * A packet is rejected when its length, type, version or checksum is wrong.
 */
enum class SosRejectReason(val label: String) {
    EMPTY("empty payload"),
    WRONG_LENGTH("wrong length"),
    WRONG_TYPE("wrong type"),
    WRONG_VERSION("wrong protocol version"),
    BAD_CHECKSUM("checksum mismatch"),
}

data class SosPacket(
    val type: Int,
    val protocolVersion: Int,
    val sequence: Long,
    val ringUptimeMs: Long,
    /** Battery byte as reported. Null when the byte is outside 0-100, so no made-up value is shown. */
    val batteryPercent: Int?,
    val rawBatteryByte: Int,
)

sealed interface SosPacketResult {
    data class Valid(val packet: SosPacket) : SosPacketResult
    data class Rejected(
        val reason: SosRejectReason,
        val detail: String,
        val hex: String,
    ) : SosPacketResult
}

object SosCodec {

    fun parse(bytes: ByteArray): SosPacketResult {
        if (bytes.isEmpty()) {
            return SosPacketResult.Rejected(SosRejectReason.EMPTY, "0 bytes received", "")
        }
        val hex = toHex(bytes)
        if (bytes.size != RingProtocol.SOS_PACKET_LENGTH) {
            return SosPacketResult.Rejected(
                SosRejectReason.WRONG_LENGTH,
                "expected ${RingProtocol.SOS_PACKET_LENGTH} bytes, got ${bytes.size}",
                hex,
            )
        }
        val type = bytes[0].toInt() and 0xFF
        if (type != RingProtocol.SOS_TYPE) {
            return SosPacketResult.Rejected(
                SosRejectReason.WRONG_TYPE,
                "type 0x${type.toString(16).padStart(2, '0')} is not SOS (0x01)",
                hex,
            )
        }
        val version = bytes[1].toInt() and 0xFF
        if (version != RingProtocol.PROTOCOL_VERSION) {
            return SosPacketResult.Rejected(
                SosRejectReason.WRONG_VERSION,
                "protocol 0x${version.toString(16).padStart(2, '0')}, expected 0x01",
                hex,
            )
        }
        val receivedChecksum = bytes[11].toInt() and 0xFF
        val computedChecksum = checksumOf(bytes)
        if (receivedChecksum != computedChecksum) {
            return SosPacketResult.Rejected(
                SosRejectReason.BAD_CHECKSUM,
                "got 0x${receivedChecksum.toString(16).padStart(2, '0')}, " +
                    "computed 0x${computedChecksum.toString(16).padStart(2, '0')}",
                hex,
            )
        }
        val rawBattery = bytes[10].toInt() and 0xFF
        return SosPacketResult.Valid(
            SosPacket(
                type = type,
                protocolVersion = version,
                sequence = readUInt32(bytes, 2),
                ringUptimeMs = readUInt32(bytes, 6),
                batteryPercent = if (rawBattery in 0..100) rawBattery else null,
                rawBatteryByte = rawBattery,
            ),
        )
    }

    /** Builds a spec-compliant packet. Used by tests and by the demo adapter's simulated SOS. */
    fun encode(
        sequence: Long,
        ringUptimeMs: Long,
        batteryPercent: Int,
        type: Int = RingProtocol.SOS_TYPE,
        version: Int = RingProtocol.PROTOCOL_VERSION,
    ): ByteArray {
        val out = ByteArray(RingProtocol.SOS_PACKET_LENGTH)
        out[0] = type.toByte()
        out[1] = version.toByte()
        writeUInt32(out, 2, sequence)
        writeUInt32(out, 6, ringUptimeMs)
        out[10] = batteryPercent.coerceIn(0, 100).toByte()
        out[11] = checksumOf(out).toByte()
        return out
    }

    /** XOR of the first 11 bytes. */
    fun checksumOf(bytes: ByteArray): Int {
        var acc = 0
        for (i in 0 until minOf(11, bytes.size)) {
            acc = acc xor (bytes[i].toInt() and 0xFF)
        }
        return acc and 0xFF
    }

    /** 4-byte little-endian sequence number written to the Ack characteristic. */
    fun ackPayload(sequence: Long): ByteArray {
        val out = ByteArray(RingProtocol.ACK_PACKET_LENGTH)
        writeUInt32(out, 0, sequence)
        return out
    }

    fun readUInt32(bytes: ByteArray, offset: Int): Long {
        if (offset < 0 || offset + 4 > bytes.size) return 0L
        var value = 0L
        for (i in 0 until 4) {
            value = value or ((bytes[offset + i].toLong() and 0xFFL) shl (8 * i))
        }
        return value
    }

    fun writeUInt32(bytes: ByteArray, offset: Int, value: Long) {
        for (i in 0 until 4) {
            bytes[offset + i] = ((value shr (8 * i)) and 0xFFL).toByte()
        }
    }

    fun toHex(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val sb = StringBuilder(bytes.size * 3)
        for ((index, b) in bytes.withIndex()) {
            if (index > 0) sb.append(' ')
            sb.append((b.toInt() and 0xFF).toString(16).padStart(2, '0'))
        }
        return sb.toString()
    }

    /** Human-readable ring uptime for history rows. */
    fun formatUptime(uptimeMs: Long): String {
        val totalSeconds = uptimeMs / 1000
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return when {
            hours > 0 -> "${hours}h ${minutes}m ${seconds}s"
            minutes > 0 -> "${minutes}m ${seconds}s"
            else -> "${seconds}s"
        }
    }
}
