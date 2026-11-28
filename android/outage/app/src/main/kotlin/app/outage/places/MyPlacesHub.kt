package app.outage.places

import app.outage.map.AreaMap
import app.outage.map.AreaMapSource
import app.outage.map.DemoAreaMap
import app.outage.map.MapResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The saved places' power as Now shows it. [loaded] is false until the first map answer, so Now never says "No data" too early. */
data class PlaceStatusView(val byCell: Map<String, PlaceStatus>, val loaded: Boolean) {
    companion object { val Empty = PlaceStatusView(emptyMap(), loaded = false) }
}

/**
 * Reads the power of the saved places from the same [AreaMapSource] the Map tab uses (the Worker's public map, or the
 * labelled simulation in a demo build), at most once per [minGapMs]. Called from Now's refresh loop, off the main thread.
 * A failed load keeps the last map (the source itself falls back to its cache).
 */
class PlaceStatusLoader(
    private val source: AreaMapSource,
    private val minGapMs: Long = 55_000L,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    @Volatile private var map: AreaMap? = null
    @Volatile private var triedMs: Long? = null
    private val _view = MutableStateFlow(PlaceStatusView.Empty)
    val view: StateFlow<PlaceStatusView> = _view.asStateFlow()

    suspend fun refresh(cells: List<String>) {
        val now = clock()
        if (cells.isEmpty()) { _view.value = PlaceStatusView(emptyMap(), loaded = triedMs != null); return }
        if (triedMs?.let { now - it < minGapMs } != true) {
            triedMs = now
            val r = try { source.load(DemoAreaMap.CITY, now) } catch (_: Exception) { null }
            if (r is MapResult.Loaded) map = r.load.map
        }
        _view.value = PlaceStatusView(PlaceStatuses.of(cells, map, now), loaded = true)
    }

    /** Forget the map, for example after delete-my-data. */
    fun reset() { map = null; triedMs = null; _view.value = PlaceStatusView.Empty }
}

/**
 * Everything the screens need for My places (ADR 0063): the list and its alerts, the statuses for Now, the "Add another
 * place?" nudge, and a one-shot request for the Map tab to fly to a place.
 */
class MyPlacesHub(
    val controller: MyPlacesController,
    val statuses: PlaceStatusLoader,
    private val nudgeGet: () -> Boolean,
    private val nudgeSet: (Boolean) -> Unit,
) {
    private val _focus = MutableStateFlow<String?>(null)
    /** A cell the Map tab should fly to and select once, then [consumeFocus]. */
    val focus: StateFlow<String?> = _focus.asStateFlow()

    private val _nudgeDismissed = MutableStateFlow(nudgeGet())
    val nudgeDismissed: StateFlow<Boolean> = _nudgeDismissed.asStateFlow()

    fun focusOnMap(cell: String) { _focus.value = cell }
    fun consumeFocus() { _focus.value = null }

    fun dismissNudge() { nudgeSet(true); _nudgeDismissed.value = true }

    /** Now's refresh: the places' power, and any follow that still has to reach the server. Off the main thread. */
    suspend fun refresh() {
        statuses.refresh(controller.list().map { it.cell })
        controller.retryPending()
    }

    fun clearLocal() {
        controller.clearLocal()
        statuses.reset()
        nudgeSet(false)
        _nudgeDismissed.value = false
        _focus.value = null
    }
}
