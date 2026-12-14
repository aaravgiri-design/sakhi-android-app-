package com.sakhi.app.ring

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SosCodecTest {

    @Test
    fun `round trips a valid packet with little-endian fields`() {
        val bytes = SosCodec.encode(sequence = 0x01020304L, ringUptimeMs = 90_061_000L, batteryPercent = 87)
        val result = SosCodec.parse(bytes)

        assertTrue(result is SosPacketResult.Valid)
        val packet = (result as SosPacketResult.Valid).packet
        assertEquals(0x01020304L, packet.sequence)
        assertEquals(90_061_000L, packet.ringUptimeMs)
        assertEquals(87, packet.batteryPercent)
        assertEquals(RingProtocol.SOS_TYPE, packet.type)
        assertEquals(RingProtocol.PROTOCOL_VERSION, packet.protocolVersion)
    }

    @Test
    fun `sequence and uptime are encoded little-endian`() {
        val bytes = SosCodec.encode(sequence = 1L, ringUptimeMs = 2L, batteryPercent = 50)
        assertEquals(1, bytes[2].toInt())
        assertEquals(0, bytes[3].toInt())
        assertEquals(2, bytes[6].toInt())
        assertEquals(0, bytes[7].toInt())
    }

    @Test
    fun `rejects a packet with the wrong length`() {
        val short = SosCodec.encode(5L, 0L, 50).copyOf(11)
        val result = SosCodec.parse(short)
        assertTrue(result is SosPacketResult.Rejected)
        assertEquals(
            SosRejectReason.WRONG_LENGTH,
            (result as SosPacketResult.Rejected).reason,
        )
    }

    @Test
    fun `rejects a packet with the wrong type`() {
        val bytes = SosCodec.encode(5L, 0L, 50, type = 0x02)
        val result = SosCodec.parse(bytes)
        assertTrue(result is SosPacketResult.Rejected)
        assertEquals(SosRejectReason.WRONG_TYPE, (result as SosPacketResult.Rejected).reason)
    }

    @Test
    fun `rejects a packet with the wrong protocol version`() {
        val bytes = SosCodec.encode(5L, 0L, 50, version = 0x02)
        val result = SosCodec.parse(bytes)
        assertTrue(result is SosPacketResult.Rejected)
        assertEquals(SosRejectReason.WRONG_VERSION, (result as SosPacketResult.Rejected).reason)
    }

    @Test
    fun `rejects a packet whose checksum does not match`() {
        val bytes = SosCodec.encode(5L, 0L, 50)
        bytes[10] = 91
        val result = SosCodec.parse(bytes)
        assertTrue(result is SosPacketResult.Rejected)
        assertEquals(SosRejectReason.BAD_CHECKSUM, (result as SosPacketResult.Rejected).reason)
    }

    @Test
    fun `checksum is the xor of bytes zero to ten`() {
        val bytes = byteArrayOf(0x01, 0x01, 0x07, 0x00, 0x00, 0x00, 0x10, 0x00, 0x00, 0x00, 0x4E)
        val expected = 0x01 xor 0x01 xor 0x07 xor 0x10 xor 0x4E
        assertEquals(expected, SosCodec.checksumOf(bytes))
    }

    @Test
    fun `out of range battery byte is reported as unknown rather than invented`() {
        val bytes = SosCodec.encode(9L, 0L, 50)
        bytes[10] = 0xFF.toByte()
        bytes[11] = SosCodec.checksumOf(bytes).toByte()
        val packet = (SosCodec.parse(bytes) as SosPacketResult.Valid).packet
        assertNull(packet.batteryPercent)
        assertEquals(255, packet.rawBatteryByte)
    }

    @Test
    fun `ack payload is the four byte little endian sequence`() {
        val payload = SosCodec.ackPayload(0x01020304L)
        assertEquals(4, payload.size)
        assertEquals(0x04.toByte(), payload[0])
        assertEquals(0x03.toByte(), payload[1])
        assertEquals(0x02.toByte(), payload[2])
        assertEquals(0x01.toByte(), payload[3])
    }

    @Test
    fun `ring status flags are decoded from byte one`() {
        val snapshot = RingStatusParser.parse(byteArrayOf(0x01, 0x07))
        assertEquals(1, snapshot?.protocolVersion)
        assertEquals(true, snapshot?.flags?.sosActive)
        assertEquals(true, snapshot?.flags?.charging)
        assertEquals(true, snapshot?.flags?.lowBattery)
        assertEquals(true, snapshot?.isProtocolSupported)
    }

    @Test
    fun `unsupported ring protocol version is flagged`() {
        val snapshot = RingStatusParser.parse(byteArrayOf(0x02, 0x00))
        assertEquals(2, snapshot?.protocolVersion)
        assertEquals(false, snapshot?.isProtocolSupported)
    }
}
