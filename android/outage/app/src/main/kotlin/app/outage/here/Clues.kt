package app.outage.here

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * The two extra clues an unplug may carry (ADR 0063). Both are reduced on the phone to one word before anything is
 * stored; no raw Wi-Fi or motion data is kept. Pure, so JUnit drives them with synthetic inputs.
 */

/** Where the cell of an event came from: a fix taken this charging session, or the home spot. Wire names. */
enum class CellSource { HERE, SPOT }

/** Wire names for the Wi-Fi clue. */
enum class WifiClue { DROPPED, STAYED, NONE }

/** Wire names for the movement clue. */
enum class MotionClue { STILL, MOVED }

/** One Wi-Fi change seen by the network callback, on the elapsed-realtime clock. */
data class WifiChange(val atMs: Long, val connected: Boolean)

/**
 * Did the phone lose its Wi-Fi at the same moment it lost charging power? A router with no UPS dies with the grid, so
 * a drop right then is extra evidence of a real cut. The window is [-5 s, +15 s] around the unplug: the phone sees the
 * charger go first or the router first depending on capacitors, and a router takes a few seconds to be noticed gone.
 */
object WifiClassifier {
    const val BEFORE_MS = 5_000L
    const val AFTER_MS = 15_000L

    /**
     * [connectedBefore] is the Wi-Fi state before the first entry of [changes] (oldest first). Returns null while the
     * answer is not known yet: [nowMs] is before the end of the window and nothing has decided it. A drop decides at
     * once (DROPPED), so does no Wi-Fi at the unplug (NONE); STAYED needs the whole window.
     */
    fun classify(connectedBefore: Boolean, changes: List<WifiChange>, unplugMs: Long, nowMs: Long): WifiClue? {
        val from = unplugMs - BEFORE_MS
        val to = unplugMs + AFTER_MS
        // Each `connected = false` change is the loss of a connection (the callback records changes only).
        if (changes.any { !it.connected && it.atMs in from..minOf(to, nowMs) }) return WifiClue.DROPPED
        if (!stateAt(connectedBefore, changes, unplugMs)) return WifiClue.NONE
        return if (nowMs >= to) WifiClue.STAYED else null
    }

    private fun stateAt(before: Boolean, changes: List<WifiChange>, atMs: Long): Boolean =
        changes.lastOrNull { it.atMs <= atMs }?.connected ?: before
}

/**
 * Did the phone start moving right after it lost power? Unplug-and-pocket moves it; a cut while it lies on the table
 * does not. Input is accelerometer magnitudes (m/s2, gravity included) over about 12 s at `SENSOR_DELAY_NORMAL`
 * (about 5 per second). Gravity is removed as the median magnitude; what is left is how hard the phone was shaken.
 * A phone on a table shows a spread of a few hundredths; a hand lifting it shows well over 1 m/s2.
 */
object MotionClassifier {
    const val SAMPLE_MS = 12_000L
    /** The first second is skipped: pulling the cable out jolts a phone that then stays on the table. */
    const val SETTLE_MS = 1_000L
    const val MIN_SAMPLES = 10
    const val PEAK_MOVED = 1.5
    const val SPREAD_MOVED = 0.35

    /** STILL or MOVED from a full sample, or null with too few readings (no accelerometer, or it was cut short). */
    fun classify(magnitudes: List<Double>): MotionClue? {
        if (magnitudes.size < MIN_SAMPLES) return null
        val sorted = magnitudes.sorted()
        val g = sorted[sorted.size / 2]
        val dev = magnitudes.map { it - g }
        val peak = dev.maxOf { abs(it) }
        val spread = sqrt(dev.sumOf { it * it } / dev.size)
        return if (peak >= PEAK_MOVED || spread >= SPREAD_MOVED) MotionClue.MOVED else MotionClue.STILL
    }

    /** True once a sample is clearly movement, so the sensor can stop early and the unplug upload sooner. */
    fun clearlyMoved(magnitudes: List<Double>): Boolean =
        magnitudes.size >= MIN_SAMPLES && classify(magnitudes) == MotionClue.MOVED

    /** The magnitude of one accelerometer reading. */
    fun magnitude(x: Float, y: Float, z: Float): Double = sqrt((x * x + y * y + z * z).toDouble())
}
