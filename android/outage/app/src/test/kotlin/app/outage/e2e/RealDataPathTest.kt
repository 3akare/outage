package app.outage.e2e

import app.outage.log.AreaOutageSync
import app.outage.log.LogInput
import app.outage.map.AreaMap
import app.outage.map.AreaMapParser
import app.outage.map.AreaMapSources
import app.outage.map.CellState
import app.outage.map.CellStates
import app.outage.map.HexGeoJson
import app.outage.map.MapCache
import app.outage.map.MapResult
import app.outage.map.NetAreaMapSource
import app.outage.net.EventStatus
import app.outage.net.EventsRequest
import app.outage.net.FollowJson
import app.outage.net.FollowPrefs
import app.outage.net.HttpPost
import app.outage.net.IngestApi
import app.outage.net.PushKind
import app.outage.net.TransportResult
import app.outage.net.WireEvent
import app.outage.onboarding.MiniJson
import app.outage.places.Places
import app.outage.shell.AreaStatus
import app.outage.shell.AreaStatusSync
import app.outage.shell.Connectivity
import app.outage.shell.NoStatusSources
import app.outage.shell.StatusLevel
import app.outage.shell.StatusSources
import app.outage.shell.HomeUiState
import app.outage.ui.HomeViewModel
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The real-data path of the app, fed with what the real Worker answered. The files in `core/shared/fixtures/e2e/` are
 * recorded by `web/test/e2e-real-data.test.ts` (many fake phones in five Lagos wards, outages and restorations, through
 * the same API the app uses; see docs/e2e-real-data.md). Every test here uses the app's own parser, repository, status
 * sync, ViewModel and map colouring. If the real-data path breaks, these fail. Nothing here reads `lagos-states.json`.
 */
class RealDataPathTest {
    private val dir = File("../../../core/shared/fixtures/e2e")
    private fun fixture(name: String) = File(dir, name).readText()
    private val places: Places by lazy { Places.parse(File("../../../core/shared/fixtures/places/lagos-places.json").readText()) }
    private fun anchor(ward: String) = places.ward(ward)!!.anchor

    // The five wards of the recording (same as web/test/e2e-real-data.test.ts).
    private val opebi = anchor("ikeja-opebi") // out, still out
    private val adeniran = anchor("surulere-adeniran-ogunsanya") // out, then back
    private val apapa = anchor("apapa-apapa") // watched, power never cut
    private val papaAjao = anchor("mushin-papa-ajao") // one phone of six lost power
    private val apelehin = anchor("shomolu-apelehin") // two phones: under the floor
    private val alausa = anchor("ikeja-alausa") // no phone

    private val mapText by lazy { fixture("map.json") }
    private val map: AreaMap by lazy { AreaMapParser.parse(mapText) }

    // ---- the Map tab ----

    @Test fun theRealMapParsesAndEveryCellShowsTheStateTheWorkerGave() {
        assertEquals("lagos", map.city)
        assertFalse(map.simulated)
        assertTrue(map.cells.size > 100)
        assertEquals(CellState.CONFIRMED, map.cell(opebi)!!.state)
        assertEquals(CellState.RESTORED, map.cell(adeniran)!!.state)
        assertEquals(CellState.NORMAL, map.cell(apapa)!!.state)
        assertEquals(CellState.NO_DATA, map.cell(apelehin)!!.state)
        assertEquals(CellState.NO_DATA, map.cell(alausa)!!.state)
        // Areas are the 20 local governments, with the LGA slug the bundled places use.
        assertEquals(20, map.areas.size)
        assertEquals(places.lgas.map { it.slug }.toSet(), map.areas.map { it.slug }.toSet())
        assertEquals("ikeja", map.cell(opebi)!!.areaSlug)
        assertEquals("surulere", map.cell(adeniran)!!.areaSlug)
        for (c in map.cells) assertEquals(6, c.ring.size)
    }

    @Test fun everyMapCellIsALandCellOfTheBundledPlacesAndTheSpotPickerCellsAreOnTheMap() {
        for (c in map.cells) assertTrue(c.id, places.isLandCell(c.id))
        for (anchorCell in listOf(opebi, adeniran, apapa, papaAjao, apelehin, alausa)) assertNotNull(anchorCell, map.cell(anchorCell))
        // Every ward of the five local governments in the recording has its own cells on the map.
        for (w in places.wards.filter { it.lgaSlug in setOf("ikeja", "surulere", "apapa", "mushin", "shomolu") }) {
            for (c in w.cells) assertNotNull("${w.slug} $c", map.cell(c))
        }
    }

