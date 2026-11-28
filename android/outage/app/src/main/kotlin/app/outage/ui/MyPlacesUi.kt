package app.outage.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.outage.R
import app.outage.map.CellState
import app.outage.net.FollowResult
import app.outage.places.MyPlaces
import app.outage.places.MyPlacesController
import app.outage.places.MyPlacesHub
import app.outage.places.PlaceEdit
import app.outage.places.PlaceLabel
import app.outage.places.PlaceLabels
import app.outage.places.PlacePick
import app.outage.places.PlacePreset
import app.outage.places.PlaceStatus
import app.outage.places.PlaceStatusView
import app.outage.places.SavedPlace

// My places (ADR 0065): the "Your places" group on Now, the label step, the add flow and the pieces the Settings screen
// is made of. Every piece takes plain data, so the JVM screenshots draw the same code the app runs.

/** Settings > Your places (the key the old "Your spot" screen had, so links and Now's "Choose your area" still open it). */
const val PLACES_KEY = "followed_area"

/** The add flow as a feature screen: "add_place", or "add_place_work" when a quick chip already chose the name. */
const val ADD_PLACE_KEY = "add_place"

fun addPlaceKey(preset: PlacePreset?): String = if (preset == null) ADD_PLACE_KEY else ADD_PLACE_KEY + "_" + preset.key

fun presetRes(p: PlacePreset): Int = when (p) {
    PlacePreset.WORK -> R.string.places_preset_work
    PlacePreset.PARENTS -> R.string.places_preset_parents
    PlacePreset.SCHOOL -> R.string.places_preset_school
    PlacePreset.SHOP -> R.string.places_preset_shop
}

/** The name a place shows: its preset in the app's language, or the person's own words. */
@Composable
fun placeName(p: SavedPlace): String = p.custom ?: stringResource(presetRes(p.preset!!))

/** Each preset keeps one tile colour, so Work looks the same on Now, in Settings and on the map. */
fun placeColor(p: SavedPlace): Color = when (p.preset) {
    PlacePreset.WORK -> Tokens.Colors.tileIndigo
    PlacePreset.PARENTS -> Tokens.Colors.tilePink
    PlacePreset.SCHOOL -> Tokens.Colors.tileOrange
    PlacePreset.SHOP -> Tokens.Colors.tileTeal
    null -> Tokens.Colors.tileBlue
}

/** A rounded tile with the place's first letter, the same size as an [IconTile]. */
@Composable
fun PlaceTile(name: String, color: Color, size: Dp = 30.dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(8.dp)).background(color), contentAlignment = Alignment.Center) {
        val letter = name.trim().firstOrNull()?.uppercaseChar()?.toString().orEmpty()
        Text(letter, style = DayType.headline.copy(fontWeight = FontWeight(700)), color = Color.White, maxLines = 1)
    }
}

fun placeStateRes(state: CellState): Int = when (state) {
    CellState.NORMAL -> R.string.places_state_on
    CellState.POSSIBLE -> R.string.places_state_maybe
    CellState.CONFIRMED -> R.string.places_state_out
    CellState.RESTORED -> R.string.places_state_back
    CellState.NO_DATA -> R.string.places_state_no_data
}

@Composable
private fun stateFamily(state: CellState?): StateColors {
    val s = LocalStatusColors.current
    return when (state) {
        CellState.NORMAL -> s.normal
        CellState.POSSIBLE -> s.possible
        CellState.CONFIRMED -> s.confirmed
        CellState.RESTORED -> s.restored
        CellState.NO_DATA, null -> StateColors(Tokens.Map.nodata, Day.onInk, Day.fill, Day.muted)
    }
}

/** The state as a capsule: a dot in the state's colour and the word, never colour alone. Null while the first load runs. */
@Composable
fun PlaceStateChip(state: CellState?) {
    val f = stateFamily(state)
    Row(
        Modifier.clip(CircleShape).background(f.container).padding(start = 8.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(f.color))
        Text(
            stringResource(state?.let(::placeStateRes) ?: R.string.places_state_checking),
            style = DayType.footnote.copy(fontWeight = FontWeight(600)), color = f.onContainer, maxLines = 1,
        )
    }
}

