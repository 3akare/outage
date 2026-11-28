package app.outage.ui

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Map tab keeps its view across tab switches and flies from all of Lagos to the spot once per spot. */
class MapSessionTest {
    @After fun reset() = MapSession.clear()

    @Test fun first_visit_plays_the_opening_flight() {
        assertTrue(MapSession.playIntro("6.5,3.3"))
    }

    @Test fun coming_back_keeps_the_camera_and_does_not_fly_again() {
        MapSession.introFor = "6.5,3.3"
        MapSession.camera = SavedCamera(6.6, 3.35, 15.0, 0.0)
        assertFalse(MapSession.playIntro("6.5,3.3"))
    }

    @Test fun a_new_spot_flies_again() {
        MapSession.introFor = "6.5,3.3"
        MapSession.camera = SavedCamera(6.6, 3.35, 15.0, 0.0)
        assertTrue(MapSession.playIntro("6.45,3.6"))
    }

    @Test fun delete_my_data_forgets_the_view() {
        MapSession.camera = SavedCamera(6.6, 3.35, 15.0, 0.0)
        MapSession.introFor = "none"
        MapSession.clear()
        assertNull(MapSession.camera)
        assertNull(MapSession.result)
        assertTrue(MapSession.playIntro("none"))
    }
}
