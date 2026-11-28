package app.outage.places

import app.outage.map.AreaMap
import app.outage.map.CellState
import app.outage.map.CellStates
import app.outage.map.DemoAreaMap
import app.outage.onboarding.MiniJson
import app.outage.onboarding.OnboardingFlow

/**
 * My places (ADR 0063): besides Home (the onboarding spot, which stays the one source of truth for the home cell), a person
 * may save up to [MyPlaces.MAX_EXTRA] more neighbourhood hexagons, such as work or their parents' house, to see whether
 * those have light too. Each place is a label, an H3 resolution-8 cell and its "Ward, LGA" name. Never a coordinate.
 * Pure Kotlin, so JUnit runs all of it on the JVM.
 */

/** The quick labels offered as chips. The words come from string resources, so a saved preset follows the app language. */
enum class PlacePreset(val key: String) {
    WORK("work"), PARENTS("parents"), SCHOOL("school"), SHOP("shop");

    companion object {
        fun of(key: String?): PlacePreset? = entries.firstOrNull { it.key == key }
    }
}

/**
 * One saved place. Exactly one of [preset] and [custom] is set. [alerts] is what the person asked for (the bell);
 * [synced] is whether the server has the follow or unfollow that matches it, so a call that could not be made is retried.
 */
data class SavedPlace(
    val id: String,
    val preset: PlacePreset?,
    val custom: String?,
    val cell: String,
    val areaName: String,
    val alerts: Boolean,
    val synced: Boolean = false,
) {
    init {
        require((preset == null) != (custom == null)) { "a place has a preset or a custom name" }
    }
}

/** A label the person chose: a quick chip or their own words. */
sealed interface PlaceLabel {
    data class Preset(val preset: PlacePreset) : PlaceLabel
    data class Custom(val text: String) : PlaceLabel
}

object PlaceLabels {
    const val MAX_LENGTH = 24
    private val SPACES = Regex("\\s+")

    /**
     * A custom name made safe to keep and show: control characters dropped, runs of spaces made one, trimmed. Null when
     * nothing is left or it is longer than [MAX_LENGTH] characters (the text field stops at that, so this is a guard).
     */
    fun clean(text: String): String? {
        val t = text.replace(SPACES, " ").filter { !it.isISOControl() && it.category != CharCategory.FORMAT }.replace(SPACES, " ").trim()
        if (t.isEmpty() || t.codePointCount(0, t.length) > MAX_LENGTH) return null
        return t
    }

    /** What the text field may hold while typing: no line breaks or control characters, at most [MAX_LENGTH] characters. */
    fun limitInput(text: String): String {
        val t = text.filter { !it.isISOControl() }
        return if (t.codePointCount(0, t.length) <= MAX_LENGTH) t else t.substring(0, t.offsetByCodePoints(0, MAX_LENGTH))
    }
}

/** What an edit to the list did. */
sealed interface PlaceEdit {
    data class Done(val places: List<SavedPlace>, val place: SavedPlace) : PlaceEdit
    /** Home plus [MyPlaces.MAX_EXTRA] places are saved already. */
    data object Full : PlaceEdit
    /** A custom name that is empty or too long. */
    data object BadLabel : PlaceEdit
    /** This hexagon is saved already, as Home or as another place. [label] is the name it has, null for Home. */
    data class Duplicate(val existing: SavedPlace?) : PlaceEdit
    /** Not a Lagos cell this app can show (a bad pick or no such place). */
    data object BadCell : PlaceEdit
    data object NotFound : PlaceEdit
}

/** The list operations, pure: each takes the current list and gives the new one, so the store and tests share them. */
object MyPlaces {
    /** Home plus four: the server keeps at most five follows per install. */
    const val MAX_EXTRA = 4

    /** Why [cell] cannot be saved (as a new place, or for place [exceptId]), or null when it can. */
    fun conflict(list: List<SavedPlace>, homeCell: String?, cell: String, exceptId: String? = null): PlaceEdit? {
        if (exceptId == null && list.size >= MAX_EXTRA) return PlaceEdit.Full
        if (!OnboardingFlow.isCell(cell)) return PlaceEdit.BadCell
        if (cell == homeCell) return PlaceEdit.Duplicate(null)
        return list.firstOrNull { it.cell == cell && it.id != exceptId }?.let { PlaceEdit.Duplicate(it) }
    }

    fun add(list: List<SavedPlace>, homeCell: String?, label: PlaceLabel, cell: String, areaName: String, alerts: Boolean, newId: () -> String): PlaceEdit {
        conflict(list, homeCell, cell)?.let { return it }
        val (preset, custom) = split(label) ?: return PlaceEdit.BadLabel
        var id = newId()
        while (list.any { it.id == id }) id = newId()
        val place = SavedPlace(id, preset, custom, cell, areaName.trim(), alerts, synced = !alerts)
        return PlaceEdit.Done(list + place, place)
    }

    fun rename(list: List<SavedPlace>, id: String, label: PlaceLabel): PlaceEdit {
        val old = list.firstOrNull { it.id == id } ?: return PlaceEdit.NotFound
        val (preset, custom) = split(label) ?: return PlaceEdit.BadLabel
        return replace(list, old.copy(preset = preset, custom = custom))
    }

    /** The place now points at another hexagon. Its follow must move, so it is no longer [SavedPlace.synced]. */
    fun move(list: List<SavedPlace>, homeCell: String?, id: String, cell: String, areaName: String): PlaceEdit {
        val old = list.firstOrNull { it.id == id } ?: return PlaceEdit.NotFound
        if (cell == old.cell) return PlaceEdit.Done(list, old)
        conflict(list, homeCell, cell, exceptId = id)?.let { return it }
        return replace(list, old.copy(cell = cell, areaName = areaName.trim(), synced = !old.alerts))
    }

