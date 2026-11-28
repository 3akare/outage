package app.outage.shell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** material-redesign MD3 and MD4 (ADR 0050, ADR 0054). Reads the Compose sources, like the string-pack test, so it needs no device. */
class MaterialShellTest {
    private fun ui(name: String) = Res.kotlinDir("ui/$name").readText()

    @Test
    fun MD3_dock_is_now_map_history_settings_and_the_app_opens_on_now() {
        val shell = ui("Shell.kt")
        val order = Regex("""Tab\(Route\.(\w+),""").findAll(shell).map { it.groupValues[1] }.toList()
        // Status first (ADR 0054): Now (the Home route) leads, the map is one tap away.
        assertEquals(listOf("Home", "Map", "History", "Settings"), order)
        // The router starts on Now (Route.Home) after first run (Routes.start).
        assertEquals(Route.Home, Routes.start(onboardingNeeded = false, link = null).current)
    }

    @Test
    fun MD4_first_run_asks_only_notifications_and_picks_the_area_by_lga_and_ward() {
        val firstRun = ui("CommonScreens.kt").substringAfter("fun FirstRunScreen(")
        val asked = Regex("""Manifest\.permission\.(\w+)""").findAll(firstRun).map { it.groupValues[1] }.toSet()
        assertEquals(setOf("POST_NOTIFICATIONS"), asked)
        // ADR 0056: the spot comes from the LGA and ward picker, never from a position.
        assertTrue(firstRun.contains("PlacePicker("))
        // "Not now" exists, so the area question never blocks the first look.
        assertTrue(firstRun.contains("R.string.first_run_not_now"))
        // ADR 0063: location is asked only behind the "Where I charge" card, never cold, and only fine plus coarse.
        assertTrue(firstRun.contains("ChargePlaceOptIn"))
        val cardAsks = Regex("""Manifest\.permission\.(\w+)""").findAll(ui("ChargePlaceScreens.kt")).map { it.groupValues[1] }.toSet()
        assertEquals(setOf("ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION"), cardAsks)
    }

    @Test
    fun MD4_location_is_read_only_by_the_charging_cell_reader() {
        val manifest = java.io.File("src/main/AndroidManifest.xml").readText()
        assertFalse(manifest.contains("ACCESS_BACKGROUND_LOCATION"))
        // ADR 0063: only here/ talks to LocationManager or the accelerometer; the sensor package stays free of place.
        val files = Res.kotlinDir("").walkTopDown().filter { it.extension == "kt" }.toList()
        for (bad in listOf("LocationManager", "getLastKnownLocation", "TYPE_ACCELEROMETER")) {
            val users = files.filter { it.readText().contains(bad) }.map { it.parentFile.name + "/" + it.name }
            assertTrue("$bad used outside here/: $users", users.all { it.startsWith("here/") })
        }
        // No Play services location (no new dependency, ADR 0012), and nothing about location in the sensor package.
        assertTrue(files.none { it.readText().contains("FusedLocation") })
        assertTrue(files.filter { it.parentFile.name == "sensor" }.none { it.readText().contains("LocationManager") })
        // The spot is saved as the cell and "Ward, LGA" only: no postcode reaches the store.
        val app = Res.kotlinDir("OutageApp.kt").readText().substringAfter("private fun saveSpot(").substringBefore("\n    }\n")
        assertTrue(app.contains("flow.changeSpot(pick.cell, pick.areaName, null)"))
    }
}