    @Test fun noDataCellsCarryNoTimesAndNoHistoryAndOneWardCanBeOutWhileTheNextIsOn() {
        val none = map.cell(alausa)!!
        assertNull(none.sinceMs)
        assertNull(none.restoredMs)
        assertTrue(none.history.isEmpty())
        val out = map.cell(opebi)!!
        assertNotNull(out.sinceMs)
        assertEquals(1, out.history.size)
        assertNull(out.history.single().endMs)
        val back = map.cell(adeniran)!!
        assertNotNull(back.restoredMs)
        assertTrue(back.history.all { it.endMs != null })
    }

    @Test fun mapColouringDrawsRealStatesAndRestoredFadesToNormalAfterADay() {
        val now = map.generatedMs
        val drawn = CellStates.drawn(map, now)
        assertEquals(map.cells.size, drawn.size)
        assertEquals(CellState.CONFIRMED, drawn[opebi])
        assertEquals(CellState.RESTORED, drawn[adeniran])
        assertEquals(CellState.NORMAL, drawn[apapa])
        assertEquals(CellState.NO_DATA, drawn[alausa])
        // The GeoJSON the map layers colour from carries the same states and flags the user's spot.
        val features = features(HexGeoJson.cells(map.cells, drawn, spotId = opebi))
        assertEquals("CONFIRMED", features.getValue(opebi)["state"])
        assertEquals(true, features.getValue(opebi)["spot"])
        assertEquals("RESTORED", features.getValue(adeniran)["state"])
        assertEquals("NORMAL", features.getValue(apapa)["state"])
        assertEquals("NO_DATA", features.getValue(apelehin)["state"])
        assertEquals(false, features.getValue(adeniran)["spot"])
        // 25 hours after the recording the restored cell is plain "on" again.
        val later = CellStates.drawn(map, map.cell(adeniran)!!.restoredMs!! + 25L * 3_600_000)
        assertEquals(CellState.NORMAL, later[adeniran])
        assertEquals(CellState.CONFIRMED, later[opebi])
    }

    @Test fun realModeNeverTouchesTheDemoFixture() = runBlocking {
        val cache = MemoryCache()
        val source = AreaMapSources.choose("https://worker.test", cache, demoData = { throw AssertionError("real mode read the demo data") }) { mapText }
        val r = source.load("lagos", map.generatedMs) as MapResult.Loaded
        assertFalse(r.load.map.simulated)
        assertTrue(r.load.map.cells.none { it.id.startsWith("sim-") })
        assertEquals(CellState.CONFIRMED, r.load.map.cell(opebi)!!.state)
        assertNotNull(cache.stored)
    }

    @Test fun anEmptyOrFailedAnswerShowsTheCacheOrNothingNeverMadeUpData() = runBlocking {
        val cache = MemoryCache()
        val url = mutableListOf<String>()
        // Nothing cached: network down, the 503 body the Worker sends, an HTML error page, and a map with no cells.
        for (body in listOf(null, """{"error":"unavailable"}""", "<html>Bad gateway</html>", "", "{}")) {
            val r = NetAreaMapSource("https://worker.test", cache) { u -> url += u; body }.load("lagos", 5L)
            assertEquals(body ?: "null", MapResult.Empty, r)
        }
        assertNull(cache.stored)
        assertTrue(url.all { it == "https://worker.test/api/map.json?city=lagos" })
        // A good answer is cached; later failures show it as an old copy, still with the real states.
        NetAreaMapSource("https://worker.test", cache) { mapText }.load("lagos", 100L)
        val down = NetAreaMapSource("https://worker.test", cache) { """{"error":"unavailable"}""" }.load("lagos", 900L) as MapResult.Loaded
        assertTrue(down.load.fromCache)
        assertEquals(100L, down.load.fetchedMs)
        assertEquals(CellState.CONFIRMED, down.load.map.cell(opebi)!!.state)
        // A map with zero cells is still a real map: the screen then shows Lagos with every block as no data.
        val emptyMap = """{"city":"lagos","generatedMs":7,"simulated":false,"areas":[],"cells":[]}"""
        val none = NetAreaMapSource("https://worker.test", MemoryCache()) { emptyMap }.load("lagos", 8L) as MapResult.Loaded
        assertTrue(none.load.map.cells.isEmpty())
    }

