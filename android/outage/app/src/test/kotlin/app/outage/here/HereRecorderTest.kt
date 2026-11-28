package app.outage.here

import app.outage.map.LagosFixtures
import app.outage.net.EventsRequest
import app.outage.net.SensorOutbox
import app.outage.net.WireEvent
import app.outage.net.WireJson
import app.outage.onboarding.MiniJson
import app.outage.sensor.Confidence
import app.outage.sensor.DefaultSensorController
import app.outage.sensor.EventType
import app.outage.sensor.Facts
import app.outage.sensor.FakeClock
import app.outage.sensor.FakePlatform
import app.outage.sensor.MemoryEventStore
import app.outage.sensor.Plug
import app.outage.sensor.SensorEvent
import app.outage.sensor.Source
import app.outage.sensor.TimeQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** ADR 0063: per-event cell stamping, cellSource, clues and the settling hold. */
class HereRecorderTest {
    private val home = "88589c984dfffff"
    private val ikeja = "88588264e3fffff"
    private val locator by lazy { CellLocator(LagosFixtures.geo.cells) }

    private class Probes : HereProbes {
        val fixes = ArrayList<(Fix?) -> Unit>()
        val motions = ArrayList<(MotionClue?) -> Unit>()
        var history: WifiHistory? = WifiHistory(true, emptyList())
        var hasAccelerometer = true
        val scheduled = ArrayList<Long>()
        override fun requestFix(onResult: (Fix?) -> Unit) { fixes += onResult }
        override fun wifi(): WifiHistory? = history
        override fun startMotion(onResult: (MotionClue?) -> Unit): Boolean { if (hasAccelerometer) motions += onResult; return hasAccelerometer }
        override fun schedule(delayMs: Long, block: () -> Unit) { scheduled += delayMs }
    }

    private class Settings(var location: Boolean = true, var clues: Boolean = true) : HereSettings {
        override fun locationOn() = location
        override fun cluesOn() = clues
    }

    private var now = 1_000_000L
    private var boot = 1
    private var spot: String? = home
    private val probes = Probes()
    private val settings = Settings()
    private val store = MemoryHereStore()
    private var settledCalls = 0
    private val rec = HereRecorder(store, { now }, { boot }, { spot }, settings, probes, { locator }).also { it.onSettled = { settledCalls++ } }

    private fun ev(seq: Long, type: EventType, source: Source = Source.RECEIVER, refSeq: Long? = null) = SensorEvent(
        seq = seq, type = type, elapsedMs = 0, recordedElapsedMs = now, timeQuality = TimeQuality.OK, confidence = Confidence.HIGH,
        stopReason = null, batteryPct = 60, plugType = if (type == EventType.UNPLUG) Plug.NONE else Plug.AC, schedulingDelayMs = null,
        reason = null, source = source, refSeq = refSeq, answer = if (refSeq != null) "YES" else null,
    )

    private fun stamp(seq: Long) = store.get(listOf(seq))[seq]!!

    @Test
    fun plug_in_reads_the_position_once_and_the_session_carries_that_cell() {
        rec.onEvent(ev(1, EventType.ARMED))
        assertEquals(1, probes.fixes.size)
        // Until the fix lands the ARMED is held, with the home spot as its fallback.
        assertEquals(home, stamp(1).cell)
        assertEquals(CellSource.SPOT, stamp(1).source)
        assertFalse(stamp(1).settled(now, boot))

        now += 2_000
        probes.fixes[0](Fix(6.60487, 3.35011, 25f, false))
        assertEquals(ikeja, stamp(1).cell)
        assertEquals(CellSource.HERE, stamp(1).source)
        assertTrue(stamp(1).settled(now, boot))
        assertTrue(settledCalls > 0)

        // A heartbeat ARMED is the same session: no new read, same cell.
        now += 600_000
        rec.onEvent(ev(2, EventType.ARMED))
        assertEquals(1, probes.fixes.size)
        assertEquals(ikeja, stamp(2).cell)
        assertEquals(CellSource.HERE, stamp(2).source)

        // The unplug happens where the phone was charging, even if the home spot is elsewhere.
        now += 60_000
        rec.onEvent(ev(3, EventType.UNPLUG))
        assertEquals(ikeja, stamp(3).cell)
        assertEquals(CellSource.HERE, stamp(3).source)
        assertEquals(1, probes.fixes.size)

        // Power back (or plugged in somewhere new): a new session, so one new read.
        now += 3_600_000
        rec.onEvent(ev(4, EventType.REPLUG))
        assertEquals(2, probes.fixes.size)
        probes.fixes[1](null)
        assertEquals(home, stamp(4).cell)
        assertEquals(CellSource.SPOT, stamp(4).source)
        assertTrue(stamp(4).settled(now, boot))
    }

