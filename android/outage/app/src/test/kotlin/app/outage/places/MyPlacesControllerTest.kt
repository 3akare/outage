package app.outage.places

import app.outage.map.AreaMap
import app.outage.map.AreaMapSource
import app.outage.map.CellState
import app.outage.map.LatLng
import app.outage.map.MapCell
import app.outage.map.MapLoad
import app.outage.map.MapResult
import app.outage.net.FollowResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** ADR 0065: a place's bell follows and unfollows its cell through the existing follow API, and calls that fail are retried. */
class MyPlacesControllerTest {
    private val home = "88754e64dffffff"
    private val a = "88754e6499fffff"
    private val b = "88754e649bfffff"
    private val c = "88754e6491fffff"

    private class MemoryBox : MyPlacesBox {
        var text: String? = null
        var pending: String? = null
        override fun read() = text
        override fun write(text: String) { this.text = text }
        override fun readPending() = pending
        override fun writePending(text: String) { pending = text }
        override fun clear() { text = null; pending = null }
    }

    /** Records every call and answers with [answer] at once. */
    private class FakeFollow(var answer: FollowResult = FollowResult.OK, var blockedBy: FollowResult? = null) : PlaceFollowClient {
        val calls = mutableListOf<String>()
        override fun blocked() = blockedBy
        override fun follow(cell: String, done: (FollowResult) -> Unit) { calls += "follow $cell"; done(answer) }
        override fun unfollow(cell: String, done: (FollowResult) -> Unit) { calls += "unfollow $cell"; done(answer) }
    }

    private var n = 0
    private fun controller(box: MyPlacesBox = MemoryBox(), client: FakeFollow = FakeFollow(), homeFollowed: String? = null) =
        MyPlacesController(box, client, homeCell = { home }, homeFollowedCell = { homeFollowed }, newId = { "id" + (n++) })

    private fun pick(cell: String) = PlacePick(cell, "Opebi, Ikeja")

    @Test fun addingAPlaceFollowsItsCellWithTheBellOnByDefault() {
        val client = FakeFollow()
        val box = MemoryBox()
        val ctl = controller(box, client)
        val r = ctl.add(PlaceLabel.Preset(PlacePreset.WORK), pick(a)) as PlaceEdit.Done
        assertTrue(r.place.alerts)
        assertEquals(listOf("follow $a"), client.calls)
        assertTrue("OK marks it synced", ctl.list().single().synced)
        assertEquals("saved at once", ctl.list(), MyPlacesCodec.decode(box.text))
        assertEquals("a new controller reads it back", ctl.list(), controller(box).list())
    }

    @Test fun bellOffUnfollowsAndOnFollowsAgain() {
        val client = FakeFollow()
        val ctl = controller(client = client)
        val id = (ctl.add(PlaceLabel.Custom("Gym"), pick(a)) as PlaceEdit.Done).place.id
        ctl.setAlerts(id, false)
        ctl.setAlerts(id, false) // no change, no call
        ctl.setAlerts(id, true)
        assertEquals(listOf("follow $a", "unfollow $a", "follow $a"), client.calls)
        assertTrue(ctl.list().single().synced)
    }

    @Test fun removingUnfollowsAndUndoFollowsAgain() {
        val client = FakeFollow()
        val ctl = controller(client = client)
        ctl.add(PlaceLabel.Preset(PlacePreset.WORK), pick(a))
        val id = (ctl.add(PlaceLabel.Preset(PlacePreset.PARENTS), pick(b)) as PlaceEdit.Done).place.id
        val removed = ctl.remove(id)!!
        assertEquals(1, ctl.list().size)
        assertEquals("unfollow $b", client.calls.last())
        ctl.undo(removed)
        assertEquals(listOf(a, b), ctl.list().map { it.cell })
        assertEquals("follow $b", client.calls.last())
        assertNull(ctl.remove("missing"))
    }

    @Test fun removingAPlaceWithItsBellOffMakesNoCall() {
        val client = FakeFollow()
        val ctl = controller(client = client)
        val id = (ctl.add(PlaceLabel.Preset(PlacePreset.SHOP), pick(a)) as PlaceEdit.Done).place.id
        ctl.setAlerts(id, false)
        client.calls.clear()
        ctl.remove(id)
        assertEquals(emptyList<String>(), client.calls)
    }

