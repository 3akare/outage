package app.outage.net

import app.outage.here.NoStamps
import app.outage.here.Stamp
import app.outage.here.StampSource
import app.outage.sensor.EventType
import app.outage.sensor.SensorController
import app.outage.sensor.SensorEvent

/**
 * event-ingest task 10: the Uploader's Outbox over the real sensor. The cell is added here, outside the sensor package,
 * so the sensor never holds location (sensor-android R9.6).
 *
 * ADR 0063: each event's cell was fixed when it was recorded ([StampSource], the cell where the phone was charging),
 * so moving the home spot later, or travelling, never re-labels an old event. An event with no stamp (recorded before
 * ADR 0063, or the stamp was lost) takes the home [spot] now, marked SPOT. With no cell at all nothing from that event
 * on is offered, and the events wait in the sensor (up to the 7-day retention) instead of being sent without an area.
 *
 * An event whose cell or clues are still coming is held, and so are the events after it (seq order), for at most
 * 15 s; [holdDelayMs] then tells the driver when to look again. Pure.
 */
class SensorOutbox(
    private val sensor: SensorController,
    private val stamps: StampSource = NoStamps,
    /** Every cell actually offered for upload, so delete-my-data can name them all. */
    private val onCellUsed: (String) -> Unit = {},
    private val spot: () -> String?,
) : OutboxPort {
    /** Set by [getPending]: milliseconds until the first held event settles, or null when nothing is held. */
    @Volatile var holdDelayMs: Long? = null
        private set

    override fun getPending(limit: Int): List<PendingEvent> {
        holdDelayMs = null
        val events = sensor.getPendingEvents(limit)
        if (events.isEmpty()) return emptyList()
        val byseq = stamps.stamps(events.map { it.seq })
        val now = stamps.nowMs()
        val boot = stamps.bootCount()
        val clues = stamps.cluesOn()
        val out = ArrayList<PendingEvent>(events.size)
        for (e in events) {
            val st = byseq[e.seq]
            if (st != null && !st.settled(now, boot)) {
                holdDelayMs = (st.holdUntilMs - now).coerceIn(0, HOLD_CAP_MS)
                break
            }
            val stamped = st?.cell
            val cell = stamped ?: spot() ?: break
            val source = if (stamped != null) st.source?.name else "SPOT"
            onCellUsed(cell)
            out += toPending(e, cell, source, if (clues) st else null)
        }
        return out
    }

    override fun ack(upToSeq: Long) {
        sensor.ackEvents(upToSeq)
        runCatching { stamps.ack(upToSeq) }
    }

    companion object {
        private const val HOLD_CAP_MS = 15_000L

        /**
         * A REPORT carries only the base fields plus `kind`; a LABEL carries only the base fields plus `refSeq` and
         * `answer`. The strict schema rejects the rest (ingest.ts). ADR 0063: any type may carry `cellSource`; only
         * UNPLUG and BATTERY_FULL carry `wifi` and `motion`, and only when known.
         */
        fun toPending(e: SensorEvent, cell: String, cellSource: String? = null, clues: Stamp? = null): PendingEvent {
            if (e.type == EventType.REPORT) {
                return PendingEvent(
                    seq = e.seq, type = e.type.name, recordedElapsedMs = e.recordedElapsedMs, cell = cell,
                    confidence = "HIGH", timeQuality = e.timeQuality.name, kind = "OUT", cellSource = cellSource,
                )
            }
            val label = e.type == EventType.LABEL
            val clueType = e.type == EventType.UNPLUG || e.type == EventType.BATTERY_FULL
            return PendingEvent(
                seq = e.seq,
                type = e.type.name,
                recordedElapsedMs = e.recordedElapsedMs,
                cell = cell,
                confidence = e.confidence.name,
                timeQuality = e.timeQuality.name,
                stopReason = if (label) null else e.stopReason,
                reason = if (label) null else e.reason,
                schedulingDelayMs = if (label) null else e.schedulingDelayMs,
                batteryPct = if (label) null else e.batteryPct,
                plugType = if (label) null else e.plugType.name,
                refSeq = e.refSeq,
                answer = e.answer,
                wifi = if (clueType) clues?.wifi?.name else null,
                motion = if (clueType) clues?.motion?.name else null,
                cellSource = cellSource,
            )
        }
    }
}