    // ---- the Now tab ----

    @Test fun theSpotStateComesFromTheWorkersCellAnswerForEachOutcome() {
        val cases = listOf(
            "cell-confirmed.json" to opebi to StatusLevel.CONFIRMED,
            "cell-restored.json" to adeniran to StatusLevel.RESTORED,
            "cell-normal.json" to apapa to StatusLevel.NORMAL,
        )
        for ((fileAndCell, level) in cases) {
            val (file, cell) = fileAndCell
            val h = Harness(cell) { fixture(file) }
            assertTrue(file, h.sync.refresh())
            assertEquals(file, level, h.saved?.level)
            assertEquals("https://worker.test/api/v1/public/cell/$cell/outages?days=1", h.urls.single())
        }
    }

    @Test fun aCellWithNoPublicStateClearsTheSavedStateAndAFailedCallKeepsIt() {
        var body: String? = fixture("cell-confirmed.json")
        val h = Harness(opebi) { body }
        assertTrue(h.sync.refresh())
        assertEquals(StatusLevel.CONFIRMED, h.saved?.level)
        // Failed calls (no network, the 503 body, an error page) keep what was saved.
        for (bad in listOf(null, """{"error":"unavailable"}""", "<html></html>")) {
            h.now += 31_000
            body = bad
            assertFalse(h.sync.refresh())
            assertEquals(StatusLevel.CONFIRMED, h.saved?.level)
        }
        // Fewer than three phones: the Worker says no state, so the saved word goes.
        h.now += 31_000
        body = fixture("cell-no-data.json")
        assertTrue(h.sync.refresh())
        assertNull(h.saved)
    }

    @Test fun theSyncAsksAtMostOnceEvery30SecondsAndOnlyForARealCell() {
        val h = Harness(opebi) { fixture("cell-normal.json") }
        assertTrue(h.sync.refresh())
        assertFalse(h.sync.refresh())
        h.now += 29_000
        assertFalse(h.sync.refresh())
        h.now += 2_000
        assertTrue(h.sync.refresh())
        assertEquals(2, h.urls.size)
        h.sync.reset()
        assertTrue(h.sync.refresh())
        // No spot, or a spot that is not a cell: nothing is asked.
        assertFalse(Harness(null) { fixture("cell-normal.json") }.also { it.sync.refresh() }.urls.isNotEmpty())
        assertFalse(Harness("sim-$opebi") { fixture("cell-normal.json") }.also { it.sync.refresh() }.urls.isNotEmpty())
    }

    @Test fun nowShowsTheWorkersAnswerThroughTheViewModelsLoadAndFollowsItWhenItChanges() = runBlocking {
        var body = fixture("cell-confirmed.json")
        val h = Harness(opebi) { body }
        val sources = object : StatusSources by NoStatusSources {
            override fun areaStatus(): AreaStatus? = h.saved
            override fun refreshArea(): Boolean = h.sync.refresh()
        }
        val shown = mutableListOf<HomeUiState>()
        // First the saved state (nothing yet), then the Worker's answer.
        HomeViewModel.load(sources, { true }, { h.now }) { shown += it }
        assertEquals(2, shown.size)
        assertNull(shown[0].area)
        assertEquals(StatusLevel.CONFIRMED, shown[1].area?.level)
        assertEquals(0, shown[1].ageMinutes)
        assertFalse(shown[1].simulated)
        assertFalse(shown[1].offline)
        // Power comes back: the next refresh after the throttle shows "back".
        body = fixture("cell-restored.json")
        h.now += 120_000
        shown.clear()
        HomeViewModel.load(sources, { true }, { h.now }) { shown += it }
        assertEquals(StatusLevel.CONFIRMED, shown.first().area?.level)
        assertEquals(StatusLevel.RESTORED, shown.last().area?.level)
        // Offline three hours later: the last state stays, with its age and the offline flag.
        body = ""
        h.now += 3 * 3_600_000
        shown.clear()
        HomeViewModel.load(sources, { false }, { h.now }) { shown += it }
        assertEquals(StatusLevel.RESTORED, shown.last().area?.level)
        assertTrue(shown.last().offline)
        assertEquals(180, shown.last().ageMinutes)
    }