/** The line under the area: "Since 14:02", or why there is no state ("Fewer than 3 phones here"). Null when there is nothing to add. */
@Composable
fun placeDetail(status: PlaceStatus?, nowMs: Long): String? {
    val since = status?.sinceMs
    return when {
        status?.state == CellState.NO_DATA -> stringResource(R.string.places_no_data_sub)
        since != null -> stringResource(R.string.places_since, Fmt.since(since, nowMs))
        else -> null
    }
}

/** A round bell button, a 48 dp target: red with a white bell when alerts are on, grey when off. */
@Composable
fun BellToggle(on: Boolean, name: String, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val desc = stringResource(if (on) R.string.places_bell_on else R.string.places_bell_off, name)
    Box(
        Modifier.size(48.dp).clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Switch) { onChange(!on) }
            .semantics { contentDescription = desc; stateDescription = desc },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(34.dp).clip(CircleShape).background(if (on && enabled) Tokens.Colors.tileRed else Day.fill), contentAlignment = Alignment.Center) {
            Glyph(R.drawable.ic_sym_notifications, if (on && enabled) Color.White else if (enabled) Day.muted else Day.rule2, 18.dp)
        }
    }
}

/** A group heading with a link on the right ("Your places" ... "Edit"). */
@Composable
private fun HeaderWithAction(text: String, action: String?, onAction: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = Gutter + 16.dp, end = Gutter - 8.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = DayType.footnote, color = Day.muted, modifier = Modifier.weight(1f))
        if (action != null) {
            Box(Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(Tokens.cornerS)).clickable(role = Role.Button, onClick = onAction).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                Text(action, style = DayType.footnote.copy(fontWeight = FontWeight(600)), color = Day.link)
            }
        }
    }
}

/** One place on Now: its tile, the name in bold, "Ward, LGA", "Since 14:02", and the state capsule. Opens the map. */
@Composable
private fun PlaceNowRow(p: SavedPlace, status: PlaceStatus?, loaded: Boolean, nowMs: Long, onOpen: () -> Unit) {
    val name = placeName(p)
    val state = status?.state ?: if (loaded) CellState.NO_DATA else null
    val word = stringResource(state?.let(::placeStateRes) ?: R.string.places_state_checking)
    val said = stringResource(R.string.places_row_desc, name, p.areaName, word)
    val open = stringResource(R.string.places_open_map, name)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(role = Role.Button, onClickLabel = open, onClick = onOpen)
            .semantics(mergeDescendants = true) { contentDescription = said }
            .padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        PlaceTile(name, placeColor(p))
        Column(Modifier.weight(1f)) {
            Text(name, style = DayType.headline, color = Day.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(p.areaName, style = DayType.subhead, color = Day.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            placeDetail(if (state == CellState.NO_DATA) PlaceStatus(CellState.NO_DATA, null, false) else status, nowMs)?.let {
                Text(it, style = DayType.footnote, color = Day.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        PlaceStateChip(state)
        Glyph(R.drawable.ic_sym_chevron, Day.rule2, 18.dp)
    }
}

/** A small pill that picks a quick label. [on] fills it with ink. */
@Composable
private fun LabelChip(text: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 40.dp).clip(CircleShape)
            .background(if (on) Day.ink else Day.card)
            .border(1.dp, if (on) Day.ink else Day.rule2, CircleShape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { selected = on }
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = DayType.subheadStrong, color = if (on) Day.onInk else Day.ink, maxLines = 1)
    }
}

/**
 * "Your places" on Now, under the Home hero: one row per saved place with its power, then "Add a place". With no places yet
 * and the nudge not dismissed, a card asks "Add another place?" with one-tap Work and Parents chips.
 */
@Composable
fun YourPlacesSection(
    places: List<SavedPlace>,
    view: PlaceStatusView,
    nowMs: Long,
    showNudge: Boolean,
    onOpen: (SavedPlace) -> Unit,
    onAdd: (PlacePreset?) -> Unit,
    onEdit: () -> Unit,
    onDismissNudge: () -> Unit,
) {
    HeaderWithAction(stringResource(R.string.places_group_now), if (places.isNotEmpty()) stringResource(R.string.places_edit) else null, onEdit)
    if (places.isEmpty() && showNudge) {
        DayCard(Modifier.padding(top = 4.dp), padding = 16.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                IconTile(R.drawable.ic_sym_place, Tokens.Colors.tileIndigo)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(R.string.places_nudge_title), style = DayType.headline, color = Day.ink)
                    Text(stringResource(R.string.places_nudge_body), style = DayType.subhead, color = Day.ink2)
                }
                val skip = stringResource(R.string.places_nudge_skip)
                Box(
                    Modifier.padding(top = 0.dp).size(40.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onDismissNudge).semantics { contentDescription = skip },
                    contentAlignment = Alignment.Center,
                ) { Glyph(R.drawable.ic_sym_close, Day.muted, 18.dp) }
            }
            FlowRow(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LabelChip(stringResource(R.string.places_preset_work), false) { onAdd(PlacePreset.WORK) }
                LabelChip(stringResource(R.string.places_preset_parents), false) { onAdd(PlacePreset.PARENTS) }
                LabelChip(stringResource(R.string.places_nudge_other), false) { onAdd(null) }
            }
        }
        return
    }
    DayCard(Modifier.padding(top = 4.dp)) {
        places.forEachIndexed { i, p ->
            if (i > 0) RowDivider(TileInset)
            PlaceNowRow(p, view.byCell[p.cell], view.loaded, nowMs) { onOpen(p) }
        }
        if (places.size < MyPlaces.MAX_EXTRA) {
            if (places.isNotEmpty()) RowDivider(TileInset)
            DayRow(
                stringResource(R.string.places_add),
                subtitle = if (places.isEmpty()) stringResource(R.string.places_nudge_body) else null,
                tile = R.drawable.ic_sym_add to Tokens.Colors.tileGreen, titleColor = Day.link, chevron = true,
            ) { onAdd(null) }
        }
    }
}

