package com.sakhi.app.ring

import com.sakhi.app.data.InsertOutcome
import com.sakhi.app.data.SosRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SosIntakeTest {

    private class FakeStore : SosStore {
        val records = LinkedHashMap<Long, SosRecord>()
        private var nextId = 1L

        override fun findBySequence(sequence: Long): SosRecord? = records[sequence]

        override fun insertIfAbsent(record: SosRecord): InsertOutcome {
            records[record.sequence]?.let { existing -> return InsertOutcome(existing, false) }
            val stored = record.copy(id = nextId)
            nextId += 1
            records[record.sequence] = stored
            return InsertOutcome(stored, true)
        }

        override fun markRingAckSent(id: Long) {
            val entry = records.entries.firstOrNull { it.value.id == id } ?: return
            entry.setValue(entry.value.copy(ringAckSent = true))
        }
    }

    private class CountingNotifier : SosNotifier {
        var count = 0
        override fun notifySosReceived(record: SosRecord) {
            count += 1
        }
    }

    private class CountingAck(private val result: Boolean = true) : SosAckSender {
        val sequences = mutableListOf<Long>()
        override fun sendAck(sequence: Long): Boolean {
            sequences.add(sequence)
            return result
        }
    }

    @Test
    fun `duplicate delivery of one sequence creates exactly one history entry`() {
        val store = FakeStore()
        val notifier = CountingNotifier()
        val ack = CountingAck()
        val log = RejectedPacketLog()
        val intake = SosIntake(store, notifier, ack, log)

        val payload = SosPayload(
            bytes = SosCodec.encode(sequence = 42L, ringUptimeMs = 5_000L, batteryPercent = 76),
            receivedAt = 1_700_000_000_000L,
        )

        val first = intake.handle(payload)
        val second = intake.handle(payload)

        assertTrue(first is SosIntakeResult.Accepted)
        assertTrue(second is SosIntakeResult.Duplicate)
        assertEquals(1, store.records.size)
        assertEquals(1, notifier.count)
        // The ring gets an ack for the first save and again for the re-send.
        assertEquals(listOf(42L, 42L), ack.sequences)
        assertEquals(true, store.records[42L]?.ringAckSent)
    }

    @Test
    fun `saved event keeps arrival time battery and sequence`() {
        val store = FakeStore()
        val intake = SosIntake(store, CountingNotifier(), CountingAck(), RejectedPacketLog())

        intake.handle(
            SosPayload(
                bytes = SosCodec.encode(sequence = 7L, ringUptimeMs = 61_000L, batteryPercent = 12),
                receivedAt = 1_600_000_000_000L,
            ),
        )

        val saved = store.records.getValue(7L)
        assertEquals(1_600_000_000_000L, saved.arrivalTime)
        assertEquals(61_000L, saved.ringUptimeMs)
        assertEquals(12, saved.batteryPercent)
        assertEquals(1, saved.protocolVersion)
    }

    @Test
    fun `invalid packet is rejected logged and never stored`() {
        val store = FakeStore()
        val notifier = CountingNotifier()
        val ack = CountingAck()
        val log = RejectedPacketLog()
        val intake = SosIntake(store, notifier, ack, log)

        val corrupted = SosCodec.encode(sequence = 3L, ringUptimeMs = 1_000L, batteryPercent = 50)
        corrupted[5] = 9
        val result = intake.handle(SosPayload(corrupted, 1L))

        assertTrue(result is SosIntakeResult.Rejected)
        assertEquals(0, store.records.size)
        assertEquals(0, notifier.count)
        assertEquals(0, ack.sequences.size)
        assertEquals(1, log.entries.value.size)
        assertEquals("checksum mismatch", log.entries.value.first().reason)
    }

    @Test
    fun `duplicate still sends the ack when the ring re-sends after reconnecting`() {
        val store = FakeStore()
        val ack = CountingAck()
        val intake = SosIntake(store, CountingNotifier(), ack, RejectedPacketLog())

        val payload = SosPayload(SosCodec.encode(11L, 2_000L, 60), 100L)
        intake.handle(payload)
        intake.handle(payload)
        intake.handle(payload)

        assertEquals(1, store.records.size)
        assertEquals(3, ack.sequences.size)
    }

    @Test
    fun `simulated payloads are stored as simulated and real payloads are not`() {
        val store = FakeStore()
        val intake = SosIntake(store, CountingNotifier(), CountingAck(), RejectedPacketLog())

        intake.handle(SosPayload(SosCodec.encode(20L, 0L, 70), 10L))
        intake.handle(SosPayload(SosCodec.encode(21L, 0L, 70), 11L, simulated = true))

        assertEquals(false, store.records.getValue(20L).isSimulated)
        assertEquals(true, store.records.getValue(21L).isSimulated)
    }

    @Test
    fun `ack flag is only set when the adapter reported a write`() {
        val store = FakeStore()
        val intake = SosIntake(store, CountingNotifier(), CountingAck(result = false), RejectedPacketLog())

        intake.handle(SosPayload(SosCodec.encode(1L, 0L, 55), 5L))

        assertEquals(false, store.records.getValue(1L).ringAckSent)
    }
}
