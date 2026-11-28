package app.outage.places

import app.outage.map.AreaMap
import app.outage.map.CellState
import app.outage.map.HexGeoJson
import app.outage.map.LagosFixtures
import app.outage.map.LatLng
import app.outage.map.MapCell
import app.outage.onboarding.MiniJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** ADR 0065: the saved places list, its stored form and the power each place shows. */
class MyPlacesTest {
    private val home = "88754e64dffffff"
    private val cells = listOf("88754e6499fffff", "88754e649bfffff", "88754e6491fffff", "88754e6493fffff", "88754e6495fffff")
    private var n = 0
    private val ids: () -> String = { "id" + (n++) }

    private fun add(list: List<SavedPlace>, label: PlaceLabel, cell: String, alerts: Boolean = true): PlaceEdit =
        MyPlaces.add(list, home, label, cell, " Opebi, Ikeja ", alerts, ids)

    private fun filled(k: Int): List<SavedPlace> =
        (0 until k).fold(emptyList()) { l, i -> (add(l, PlaceLabel.Preset(PlacePreset.entries[i % 4]), cells[i]) as PlaceEdit.Done).places }

    @Test fun addKeepsTheCellTheTrimmedNameAndTheLabel() {
        val r = add(emptyList(), PlaceLabel.Preset(PlacePreset.WORK), cells[0]) as PlaceEdit.Done
        assertEquals(1, r.places.size)
        assertEquals(PlacePreset.WORK, r.place.preset)
        assertNull(r.place.custom)
        assertEquals("Opebi, Ikeja", r.place.areaName)
        assertTrue(r.place.alerts)
        assertFalse("a followed place waits for the server", r.place.synced)
        val c = add(r.places, PlaceLabel.Custom("  Aunty   Bisi "), cells[1], alerts = false) as PlaceEdit.Done
        assertEquals("Aunty Bisi", c.place.custom)
        assertTrue("nothing to tell the server", c.place.synced)
    }

    @Test fun homePlusFourIsTheCap() {
        val four = filled(4)
        assertEquals(4, four.size)
        assertEquals(PlaceEdit.Full, add(four, PlaceLabel.Preset(PlacePreset.WORK), cells[4]))
        assertEquals(PlaceEdit.Full, MyPlaces.conflict(four, home, cells[4]))
        assertNull("moving a place is not adding one", MyPlaces.conflict(four, home, cells[4], exceptId = four[0].id))
    }

    @Test fun theSameBoxCannotBeSavedTwiceOrAsHome() {
        val one = filled(1)
        assertEquals(PlaceEdit.Duplicate(null), add(one, PlaceLabel.Custom("Gym"), home))
        assertEquals(PlaceEdit.Duplicate(one[0]), add(one, PlaceLabel.Custom("Gym"), cells[0]))
        assertEquals(PlaceEdit.BadCell, add(one, PlaceLabel.Custom("Gym"), "51.5,-0.1"))
    }

    @Test fun labelsAreCheckedAndCleaned() {
        assertEquals("Gym", PlaceLabels.clean(" Gym "))
        assertEquals("Mama's shop", PlaceLabels.clean("Mama's\tshop"))
        assertEquals("Ade", PlaceLabels.clean("A\u0000de​"))
        assertNull(PlaceLabels.clean("   "))
        assertNull(PlaceLabels.clean(""))
        assertEquals("x".repeat(24), PlaceLabels.clean("x".repeat(24)))
        assertNull(PlaceLabels.clean("x".repeat(25)))
        assertEquals(24, PlaceLabels.limitInput("y".repeat(40)).length)
        assertEquals("ab", PlaceLabels.limitInput("a\nb"))
        assertEquals(PlaceEdit.BadLabel, add(emptyList(), PlaceLabel.Custom(" "), cells[0]))
        assertEquals(PlaceEdit.BadLabel, add(emptyList(), PlaceLabel.Custom("z".repeat(30)), cells[0]))
    }

    @Test fun renameMoveAlertsAndRestore() {
        val l = filled(2)
        val renamed = MyPlaces.rename(l, l[0].id, PlaceLabel.Custom("Office")) as PlaceEdit.Done
        assertEquals("Office", renamed.place.custom)
        assertNull(renamed.place.preset)
        assertEquals(PlaceEdit.BadLabel, MyPlaces.rename(l, l[0].id, PlaceLabel.Custom("")))
        assertEquals(PlaceEdit.NotFound, MyPlaces.rename(l, "nope", PlaceLabel.Custom("x")))

        val synced = MyPlaces.markSynced(l, l[0].id, l[0].cell, true)
        assertTrue(synced[0].synced)
        val moved = MyPlaces.move(synced, home, l[0].id, cells[3], "Yaba, Lagos Mainland") as PlaceEdit.Done
        assertEquals(cells[3], moved.place.cell)
        assertFalse("its follow must move", moved.place.synced)
        assertEquals(PlaceEdit.Duplicate(l[1]), MyPlaces.move(l, home, l[0].id, l[1].cell, "x"))
        assertEquals(PlaceEdit.Duplicate(null), MyPlaces.move(l, home, l[0].id, home, "x"))

        val off = MyPlaces.setAlerts(l, l[0].id, false) as PlaceEdit.Done
        assertFalse(off.place.alerts)
        assertFalse(off.place.synced)

        val without = l.drop(1)
        assertEquals(l, MyPlaces.restore(without, home, l[0], 0))
        assertEquals("no double restore", l, MyPlaces.restore(l, home, l[0], 0))
        val four = filled(4)
        assertEquals("no restore past the cap", four, MyPlaces.restore(four, home, l[0].copy(id = "zz", cell = cells[4]), 0))
        assertEquals("not onto Home", without, MyPlaces.restore(without, home, l[0].copy(cell = home), 0))
    }

