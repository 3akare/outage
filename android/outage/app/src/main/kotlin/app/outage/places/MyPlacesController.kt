package app.outage.places

import app.outage.net.FollowResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Where the saved places live: one text value and a list of cells awaiting an unfollow. SharedPreferences on the phone. */
interface MyPlacesBox {
    fun read(): String?
    fun write(text: String)
    fun readPending(): String?
    fun writePending(text: String)
    fun clear()
}

/**
 * Follows a saved place's cell for push alerts (the same `POST /v1/follow` the Home spot uses, keyed on the server by install
 * and cell). [blocked] says why alerts cannot work on this build at all ([FollowResult.NO_PUSH] or [FollowResult.NO_SERVER]),
 * or null when they can. [done] may be called on any thread.
 */
interface PlaceFollowClient {
    fun blocked(): FollowResult?
    fun follow(cell: String, done: (FollowResult) -> Unit)
    fun unfollow(cell: String, done: (FollowResult) -> Unit)
}

/** A removed place, kept for the snackbar's Undo. */
data class RemovedPlace(val place: SavedPlace, val index: Int)

/**
 * My places with their alerts (ADR 0065). Every change is saved at once; a bell that is on follows the place's cell, and a
 * bell turned off or a removed place unfollows it. A follow or unfollow that could not be made (no network, not registered
 * yet) leaves the place unsynced, and [retryPending] tries again from Now's refresh loop. Home is never touched: a place
 * never shares Home's cell, and an unfollow is skipped for a cell Home follows, since the server keys a follow by cell.
 */