    @Test fun theWorkersNamesMatchTheNamesTheAppStores() {
        val ward = places.ward("ikeja-opebi")!!
        val a = MiniJson.parse(fixture("area-opebi.json")) as Map<*, *>
        assertEquals(places.areaName(ward), a["name"])
        assertEquals(ward.slug, a["slug"])
        assertEquals("CONFIRMED", a["state"])
        val l = MiniJson.parse(fixture("area-ikeja.json")) as Map<*, *>
        assertEquals(places.lga("ikeja")!!.name, l["name"])
        assertEquals(places.lga("ikeja")!!.slug, l["slug"])
    }

    // ---- History ----

    @Test fun historyReadsTheWorkersOutagesForTheSpotsCell() {
        val open = AreaOutageSync.parse(fixture("cell-confirmed.json"))!!
        assertEquals(1, open.size)
        assertNull(open.single().endMs)
        assertEquals("CONFIRMED", open.single().level)
        val closed = AreaOutageSync.parse(fixture("cell-restored.json"))!!
        assertEquals(1, closed.size)
        assertNotNull(closed.single().endMs)
        assertTrue(closed.single().endMs!! > closed.single().startMs)
        assertEquals(emptyList<LogInput.AreaOutage>(), AreaOutageSync.parse(fixture("cell-normal.json")))
        assertEquals(emptyList<LogInput.AreaOutage>(), AreaOutageSync.parse(fixture("cell-no-data.json")))
        assertNull(AreaOutageSync.parse("""{"error":"unavailable"}"""))
    }

    // ---- reports and Follow ----

    @Test fun registerAndEventResponsesFromTheWorkerAreUnderstood() {
        val id = "jr3udn3q25gv7rdjrjoywfybhm"
        val reg = IngestApi("https://worker.test", fixedReply(200, fixture("register-response.json"))).register()
        assertEquals(id, reg!!.installId)
        val ev = WireEvent(id, 1, "ARMED", 1_800_000, opebi, "HIGH")
        val result = IngestApi("https://worker.test", fixedReply(200, fixture("events-response.json"))).post(EventsRequest(id, listOf(ev)), reg.token)
        val ok = result as TransportResult.Ok
        assertEquals(EventStatus.ACCEPTED, ok.response.results.single().status)
        assertEquals(1L, ok.response.results.single().seq)
    }

    @Test fun theFollowBodyTheAppBuildsIsTheOneTheWorkerAccepted() {
        val recorded = MiniJson.parse(fixture("follow-request.json")) as Map<*, *>
        val prefs = FollowPrefs(opebi, setOf(PushKind.RESTORED, PushKind.CONFIRMED), quiet = null)
        val mine = MiniJson.parse(
            FollowJson.follow(recorded["installId"] as String, recorded["fcmToken"] as String, prefs, tzOffsetMin = 60)!!,
        ) as Map<*, *>
        assertEquals(recorded, mine)
    }

    // ---- helpers ----

    private fun fixedReply(code: Int, body: String) = HttpPost { _, _, _ -> code to body }

    private class MemoryCache : MapCache {
        var stored: Pair<String, Long>? = null
        override fun read() = stored
        override fun write(json: String, fetchedMs: Long) { stored = json to fetchedMs }
        override fun clear() { stored = null }
    }

    /** The status sync wired to an in-memory saved state, like [app.outage.shell.PrefsAreaCache]. */
    private class Harness(cell: String?, reply: () -> String?) {
        var now = 1_000_000L
        var saved: AreaStatus? = null
        val urls = mutableListOf<String>()
        val sync = AreaStatusSync(
            "https://worker.test/", cell = { cell }, save = { saved = it }, clear = { saved = null },
            fetch = { u -> urls += u; reply() }, clock = { now },
        )
    }

    /** Features of a GeoJSON text by id, with their properties. */
    private fun features(geoJson: String): Map<String, Map<*, *>> {
        val root = MiniJson.parse(geoJson) as Map<*, *>
        return (root["features"] as List<*>).associate { f ->
            val props = (f as Map<*, *>)["properties"] as Map<*, *>
            props["id"] as String to props
        }
    }
}