    @Test fun movingAFollowedPlaceMovesItsFollow() {
        val client = FakeFollow()
        val ctl = controller(client = client)
        val id = (ctl.add(PlaceLabel.Preset(PlacePreset.SCHOOL), pick(a)) as PlaceEdit.Done).place.id
        ctl.move(id, pick(b))
        assertEquals(listOf("follow $a", "unfollow $a", "follow $b"), client.calls)
        assertEquals(b, ctl.list().single().cell)
    }

    @Test fun offlineCallsWaitAndAreRetried() {
        val client = FakeFollow(FollowResult.RETRY)
        val box = MemoryBox()
        val ctl = controller(box, client)
        val id = (ctl.add(PlaceLabel.Preset(PlacePreset.WORK), pick(a)) as PlaceEdit.Done).place.id
        ctl.add(PlaceLabel.Preset(PlacePreset.PARENTS), pick(b))
        assertFalse(ctl.list().first().synced)
        assertEquals(FollowResult.RETRY, ctl.lastProblem.value)
        ctl.remove(id)
        assertEquals(listOf(a), MyPlacesCodec.decodeCells(box.pending))
        assertEquals("the server may still hold both", setOf(a, b), ctl.serverCells().toSet())

        client.answer = FollowResult.OK
        client.calls.clear()
        ctl.retryPending()
        assertEquals(listOf("follow $b", "unfollow $a"), client.calls)
        assertTrue(ctl.list().single().synced)
        assertEquals(emptyList<String>(), MyPlacesCodec.decodeCells(box.pending))
        client.calls.clear()
        ctl.retryPending()
        assertEquals("nothing left to send", emptyList<String>(), client.calls)
    }

    @Test fun withoutPushPlacesAreSavedWithTheBellOffAndNoCalls() {
        val client = FakeFollow(blockedBy = FollowResult.NO_SERVER)
        val ctl = controller(client = client)
        val r = ctl.add(PlaceLabel.Preset(PlacePreset.WORK), pick(a)) as PlaceEdit.Done
        assertFalse(r.place.alerts)
        ctl.setAlerts(r.place.id, true)
        ctl.retryPending()
        assertEquals(emptyList<String>(), client.calls)
        assertEquals(FollowResult.NO_SERVER, ctl.lastProblem.value)
        assertFalse(ctl.list().single().alerts)
    }

    @Test fun homesFollowIsNeverUnfollowedByAPlace() {
        val client = FakeFollow()
        // Home's follow is on cell c (for example Home moved after the place was saved).
        val ctl = controller(client = client, homeFollowed = c)
        val id = (ctl.add(PlaceLabel.Preset(PlacePreset.WORK), pick(c)) as PlaceEdit.Done).place.id
        ctl.remove(id)
        assertEquals("no follow (Home covers it) and no unfollow", emptyList<String>(), client.calls)
        assertEquals(PlaceEdit.Duplicate(null), ctl.add(PlaceLabel.Custom("x"), pick(home)))
    }

    @Test fun deleteClearsTheListAndKeepsNothing() {
        val box = MemoryBox()
        val ctl = controller(box)
        ctl.add(PlaceLabel.Preset(PlacePreset.WORK), pick(a))
        assertEquals(listOf(a), ctl.serverCells())
        ctl.clearLocal()
        assertEquals(emptyList<SavedPlace>(), ctl.list())
        assertNull(box.text)
        assertNull(box.pending)
    }

    @Test fun nowLoadsPlaceStatusesFromTheMapSourceAtMostOncePerGap() = runBlocking {
        val ring = listOf(LatLng(6.5, 3.3), LatLng(6.5, 3.31), LatLng(6.51, 3.31))
        var loads = 0
        var clock = 1_000_000L
        val source = object : AreaMapSource {
            override suspend fun load(city: String, nowMs: Long): MapResult {
                loads++
                val map = AreaMap("lagos", nowMs, false, emptyList(), listOf(MapCell(a, "ikeja", CellState.CONFIRMED, nowMs - 60_000, null, emptyList(), ring)))
                return MapResult.Loaded(MapLoad(map, null, nowMs, false))
            }
        }
        val loader = PlaceStatusLoader(source, minGapMs = 55_000, clock = { clock })
        assertFalse(loader.view.value.loaded)
        loader.refresh(listOf(a, b))
        assertTrue(loader.view.value.loaded)
        assertEquals(CellState.CONFIRMED, loader.view.value.byCell[a]!!.state)
        assertEquals(CellState.NO_DATA, loader.view.value.byCell[b]!!.state)
        clock += 10_000
        loader.refresh(listOf(a, b))
        assertEquals(1, loads)
        clock += 60_000
        loader.refresh(listOf(a))
        assertEquals(2, loads)
    }
}