    @Test
    fun without_permission_no_position_is_asked_and_events_use_the_spot_at_once() {
        settings.location = false
        rec.onEvent(ev(1, EventType.ARMED))
        assertTrue(probes.fixes.isEmpty())
        assertEquals(home, stamp(1).cell)
        assertEquals(CellSource.SPOT, stamp(1).source)
        assertTrue(stamp(1).settled(now, boot))
    }

    @Test
    fun a_fix_in_the_lagoon_a_mock_or_a_rough_fix_falls_back_to_the_spot() {
        for ((i, fix) in listOf(Fix(6.50, 3.42, 20f, false), Fix(6.60487, 3.35011, 20f, true), Fix(6.60487, 3.35011, 3_000f, false)).withIndex()) {
            val seq = 10L + i * 2
            rec.onEvent(ev(seq, EventType.ARMED))
            probes.fixes.last()(fix)
            assertEquals(home, stamp(seq).cell)
            assertEquals(CellSource.SPOT, stamp(seq).source)
            rec.onEvent(ev(seq + 1, EventType.DISARMED))
        }
    }

    @Test
    fun an_unplug_seconds_after_plug_in_waits_for_the_same_fix() {
        rec.onEvent(ev(1, EventType.ARMED))
        now += 4_000
        rec.onEvent(ev(2, EventType.UNPLUG))
        assertTrue(stamp(2).waiting and Stamp.FIX != 0)
        probes.fixes[0](Fix(6.60487, 3.35011, 25f, false))
        assertEquals(ikeja, stamp(2).cell)
        assertEquals(CellSource.HERE, stamp(2).source)
    }

    @Test
    fun the_cell_is_fixed_at_event_time_not_at_upload_time() {
        settings.location = false
        val platform = FakePlatform(Facts(Plug.AC, 70))
        val clock = FakeClock(now)
        val sensor = DefaultSensorController(MemoryEventStore(), clock, platform)
        sensor.addListener(rec::onEvent)
        sensor.start()
        // The person moves their home spot after the event was recorded.
        spot = "885882650bfffff"
        val out = SensorOutbox(sensor, rec) { spot }.getPending(10)
        assertEquals(listOf("ARMED"), out.map { it.type })
        assertEquals(home, out[0].cell)
        assertEquals("SPOT", out[0].cellSource)
    }

    @Test
    fun an_event_with_no_stamp_takes_the_spot_now_and_none_without_a_spot() {
        settings.location = false
        val platform = FakePlatform(Facts(Plug.AC, 70))
        val sensor = DefaultSensorController(MemoryEventStore(), FakeClock(now), platform)
        sensor.start() // no listener: recorded before ADR 0063
        assertTrue(SensorOutbox(sensor, rec) { null }.getPending(10).isEmpty())
        val out = SensorOutbox(sensor, rec) { home }.getPending(10)
        assertEquals(home, out.single().cell)
        assertEquals("SPOT", out.single().cellSource)
    }

    @Test
    fun a_label_takes_the_cell_of_the_unplug_it_answers() {
        rec.onEvent(ev(1, EventType.ARMED))
        probes.fixes[0](Fix(6.60487, 3.35011, 25f, false))
        rec.onEvent(ev(2, EventType.UNPLUG))
        // Back home, a new session with no fix yet; the person answers about the earlier unplug.
        settings.location = false
        rec.onEvent(ev(3, EventType.REPLUG))
        rec.onEvent(ev(4, EventType.LABEL, refSeq = 2))
        assertEquals(ikeja, stamp(4).cell)
        assertEquals(CellSource.HERE, stamp(4).source)
        assertEquals(home, stamp(3).cell)
    }