    fun setAlerts(list: List<SavedPlace>, id: String, on: Boolean): PlaceEdit {
        val old = list.firstOrNull { it.id == id } ?: return PlaceEdit.NotFound
        if (old.alerts == on) return PlaceEdit.Done(list, old)
        return replace(list, old.copy(alerts = on, synced = false))
    }

    fun markSynced(list: List<SavedPlace>, id: String, cell: String, alerts: Boolean): List<SavedPlace> =
        list.map { if (it.id == id && it.cell == cell && it.alerts == alerts) it.copy(synced = true) else it }

    /** Puts a removed place back where it was (the Undo on the snackbar). No-op when it would break a rule. */
    fun restore(list: List<SavedPlace>, homeCell: String?, place: SavedPlace, index: Int): List<SavedPlace> {
        if (list.size >= MAX_EXTRA || list.any { it.id == place.id || it.cell == place.cell } || place.cell == homeCell) return list
        val l = list.toMutableList()
        l.add(index.coerceIn(0, l.size), place)
        return l
    }

    private fun replace(list: List<SavedPlace>, p: SavedPlace) = PlaceEdit.Done(list.map { if (it.id == p.id) p else it }, p)

    private fun split(label: PlaceLabel): Pair<PlacePreset?, String?>? = when (label) {
        is PlaceLabel.Preset -> label.preset to null
        is PlaceLabel.Custom -> PlaceLabels.clean(label.text)?.let { null to it }
    }
}

/**
 * The stored form: a small JSON array, kept in one SharedPreferences string. Reading is forgiving: a bad document gives an
 * empty list, a bad entry is dropped, duplicates and anything past [MyPlaces.MAX_EXTRA] are ignored, so a broken file never
 * stops the app from opening.
 */
object MyPlacesCodec {
    private val ID = Regex("^[a-z0-9]{2,16}$")

    fun encode(list: List<SavedPlace>): String = buildString {
        append('[')
        list.forEachIndexed { i, p ->
            if (i > 0) append(',')
            append("{\"id\":").append(q(p.id))
            if (p.preset != null) append(",\"preset\":").append(q(p.preset.key))
            if (p.custom != null) append(",\"custom\":").append(q(p.custom))
            append(",\"cell\":").append(q(p.cell))
            append(",\"area\":").append(q(p.areaName))
            append(",\"alerts\":").append(p.alerts)
            append(",\"synced\":").append(p.synced)
            append('}')
        }
        append(']')
    }

    fun decode(text: String?): List<SavedPlace> {
        if (text.isNullOrBlank()) return emptyList()
        val root = try { MiniJson.parse(text) } catch (_: Exception) { return emptyList() } as? List<*> ?: return emptyList()
        val out = ArrayList<SavedPlace>()
        for (item in root) {
            if (out.size >= MyPlaces.MAX_EXTRA) break
            val m = item as? Map<*, *> ?: continue
            val id = (m["id"] as? String)?.takeIf { ID.matches(it) } ?: continue
            val cell = (m["cell"] as? String)?.takeIf { OnboardingFlow.isCell(it) } ?: continue
            val preset = PlacePreset.of(m["preset"] as? String)
            val custom = if (preset == null) (m["custom"] as? String)?.let(PlaceLabels::clean) ?: continue else null
            val area = (m["area"] as? String)?.trim().orEmpty()
            if (out.any { it.id == id || it.cell == cell }) continue
            val alerts = m["alerts"] as? Boolean ?: false
            out += SavedPlace(id, preset, custom, cell, area, alerts, synced = m["synced"] as? Boolean ?: false)
        }
        return out
    }

    /** Cells waiting for a server unfollow, as a comma list. Bad entries are dropped. */
    fun encodeCells(cells: Collection<String>): String = cells.filter(OnboardingFlow::isCell).distinct().joinToString(",")
    fun decodeCells(text: String?): List<String> = text.orEmpty().split(',').map { it.trim() }.filter(OnboardingFlow::isCell).distinct()

    private fun q(s: String): String {
        val sb = StringBuilder("\"")
        for (ch in s) when {
            ch == '"' -> sb.append("\\\"")
            ch == '\\' -> sb.append("\\\\")
            ch < ' ' -> sb.append(String.format(java.util.Locale.ROOT, "\\u%04x", ch.code))
            else -> sb.append(ch)
        }
        return sb.append('"').toString()
    }
}

/** A saved place's power, from the same map data the Map tab draws. */
data class PlaceStatus(val state: CellState, val sinceMs: Long?, val simulated: Boolean)

object PlaceStatuses {
    /**
     * The drawn state of each of [cells] in [map] at [nowMs], by real cell id: the same rule as the Map tab
     * ([CellStates.effective], RESTORED expiring to On after a day). A cell the map does not have, or one under the
     * 3-phone floor, is [CellState.NO_DATA]; no map at all is NO_DATA for every cell. A simulated map's ids carry the
     * "sim-" prefix, and its answers are marked simulated.
     */
    fun of(cells: List<String>, map: AreaMap?, nowMs: Long): Map<String, PlaceStatus> = cells.associateWith { cell ->
        val c = map?.cell(if (map.simulated) DemoAreaMap.PREFIX + cell else cell)
        if (c == null) PlaceStatus(CellState.NO_DATA, null, map?.simulated == true)
        else {
            val state = CellStates.effective(c, nowMs)
            val since = when (state) {
                CellState.CONFIRMED, CellState.POSSIBLE -> c.sinceMs
                CellState.RESTORED -> c.restoredMs
                else -> null
            }
            PlaceStatus(state, since, map.simulated)
        }
    }
}
