package app.outage.here

import app.outage.sensor.EventType
import app.outage.sensor.SensorEvent
import app.outage.sensor.Source

/** One position from the platform. Used for one cell lookup, then dropped: never stored or logged. */
data class Fix(val lat: Double, val lng: Double, val accuracyM: Float?, val mock: Boolean)

/** Which fixes are good enough to pick a block (ADR 0063). */
object FixPolicy {
    /** About two hexagon widths. An approximate (coarse) fix on Android 12+ is often wider, and is then not used. */
    const val MAX_ACCURACY_M = 1_500f

    fun usable(fix: Fix): Boolean =
        !fix.mock && fix.accuracyM != null && fix.accuracyM > 0f && fix.accuracyM <= MAX_ACCURACY_M &&
            fix.lat in -90.0..90.0 && fix.lng in -180.0..180.0
}

/** The Wi-Fi changes the network callback saw lately; [connectedBefore] is the state before the first change. */
data class WifiHistory(val connectedBefore: Boolean, val changes: List<WifiChange>)

/** The Android side the recorder uses. Fakes in JVM tests. */
interface HereProbes {
    /** Asks for one position. Calls back exactly once, on any thread: a fix, or null (no permission, off, no answer). */
    fun requestFix(onResult: (Fix?) -> Unit)
    /** The recent Wi-Fi changes, or null when nothing is watching Wi-Fi (then there is no Wi-Fi clue). */
    fun wifi(): WifiHistory?
    /** Starts a short accelerometer sample and calls back once. False when the phone has no accelerometer. */
    fun startMotion(onResult: (MotionClue?) -> Unit): Boolean
    /** Runs [block] once after [delayMs], off the caller's thread. */
    fun schedule(delayMs: Long, block: () -> Unit)
}

/** The person's choices. [locationOn] is true only when they opted in and a location permission is granted. */
interface HereSettings {
    fun locationOn(): Boolean
    fun cluesOn(): Boolean
}

/** What the upload layer reads for each event (see [app.outage.net.SensorOutbox]). */
interface StampSource {
    /** The stamps of these events, after settling anything whose answer is now known. */
    fun stamps(seqs: List<Long>): Map<Long, Stamp>
    fun nowMs(): Long
    fun bootCount(): Int
    fun cluesOn(): Boolean
    /** The events up to [upToSeq] are on the server: their stamps can go. */
    fun ack(upToSeq: Long)
}

/** No side table: every event goes out at once with the home spot and no clues (tests, and the pre-ADR 0063 behaviour). */
object NoStamps : StampSource {
    override fun stamps(seqs: List<Long>): Map<Long, Stamp> = emptyMap()
    override fun nowMs(): Long = 0
    override fun bootCount(): Int = 0
    override fun cluesOn(): Boolean = false
    override fun ack(upToSeq: Long) {}
}

/**
 * Fixes the cell and the clues of every sensor event when it is recorded (ADR 0063). It listens to the sensor like the
 * Power Log does, so the sensor package stays free of place.
 *
 * - **Charging session.** An ARMED or REPLUG that follows anything but ARMED or REPLUG starts a charging session: the
 *   phone was just plugged in (or power came back). Only then is the position read, once. The cell it falls in is kept
 *   for the session (never the coordinates) and stamped on the session's events: ARMED, heartbeats, UNPLUG,
 *   BATTERY_FULL, REPLUG, and a REPORT or DISARMED in between. No fix, a fix outside Lagos land, or no permission: the
 *   home spot, marked SPOT.
 * - **Clues.** A receiver UNPLUG (or BATTERY_FULL) starts the Wi-Fi and movement clues, if the person left them on.
 * - **Hold.** An event whose cell or clues are still coming is held from upload until they settle, at most [HOLD_MS].
 *   If the process dies first it goes out with what it has.
 * - A LABEL takes the cell of the UNPLUG it answers.
 */