    @Test fun storedFormRoundTripsAndHoldsNoCoordinates() {
        val l = (add(filled(2), PlaceLabel.Custom("Bisi \"B\" \\ shop"), cells[2]) as PlaceEdit.Done).places
        val text = MyPlacesCodec.encode(l)
        assertEquals(l, MyPlacesCodec.decode(text))
        val keys = (MiniJson.parse(text) as List<*>).flatMap { (it as Map<*, *>).keys }.toSet()
        assertEquals(setOf("id", "preset", "custom", "cell", "area", "alerts", "synced"), keys)
    }

    @Test fun decodeToleratesBadData() {
        assertEquals(emptyList<SavedPlace>(), MyPlacesCodec.decode(null))
        assertEquals(emptyList<SavedPlace>(), MyPlacesCodec.decode("not json"))
        assertEquals(emptyList<SavedPlace>(), MyPlacesCodec.decode("{\"id\":\"a\"}"))
        val text = """[
            {"id":"good1","preset":"work","cell":"${cells[0]}","area":"A, B","alerts":true},
            {"id":"BAD ID","preset":"work","cell":"${cells[1]}"},
            {"id":"good2","preset":"spaceship","cell":"${cells[1]}"},
            {"id":"good3","custom":"   ","cell":"${cells[1]}"},
            {"id":"good4","custom":"Gym","cell":"not-a-cell"},
            {"id":"good5","custom":"Gym","cell":"${cells[0]}"},
            {"id":"good1","custom":"Gym","cell":"${cells[2]}"},
            42, null, "x",
            {"id":"good6","custom":"Gym","cell":"${cells[1]}","alerts":"yes"},
            {"id":"good7","preset":"shop","cell":"${cells[2]}"},
            {"id":"good8","preset":"school","cell":"${cells[3]}"},
            {"id":"good9","preset":"parents","cell":"${cells[4]}"}
        ]"""
        val l = MyPlacesCodec.decode(text)
        assertEquals(listOf("good1", "good6", "good7", "good8"), l.map { it.id })
        assertFalse("a bad flag is off", l[1].alerts)
        assertEquals(listOf(cells[0], cells[1]), MyPlacesCodec.decodeCells("${cells[0]}, nope,${cells[1]},${cells[0]}"))
    }

    @Test fun placeStatusesUseTheMapRuleAndSayNoDataHonestly() {
        val now = 1_700_000_000_000L
        val ring = listOf(LatLng(6.5, 3.3), LatLng(6.5, 3.31), LatLng(6.51, 3.31))
        fun c(id: String, s: CellState, since: Long? = null, restored: Long? = null) = MapCell(id, "ikeja", s, since, restored, emptyList(), ring)
        val map = AreaMap(
            "lagos", now, false, emptyList(),
            listOf(
                c(cells[0], CellState.CONFIRMED, since = now - 3_600_000),
                c(cells[1], CellState.RESTORED, restored = now - 25 * 3_600_000L),
                c(cells[2], CellState.RESTORED, restored = now - 3_600_000),
                c(cells[3], CellState.NO_DATA),
            ),
        )
        val s = PlaceStatuses.of(cells, map, now)
        assertEquals(PlaceStatus(CellState.CONFIRMED, now - 3_600_000, false), s[cells[0]])
        assertEquals("Back expires to On after a day, like the map", CellState.NORMAL, s[cells[1]]!!.state)
        assertNull(s[cells[1]]!!.sinceMs)
        assertEquals(PlaceStatus(CellState.RESTORED, now - 3_600_000, false), s[cells[2]])
        assertEquals(CellState.NO_DATA, s[cells[3]]!!.state)
        assertEquals("not on the map at all", CellState.NO_DATA, s[cells[4]]!!.state)
        assertTrue(PlaceStatuses.of(cells, null, now).values.all { it.state == CellState.NO_DATA })
    }

    @Test fun simulatedMapAnswersByTheRealCellAndSaysSo() {
        val demo = LagosFixtures.demo()
        val cell = LagosFixtures.states.entries.first { it.value == CellState.CONFIRMED }.key
        val s = PlaceStatuses.of(listOf(cell), demo, demo.generatedMs)[cell]!!
        assertEquals(CellState.CONFIRMED, s.state)
        assertTrue(s.simulated)
        assertTrue(s.sinceMs != null)
    }

    @Test fun mapOutlinesCarryTheNameOnARingAndAPoint() {
        val ring = listOf(LatLng(6.5, 3.3), LatLng(6.5, 3.31), LatLng(6.51, 3.31))
        val root = MiniJson.parse(HexGeoJson.places(listOf("Work" to ring, "Bad" to ring.take(2)))) as Map<*, *>
        val features = root["features"] as List<*>
        assertEquals(2, features.size)
        val types = features.map { ((it as Map<*, *>)["geometry"] as Map<*, *>)["type"] }
        assertEquals(listOf("Polygon", "Point"), types)
        assertTrue(features.all { (((it as Map<*, *>)["properties"]) as Map<*, *>)["label"] == "Work" })
    }
}
