package app.outage.here

import kotlin.math.sin
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** ADR 0063: the Wi-Fi timing table and the movement thresholds. */
class CluesTest {
    private val t = 100_000L

    private fun wifi(before: Boolean, vararg changes: Pair<Long, Boolean>, now: Long) =
        WifiClassifier.classify(before, changes.map { WifiChange(t + it.first, it.second) }, t, t + now)

    @Test
    fun wifi_timing_table() {
        // On Wi-Fi, lost inside [-5 s, +15 s]: DROPPED, decided as soon as it is seen.
        assertEquals(WifiClue.DROPPED, wifi(true, -5_000L to false, now = 0))
        assertEquals(WifiClue.DROPPED, wifi(true, -1_000L to false, now = 0))
        assertEquals(WifiClue.DROPPED, wifi(true, 3_000L to false, now = 3_000))
        assertEquals(WifiClue.DROPPED, wifi(true, 15_000L to false, now = 15_000))
        // Lost before the window, so off at the unplug: NONE.
        assertEquals(WifiClue.NONE, wifi(true, -6_000L to false, now = 0))
        // Never on Wi-Fi: NONE at once.
        assertEquals(WifiClue.NONE, wifi(false, now = 0))
        // Still on 15 s after: STAYED, not before.
        assertNull(wifi(true, now = 14_999))
        assertEquals(WifiClue.STAYED, wifi(true, now = 15_000))
        // Lost after the window: still STAYED.
        assertEquals(WifiClue.STAYED, wifi(true, 16_000L to false, now = 20_000))
        // A loss later in the window that has not happened yet is not seen early.
        assertNull(wifi(true, 10_000L to false, now = 5_000))
        // Came back on just before: on at the unplug, then stayed.
        assertEquals(WifiClue.STAYED, wifi(false, -10_000L to true, now = 15_000))
        // A blip inside the window still counts as a drop.
        assertEquals(WifiClue.DROPPED, wifi(true, 2_000L to false, 4_000L to true, now = 15_000))
    }

    private fun samples(n: Int, noise: Double, seed: Int = 1, extra: (Int) -> Double = { 0.0 }): List<Double> {
        val r = Random(seed)
        return List(n) { i -> 9.81 + (r.nextDouble() - 0.5) * 2 * noise + extra(i) }
    }

    @Test
    fun motion_on_a_table_is_still() {
        assertEquals(MotionClue.STILL, MotionClassifier.classify(samples(60, 0.05)))
        // A phone face-down on a vibrating fridge-top: a bit more noise, still STILL.
        assertEquals(MotionClue.STILL, MotionClassifier.classify(samples(60, 0.25)))
    }

    @Test
    fun motion_picked_up_and_pocketed_is_moved() {
        // Walking: a 2 Hz bounce of about 2 m/s2 at 5 samples a second.
        assertEquals(MotionClue.MOVED, MotionClassifier.classify(samples(60, 0.05) { i -> 2.0 * sin(i * 2.5) }))
        // One lift: a single spike over the peak threshold.
        assertEquals(MotionClue.MOVED, MotionClassifier.classify(samples(60, 0.05) { i -> if (i == 30) 3.0 else 0.0 }))
        assertTrue(MotionClassifier.clearlyMoved(samples(12, 0.05) { i -> if (i == 11) 4.0 else 0.0 }))
        assertFalse(MotionClassifier.clearlyMoved(samples(12, 0.05)))
    }

    @Test
    fun motion_with_too_few_readings_is_unknown() {
        assertNull(MotionClassifier.classify(samples(MotionClassifier.MIN_SAMPLES - 1, 0.05)))
        assertNull(MotionClassifier.classify(emptyList()))
        assertEquals(9.81, MotionClassifier.magnitude(0f, 0f, 9.81f), 1e-5)
    }

    @Test
    fun the_sample_fits_inside_the_hold() {
        assertTrue(MotionClassifier.SETTLE_MS + MotionClassifier.SAMPLE_MS < HereRecorder.HOLD_MS)
        assertEquals(HereRecorder.HOLD_MS, WifiClassifier.AFTER_MS)
    }

    @Test
    fun fix_policy_rejects_mock_and_rough_fixes() {
        assertTrue(FixPolicy.usable(Fix(6.6, 3.35, 30f, false)))
        assertTrue(FixPolicy.usable(Fix(6.6, 3.35, 1_500f, false)))
        assertFalse(FixPolicy.usable(Fix(6.6, 3.35, 1_600f, false)))
        assertFalse(FixPolicy.usable(Fix(6.6, 3.35, 30f, true)))
        assertFalse(FixPolicy.usable(Fix(6.6, 3.35, null, false)))
    }

    @Test
    fun settings_state_table() {
        assertEquals(WhereState.OFF, LocationAccess.state(false, LocationGrant.FINE, true, true))
        assertEquals(WhereState.ON, LocationAccess.state(true, LocationGrant.FINE, true, false))
        assertEquals(WhereState.APPROXIMATE, LocationAccess.state(true, LocationGrant.COARSE, true, false))
        assertEquals(WhereState.OFF, LocationAccess.state(true, LocationGrant.NONE, false, false))
        assertEquals(WhereState.OFF, LocationAccess.state(true, LocationGrant.NONE, true, true))
        assertEquals(WhereState.BLOCKED, LocationAccess.state(true, LocationGrant.NONE, true, false))
    }
}