class MyPlacesController(
    private val box: MyPlacesBox,
    private val client: PlaceFollowClient,
    private val homeCell: () -> String?,
    private val homeFollowedCell: () -> String? = { null },
    private val newId: () -> String = ::randomId,
) {
    private val lock = Any()
    private val _places = MutableStateFlow(MyPlacesCodec.decode(safe { box.read() }))
    val places: StateFlow<List<SavedPlace>> = _places.asStateFlow()

    /** The last follow answer that was not OK, for the screen to show with the existing follow strings. */
    private val _lastProblem = MutableStateFlow<FollowResult?>(null)
    val lastProblem: StateFlow<FollowResult?> = _lastProblem.asStateFlow()

    fun list(): List<SavedPlace> = _places.value
    fun canAdd(): Boolean = list().size < MyPlaces.MAX_EXTRA
    fun alertsBlocked(): FollowResult? = client.blocked()

    /** Why [cell] cannot be saved as a new place (or for place [exceptId]), or null when it can. */
    fun conflict(cell: String, exceptId: String? = null): PlaceEdit? = MyPlaces.conflict(list(), homeCell(), cell, exceptId)

    /** Re-reads the stored list (another screen may have changed it). */
    fun reload() { synchronized(lock) { _places.value = MyPlacesCodec.decode(safe { box.read() }) } }

    fun add(label: PlaceLabel, pick: PlacePick): PlaceEdit {
        val alerts = client.blocked() == null
        val r = synchronized(lock) {
            MyPlaces.add(list(), homeCell(), label, pick.cell, pick.areaName, alerts, newId).also { if (it is PlaceEdit.Done) save(it.places) }
        }
        if (r is PlaceEdit.Done && r.place.alerts) sync(r.place)
        return r
    }

    fun rename(id: String, label: PlaceLabel): PlaceEdit = synchronized(lock) {
        MyPlaces.rename(list(), id, label).also { if (it is PlaceEdit.Done) save(it.places) }
    }

    /** Points the place at another cell; with its bell on, the old cell is unfollowed and the new one followed. */
    fun move(id: String, pick: PlacePick): PlaceEdit {
        val old = list().firstOrNull { it.id == id }
        val r = synchronized(lock) {
            MyPlaces.move(list(), homeCell(), id, pick.cell, pick.areaName).also { if (it is PlaceEdit.Done) save(it.places) }
        }
        if (r is PlaceEdit.Done && old != null && old.cell != r.place.cell && old.alerts) {
            unfollowCell(old.cell)
            sync(r.place)
        }
        return r
    }

    fun setAlerts(id: String, on: Boolean): PlaceEdit {
        if (on && client.blocked() != null) { _lastProblem.value = client.blocked(); return PlaceEdit.NotFound }
        val r = synchronized(lock) { MyPlaces.setAlerts(list(), id, on).also { if (it is PlaceEdit.Done) save(it.places) } }
        if (r is PlaceEdit.Done && !r.place.synced) sync(r.place)
        return r
    }

    /** Removes the place and unfollows its cell when its bell was on. Returns what [undo] needs. */
    fun remove(id: String): RemovedPlace? {
        val removed = synchronized(lock) {
            val l = list()
            val i = l.indexOfFirst { it.id == id }
            if (i < 0) return null
            save(l.filterIndexed { j, _ -> j != i })
            RemovedPlace(l[i], i)
        }
        if (removed.place.alerts) unfollowCell(removed.place.cell)
        return removed
    }

    /** Puts a removed place back; a place whose bell was on is followed again. */
    fun undo(removed: RemovedPlace) {
        val back = synchronized(lock) {
            val l = MyPlaces.restore(list(), homeCell(), removed.place.copy(synced = !removed.place.alerts), removed.index)
            if (l === list()) return
            save(l)
            l.first { it.id == removed.place.id }
        }
        if (back.alerts) {
            dropPending(back.cell)
            sync(back)
        }
    }

    /** Tries again every follow and unfollow that did not reach the server. Cheap when everything is synced. */
    fun retryPending() {
        if (client.blocked() != null) return
        list().filter { !it.synced }.forEach { sync(it) }
        MyPlacesCodec.decodeCells(safe { box.readPending() }).forEach { cell -> unfollowCell(cell, queued = true) }
    }

    /** Cells the server may hold a follow for: followed places and those still waiting for an unfollow. For delete-my-data. */
    fun serverCells(): List<String> =
        (list().filter { it.alerts || !it.synced }.map { it.cell } + MyPlacesCodec.decodeCells(safe { box.readPending() })).distinct()

    /** Delete-my-data, phone side. The server rows go with the install's delete call, which lists [serverCells]. */
    fun clearLocal() {
        synchronized(lock) {
            box.clear()
            _places.value = emptyList()
            _lastProblem.value = null
        }
    }

    private fun sync(p: SavedPlace) {
        val done: (FollowResult) -> Unit = { r ->
            if (r == FollowResult.OK) {
                synchronized(lock) { save(MyPlaces.markSynced(list(), p.id, p.cell, p.alerts)) }
            } else _lastProblem.value = r
        }
        when {
            p.alerts && p.cell == homeFollowedCell() -> done(FollowResult.OK) // Home's follow already covers it.
            p.alerts -> client.follow(p.cell, done)
            p.cell == homeFollowedCell() -> done(FollowResult.OK) // Never unfollow Home's cell.
            else -> client.unfollow(p.cell, done)
        }
    }

    private fun unfollowCell(cell: String, queued: Boolean = false) {
        if (cell == homeFollowedCell() || list().any { it.cell == cell && it.alerts }) { dropPending(cell); return }
        if (!queued) addPending(cell)
        client.unfollow(cell) { r -> if (r == FollowResult.OK || r == FollowResult.REJECTED) dropPending(cell) }
    }

    private fun addPending(cell: String) = synchronized(lock) {
        safe { box.writePending(MyPlacesCodec.encodeCells(MyPlacesCodec.decodeCells(box.readPending()) + cell)) }
    }

    private fun dropPending(cell: String) = synchronized(lock) {
        safe { box.writePending(MyPlacesCodec.encodeCells(MyPlacesCodec.decodeCells(box.readPending()) - cell)) }
    }

    private fun save(l: List<SavedPlace>) {
        safe { box.write(MyPlacesCodec.encode(l)) }
        _places.value = l
    }

    private inline fun <T> safe(f: () -> T): T? = try { f() } catch (_: Exception) { null }

    companion object {
        private const val ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789"
        fun randomId(): String = buildString { repeat(8) { append(ALPHABET[java.security.SecureRandom().nextInt(ALPHABET.length)]) } }
    }
}