/**
 * "What's this place?": quick chips (Work, Parents, School, Shop) or the person's own name, at most 24 characters. [error]
 * shows a problem with the pick (already saved, list full); [onChangeArea] then offers to pick another area.
 */
@Composable
fun PlaceLabelStep(
    areaName: String,
    initial: PlaceLabel?,
    error: String?,
    saveText: String,
    onSave: (PlaceLabel) -> Unit,
    onBack: () -> Unit,
    onChangeArea: (() -> Unit)?,
    saveEnabled: Boolean = true,
) {
    BackHandler(onBack = onBack)
    var preset by rememberSaveable { mutableStateOf((initial as? PlaceLabel.Preset)?.preset?.key) }
    var custom by rememberSaveable { mutableStateOf((initial as? PlaceLabel.Custom)?.text.orEmpty()) }
    val label: PlaceLabel? = PlacePreset.of(preset)?.let { PlaceLabel.Preset(it) } ?: PlaceLabels.clean(custom)?.let { PlaceLabel.Custom(it) }
    Column(Modifier.fillMaxSize().background(Day.page)) {
        BackRow(onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Column(Modifier.fillMaxWidth().padding(start = Gutter, end = Gutter, top = 8.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.places_label_title), style = DayType.title1, color = Day.ink, modifier = Modifier.semantics { heading() })
                Text(stringResource(R.string.places_label_body), style = DayType.subhead, color = Day.ink2)
            }
            Gap(12.dp)
            DayCard {
                DayRow(areaName, subtitle = stringResource(R.string.places_edit_place), tile = R.drawable.ic_sym_place to Tokens.Colors.tileBlue)
            }
            if (error != null) {
                Text(error, style = DayType.footnote, color = LocalStatusColors.current.confirmed.color, modifier = Modifier.padding(start = Gutter + 16.dp, end = Gutter + 8.dp, top = 8.dp))
                if (onChangeArea != null) Box(Modifier.padding(start = Gutter + 4.dp)) { TextAction(stringResource(R.string.places_edit_place), onChangeArea) }
            }
            FlowRow(
                Modifier.fillMaxWidth().padding(start = Gutter, end = Gutter, top = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (p in PlacePreset.entries) {
                    LabelChip(stringResource(presetRes(p)), preset == p.key) { preset = if (preset == p.key) null else p.key; custom = "" }
                }
            }
            GroupHeader(stringResource(R.string.places_label_custom))
            DayCard {
                val hint = stringResource(R.string.places_label_hint)
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.weight(1f).padding(vertical = 15.dp)) {
                        if (custom.isEmpty()) Text(hint, style = DayType.body, color = Day.muted, maxLines = 1)
                        BasicTextField(
                            value = custom,
                            onValueChange = { custom = PlaceLabels.limitInput(it); if (custom.isNotEmpty()) preset = null },
                            singleLine = true,
                            textStyle = DayType.body.copy(color = Day.ink),
                            cursorBrush = SolidColor(Day.focus),
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                            modifier = Modifier.fillMaxWidth().semantics { contentDescription = hint },
                        )
                    }
                    Text(
                        stringResource(R.string.places_label_count, custom.codePointCount(0, custom.length), PlaceLabels.MAX_LENGTH),
                        style = DayType.footnote.copy(fontFeatureSettings = "tnum"), color = Day.muted,
                    )
                }
            }
        }
        ActionStack {
            InkButton(saveText, { label?.let(onSave) }, Modifier.fillMaxWidth(), enabled = label != null && saveEnabled)
        }
    }
}