    @Test
    fun unplug_clues_settle_and_the_hold_never_passes_15_seconds() {
        settings.location = false
        rec.onEvent(ev(1, EventType.ARMED))
        val unplugAt = now
        rec.onEvent(ev(2, EventType.UNPLUG))
        assertEquals(Stamp.WIFI or Stamp.MOTION, stamp(2).waiting)
        assertEquals(unplugAt + 15_000, stamp(2).holdUntilMs)
        assertTrue(probes.scheduled.any { it in 1..15_001 })

        val sensorEvents = listOf(ev(1, EventType.ARMED), ev(2, EventType.UNPLUG))
        val fakeSensor = FixedSensor(sensorEvents)
        val outbox = SensorOutbox(fakeSensor, rec) { home }

        // Held: only the ARMED before it goes, and the driver is told when to look again (at most 15 s).
        now = unplugAt + 3_000
        assertEquals(listOf(1L), outbox.getPending(10).map { it.seq })
        assertEquals(12_000L, outbox.holdDelayMs)

        // The phone was clearly moved: motion settles early; Wi-Fi still needs the window.
        probes.motions[0](MotionClue.MOVED)
        assertEquals(Stamp.WIFI, stamp(2).waiting)

        // Exactly 15 s: Wi-Fi is decided as STAYED at read time, and the unplug goes out with both clues.
        now = unplugAt + 15_000
        val out = outbox.getPending(10)
        assertEquals(listOf(1L, 2L), out.map { it.seq })
        assertEquals("STAYED", out[1].wifi)
        assertEquals("MOVED", out[1].motion)
        assertNull(out[0].wifi) // ARMED never carries clues
        assertNull(outbox.holdDelayMs)
    }

    @Test
    fun a_clue_that_never_comes_is_simply_left_out_after_15_seconds() {
        settings.location = false
        probes.history = null // no Wi-Fi watcher running
        val unplugAt = now
        rec.onEvent(ev(1, EventType.UNPLUG))
        assertEquals(Stamp.MOTION, stamp(1).waiting)
        val outbox = SensorOutbox(FixedSensor(listOf(ev(1, EventType.UNPLUG))), rec) { home }
        now = unplugAt + 14_999
        assertTrue(outbox.getPending(10).isEmpty())
        now = unplugAt + 15_000
        val e = outbox.getPending(10).single()
        assertNull(e.wifi)
        assertNull(e.motion)
    }

    @Test
    fun a_wifi_drop_settles_at_once() {
        settings.location = false
        probes.hasAccelerometer = false
        probes.history = WifiHistory(true, listOf(WifiChange(now - 1_000, false)))
        rec.onEvent(ev(1, EventType.UNPLUG))
        assertEquals(0, stamp(1).waiting)
        assertEquals(WifiClue.DROPPED, stamp(1).wifi)
        assertNull(stamp(1).motion)
    }

    @Test
    fun after_a_reboot_a_waiting_event_goes_out_without_clues() {
        settings.location = false
        rec.onEvent(ev(1, EventType.UNPLUG))
        assertFalse(stamp(1).settled(now, boot))
        assertTrue(stamp(1).settled(now, boot + 1))
    }

    @Test
    fun clues_off_and_job_events_collect_nothing_and_send_nothing() {
        settings.location = false
        settings.clues = false
        rec.onEvent(ev(1, EventType.UNPLUG))
        assertEquals(0, stamp(1).waiting)
        assertTrue(probes.motions.isEmpty())
        settings.clues = true
        rec.onEvent(ev(2, EventType.BATTERY_FULL, source = Source.JOB))
        assertEquals(0, stamp(2).waiting)
        assertTrue(probes.motions.isEmpty())

        // Turned off after a clue was collected: the clue is not sent.
        rec.onEvent(ev(3, EventType.UNPLUG))
        probes.motions[0](MotionClue.STILL)
        settings.clues = false
        now += 20_000
        val out = SensorOutbox(FixedSensor(listOf(ev(3, EventType.UNPLUG))), rec) { home }.getPending(10).single()
        assertNull(out.motion)
        assertNull(out.wifi)
    }

