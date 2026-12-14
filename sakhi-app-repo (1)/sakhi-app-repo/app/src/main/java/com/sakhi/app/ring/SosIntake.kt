package com.sakhi.app.ring

import com.sakhi.app.data.InsertOutcome
import com.sakhi.app.data.SosRecord
import com.sakhi.app.data.SosUserState

/** Persistence the SOS pipeline needs. Implemented by SakhiRepository, faked in tests. */
interface SosStore {
    fun findBySequence(sequence: Long): SosRecord?
    fun insertIfAbsent(record: SosRecord): InsertOutcome
    fun markRingAckSent(id: Long)
}

/** Local notification side effect. Implemented by SakhiNotifications. */
interface SosNotifier {
    fun notifySosReceived(record: SosRecord)
}

/** Returns true when the ack write was actually handed to the ring's GATT layer. */
fun interface SosAckSender {
    fun sendAck(sequence: Long): Boolean
}

sealed interface SosIntakeResult {
    data class Accepted(val record: SosRecord) : SosIntakeResult
    data class Duplicate(val record: SosRecord, val ackSent: Boolean) : SosIntakeResult
    data class Rejected(val reason: String, val detail: String) : SosIntakeResult
}

/**
 * The SOS pipeline, in the order the spec requires:
 *
 *  1. validate the packet
 *  2. if the sequence already exists, re-send the ack and stop (no duplicate alert)
 *  3. save the event with the phone's arrival time
 *  4. (UI state reacts to the saved list)
 *  5. post the local notification
 *  6. send the ack to the ring
 *
 * Contains no Android dependencies, so this exact code is unit tested.
 */
class SosIntake(
    private val store: SosStore,
    private val notifier: SosNotifier,
    private val ackSender: SosAckSender,
    private val debugLog: RejectedPacketLog,
) {

    fun handle(payload: SosPayload): SosIntakeResult {
        val parsed = SosCodec.parse(payload.bytes)
        if (parsed is SosPacketResult.Rejected) {
            debugLog.record(
                RejectedPacket(
                    receivedAt = payload.receivedAt,
                    reason = parsed.reason.label,
                    detail = parsed.detail,
                    hex = parsed.hex,
                ),
            )
            return SosIntakeResult.Rejected(parsed.reason.label, parsed.detail)
        }

        val packet = (parsed as SosPacketResult.Valid).packet

        // Step 2: the ring re-sends pending events after reconnecting.
        store.findBySequence(packet.sequence)?.let { existing ->
            val ackSent = ackSender.sendAck(packet.sequence)
            if (ackSent) store.markRingAckSent(existing.id)
            return SosIntakeResult.Duplicate(existing, ackSent)
        }

        // Step 3: save first, with the phone's arrival time.
        val draft = SosRecord(
            sequence = packet.sequence,
            arrivalTime = payload.receivedAt,
            ringUptimeMs = packet.ringUptimeMs,
            batteryPercent = packet.batteryPercent,
            protocolVersion = packet.protocolVersion,
            userState = SosUserState.NEW,
            ringAckSent = false,
            isSimulated = payload.simulated,
        )
        val outcome = store.insertIfAbsent(draft)
        if (!outcome.inserted) {
            // Lost a race against another delivery of the same sequence.
            val ackSent = ackSender.sendAck(packet.sequence)
            if (ackSent) store.markRingAckSent(outcome.record.id)
            return SosIntakeResult.Duplicate(outcome.record, ackSent)
        }

        // Step 5: local notification. Never claims delivery to anyone.
        notifier.notifySosReceived(outcome.record)

        // Step 6: ack the ring. Write-without-response, so success means "handed to
        // the GATT layer", not "ring confirmed".
        val ackSent = ackSender.sendAck(packet.sequence)
        if (ackSent) store.markRingAckSent(outcome.record.id)

        return SosIntakeResult.Accepted(outcome.record.copy(ringAckSent = ackSent))
    }
}