/** The words for an edit that did not go through. */
@Composable
fun editProblem(r: PlaceEdit?): String? = when (r) {
    null, is PlaceEdit.Done -> null
    PlaceEdit.Full -> stringResource(R.string.places_full, MyPlaces.MAX_EXTRA)
    PlaceEdit.BadLabel -> stringResource(R.string.places_bad_label)
    is PlaceEdit.Duplicate -> r.existing?.let { stringResource(R.string.places_duplicate, placeName(it)) } ?: stringResource(R.string.places_duplicate_home)
    PlaceEdit.BadCell, PlaceEdit.NotFound -> stringResource(R.string.place_save_failed)
}

/**
 * Adding a place: the same local government, ward and hexagon steps as Home ([PlacePicker]), then "What's this place?".
 * With a [preset] (a one-tap chip on Now) the name is already chosen, so the place is saved as soon as the area is.
 */
@Composable
fun AddPlaceFlow(controller: MyPlacesController, preset: PlacePreset?, onDone: (SavedPlace) -> Unit, onExit: () -> Unit) {
    var cell by rememberSaveable { mutableStateOf<String?>(null) }
    var area by rememberSaveable { mutableStateOf("") }
    var problem by remember { mutableStateOf<PlaceEdit?>(null) }
    val pickCell = cell
    if (pickCell == null) {
        PlacePicker(
            onPicked = { pick ->
                val conflict = controller.conflict(pick.cell)
                if (preset != null && conflict == null) {
                    when (val r = controller.add(PlaceLabel.Preset(preset), pick)) {
                        is PlaceEdit.Done -> onDone(r.place)
                        else -> { problem = r; cell = pick.cell; area = pick.areaName }
                    }
                } else {
                    problem = conflict
                    cell = pick.cell
                    area = pick.areaName
                }
            },
            onExit = onExit,
        )
        return
    }
    PlaceLabelStep(
        areaName = area,
        initial = preset?.let { PlaceLabel.Preset(it) },
        error = editProblem(problem),
        saveText = stringResource(R.string.places_save),
        saveEnabled = problem == null || problem == PlaceEdit.BadLabel,
        onSave = { label ->
            when (val r = controller.add(label, PlacePick(pickCell, area))) {
                is PlaceEdit.Done -> onDone(r.place)
                else -> problem = r
            }
        },
        onBack = { cell = null; problem = null },
        onChangeArea = { cell = null; problem = null },
    )
}

/** [YourPlacesSection] fed from the hub: the saved list, the statuses Now's refresh loop loads, and the nudge. */
@Composable
fun NowPlaces(hub: MyPlacesHub, onOpen: (SavedPlace) -> Unit, onAdd: (PlacePreset?) -> Unit, onEdit: () -> Unit) {
    val list by hub.controller.places.collectAsState()
    val view by hub.statuses.view.collectAsState()
    val nudgeOff by hub.nudgeDismissed.collectAsState()
    YourPlacesSection(list, view, remember(view) { System.currentTimeMillis() }, showNudge = !nudgeOff, onOpen = onOpen, onAdd = onAdd, onEdit = onEdit, onDismissNudge = hub::dismissNudge)
}

/** The follow answer that is worth telling the person about, as the existing follow strings. */
fun placeFollowText(r: FollowResult?): Int? = when (r) {
    null, FollowResult.OK -> null
    FollowResult.NO_PUSH -> R.string.follow_no_push
    FollowResult.NO_SERVER -> R.string.follow_no_server
    FollowResult.NOT_REGISTERED -> R.string.follow_not_registered
    FollowResult.NO_SPOT -> R.string.follow_need_spot
    FollowResult.RETRY -> R.string.follow_retry
    FollowResult.REJECTED -> R.string.follow_rejected
    FollowResult.LIMIT -> R.string.follow_limit
}