    @Test
    fun wire_json_carries_the_new_fields_only_when_known() {
        fun encoded(e: WireEvent): Map<*, *> {
            val m = MiniJson.parse(WireJson.encodeRequest(EventsRequest("kg4yq7mxwb2ndpr3tfhj5vcsaz", listOf(e)))) as Map<*, *>
            return (m["events"] as List<*>)[0] as Map<*, *>
        }
        val base = WireEvent("kg4yq7mxwb2ndpr3tfhj5vcsaz", 3, "UNPLUG", 0, ikeja, "HIGH")
        val with = encoded(base.copy(wifi = "DROPPED", motion = "STILL", cellSource = "HERE"))
        assertEquals("DROPPED", with["wifi"])
        assertEquals("STILL", with["motion"])
        assertEquals("HERE", with["cellSource"])
        val without = encoded(base)
        assertFalse(without.containsKey("wifi") || without.containsKey("motion") || without.containsKey("cellSource"))
        // Round trip.
        val req = EventsRequest(base.installId, listOf(base.copy(wifi = "NONE", motion = "MOVED", cellSource = "SPOT")))
        assertEquals(req, WireJson.decodeRequest(WireJson.encodeRequest(req)))
    }

    @Test
    fun pending_events_only_put_clues_on_unplug_and_battery_full() {
        val s = Stamp(1, ikeja, CellSource.HERE, WifiClue.DROPPED, MotionClue.STILL)
        val unplug = SensorOutbox.toPending(ev(1, EventType.UNPLUG), ikeja, "HERE", s)
        assertEquals("DROPPED", unplug.wifi)
        assertEquals("STILL", unplug.motion)
        val armed = SensorOutbox.toPending(ev(1, EventType.ARMED), ikeja, "HERE", s)
        assertNull(armed.wifi)
        assertNull(armed.motion)
        assertEquals("HERE", armed.cellSource)
        val report = SensorOutbox.toPending(ev(1, EventType.REPORT), ikeja, "SPOT", s)
        assertEquals("SPOT", report.cellSource)
        assertNull(report.wifi)
    }

    @Test
    fun delete_clears_the_side_table_and_the_session() {
        rec.onEvent(ev(1, EventType.ARMED))
        probes.fixes[0](Fix(6.60487, 3.35011, 25f, false))
        rec.clearAll()
        assertTrue(store.all().isEmpty())
        assertNull(store.getState("session_cell"))
    }

    @Test
    fun ack_prunes_stamps() {
        settings.location = false
        rec.onEvent(ev(1, EventType.ARMED))
        rec.onEvent(ev(2, EventType.ARMED))
        val sensor = FixedSensor(listOf(ev(1, EventType.ARMED), ev(2, EventType.ARMED)))
        SensorOutbox(sensor, rec) { home }.ack(1)
        assertEquals(listOf(2L), store.all().map { it.seq })
        assertEquals(1L, sensor.acked)
    }

    @Test
    fun recovered_after_process_death_starts_a_new_session() {
        rec.onEvent(ev(1, EventType.ARMED))
        probes.fixes[0](Fix(6.60487, 3.35011, 25f, false))
        rec.onEvent(ev(2, EventType.DISARMED))
        rec.onEvent(ev(3, EventType.ARMED))
        assertEquals(2, probes.fixes.size)
        // Until the new fix lands, the session has no cell of its own.
        assertEquals(home, stamp(3).cell)
    }

    /** A sensor that only serves fixed pending events. */
    private class FixedSensor(private val events: List<SensorEvent>) : app.outage.sensor.SensorController by DefaultSensorController(MemoryEventStore(), FakeClock(), FakePlatform()) {
        var acked = 0L
        override fun getPendingEvents(limit: Int): List<SensorEvent> = events.filter { it.seq > acked }.take(limit)
        override fun ackEvents(upToSeq: Long) { acked = upToSeq }
    }
}