class HereRecorder(
    private val store: HereStore,
    private val clock: () -> Long,
    private val boot: () -> Int,
    private val spot: () -> String?,
    private val settings: HereSettings,
    private val probes: HereProbes,
    private val locator: () -> CellLocator?,
) : StampSource {
    /** Called (outside the lock) whenever a held event may now be ready, so the uploader runs again. */
    @Volatile var onSettled: () -> Unit = {}

    fun onEvent(e: SensorEvent) {
        val now = clock()
        val bootNow = boot()
        var askFix = false
        var askMotion = false
        var wifiWaits = false
        val stamp: Stamp
        synchronized(this) {
            val last = store.getState(KEY_LAST)
            val armedType = e.type == EventType.ARMED || e.type == EventType.REPLUG
            val sessionStart = armedType && last != EventType.ARMED.name && last != EventType.REPLUG.name
            if (e.type in STATE_TYPES) store.putState(KEY_LAST, e.type.name)
            if (sessionStart) {
                store.putState(KEY_SESSION, e.seq.toString())
                store.putState(KEY_SESSION_CELL, null)
                store.putState(KEY_FIX_UNTIL, null)
                if (settings.locationOn()) {
                    askFix = true
                    store.putState(KEY_FIX_UNTIL, "$bootNow:${now + FIX_WAIT_MS}")
                }
            }
            val session = store.getState(KEY_SESSION)?.toLongOrNull() ?: 0L
            var waiting = 0
            if (fixPending(now, bootNow)) waiting = waiting or Stamp.FIX

            val sessionCell = store.getState(KEY_SESSION_CELL)
            val (cell, source) = when {
                e.type == EventType.LABEL && e.refSeq != null ->
                    store.get(listOf(e.refSeq)).values.firstOrNull()?.let { it.cell to it.source } ?: (spot() to CellSource.SPOT)
                sessionCell != null -> sessionCell to CellSource.HERE
                else -> spot() to CellSource.SPOT
            }
            if (e.type == EventType.LABEL) waiting = 0

            var wifi: WifiClue? = null
            val clueEvent = (e.type == EventType.UNPLUG || e.type == EventType.BATTERY_FULL) && e.source == Source.RECEIVER
            if (clueEvent && settings.cluesOn()) {
                val h = probes.wifi()
                if (h != null) {
                    wifi = WifiClassifier.classify(h.connectedBefore, h.changes, e.recordedElapsedMs, now)
                    if (wifi == null) { waiting = waiting or Stamp.WIFI; wifiWaits = true }
                }
                if (e.type == EventType.UNPLUG) { waiting = waiting or Stamp.MOTION; askMotion = true }
            }
            stamp = Stamp(
                seq = e.seq, cell = cell, source = if (cell == null) null else source, wifi = wifi, motion = null,
                waiting = waiting, holdUntilMs = e.recordedElapsedMs.coerceAtMost(now) + HOLD_MS, boot = bootNow, session = session,
            )
            store.put(stamp)
        }
        if (askMotion) {
            val started = runCatching { probes.startMotion { clue -> onMotion(e.seq, clue) } }.getOrDefault(false)
            if (!started) onMotion(e.seq, null)
        }
        if (askFix) {
            val session = e.seq
            runCatching { probes.requestFix { fix -> onFix(session, fix) } }.onFailure { onFix(session, null) }
        }
        if (stamp.waiting != 0 || wifiWaits) {
            // Wake once the hold ends, so the event goes out even if an answer never comes.
            probes.schedule((stamp.holdUntilMs - now).coerceAtLeast(0) + 1) { settleDue(); onSettled() }
        }
    }

    /** The network callback saw a change: a waiting Wi-Fi clue may be decided now. */
    fun onWifiChanged() {
        if (settleDue()) onSettled()
    }

    /** Turning "Where I charge" off forgets the session's cell at once; later events use the home spot. */
    @Synchronized
    fun forgetSession() {
        store.putState(KEY_SESSION_CELL, null)
        store.putState(KEY_FIX_UNTIL, null)
    }

    /** Delete-my-data. */
    @Synchronized
    fun clearAll() = store.clearAll()

    internal fun onFix(session: Long, fix: Fix?) {
        val cell = fix?.takeIf(FixPolicy::usable)?.let { f -> runCatching { locator()?.cellAt(f.lat, f.lng) }.getOrNull() }
        synchronized(this) {
            if (store.getState(KEY_SESSION)?.toLongOrNull() == session) {
                store.putState(KEY_SESSION_CELL, cell)
                store.putState(KEY_FIX_UNTIL, null)
            }
            for (s in store.waiting()) {
                if (s.session != session || s.waiting and Stamp.FIX == 0) continue
                store.put(
                    if (cell != null) s.copy(cell = cell, source = CellSource.HERE, waiting = s.waiting and Stamp.FIX.inv())
                    else s.copy(waiting = s.waiting and Stamp.FIX.inv()),
                )
            }
        }
        onSettled()
    }

    internal fun onMotion(seq: Long, clue: MotionClue?) {
        synchronized(this) {
            val s = store.get(listOf(seq))[seq] ?: return
            store.put(s.copy(motion = clue ?: s.motion, waiting = s.waiting and Stamp.MOTION.inv()))
        }
        onSettled()
    }

    /** Decides waiting Wi-Fi clues whose answer is known by now. True when something changed. */
    fun settleDue(): Boolean {
        val now = clock()
        var changed = false
        synchronized(this) {
            val waitingWifi = store.waiting().filter { it.waiting and Stamp.WIFI != 0 }
            if (waitingWifi.isEmpty()) return false
            val h = probes.wifi()
            for (s in waitingWifi) {
                val unplugAt = s.holdUntilMs - HOLD_MS
                val clue = if (h == null) null else WifiClassifier.classify(h.connectedBefore, h.changes, unplugAt, now)
                if (clue != null || h == null) {
                    store.put(s.copy(wifi = clue, waiting = s.waiting and Stamp.WIFI.inv()))
                    changed = true
                }
            }
        }
        return changed
    }

    private fun fixPending(now: Long, bootNow: Int): Boolean {
        val v = store.getState(KEY_FIX_UNTIL) ?: return false
        val b = v.substringBefore(':').toIntOrNull()
        val until = v.substringAfter(':').toLongOrNull() ?: return false
        return b == bootNow && now < until
    }

    // ---- StampSource ----

    override fun stamps(seqs: List<Long>): Map<Long, Stamp> {
        settleDue()
        return synchronized(this) { store.get(seqs) }
    }

    override fun nowMs(): Long = clock()
    override fun bootCount(): Int = boot()
    override fun cluesOn(): Boolean = settings.cluesOn()
    override fun ack(upToSeq: Long) = synchronized(this) { store.prune(upToSeq) }

    companion object {
        /** The longest an event is held for its cell or clues: alerts stay snappy. */
        const val HOLD_MS = 15_000L
        /** How long after plug-in the later events of the session also wait for the fix (it may still be coming). */
        const val FIX_WAIT_MS = 20_000L

        private const val KEY_LAST = "last_type"
        private const val KEY_SESSION = "session_seq"
        private const val KEY_SESSION_CELL = "session_cell"
        private const val KEY_FIX_UNTIL = "fix_until"
        private val STATE_TYPES = setOf(EventType.ARMED, EventType.REPLUG, EventType.UNPLUG, EventType.BATTERY_FULL, EventType.DISARMED)
    }
}
