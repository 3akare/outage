package app.outage.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.outage.R
import app.outage.net.FollowResult
import app.outage.places.MyPlaces
import app.outage.places.MyPlacesController
import app.outage.places.PlaceEdit
import app.outage.places.PlaceLabel
import app.outage.places.PlacePick
import app.outage.places.PlacePreset
import app.outage.places.SavedPlace
import kotlinx.coroutines.launch

/** The spot as the screen sees it: the cell and "Ward, LGA". Never a coordinate, never a postcode. */
data class SpotState(val cell: String?, val areaName: String?, val needsRepick: Boolean = false)

private object Mode {
    const val LIST = "list"
    const val HOME = "home"
    const val ADD = "add"
    const val EDIT = "edit"
    const val RENAME = "rename"
    const val MOVE = "move"
}

/**
 * Settings, "Your places" (ADR 0056, ADR 0065): the Home card (the spot, picked by local government and ward in
 * [PlacePicker]; no location is read), then up to four more places, each with a bell for alerts, and "Add a place".
 * A place opens its own page to rename it, point it at another area, switch its alerts or remove it; a removed place can
 * be brought back from the snackbar. [saveHome] stores the Home cell and its name only. [below] is the Home follow section.
 */
@Composable
fun MyPlacesScreen(
    current: () -> SpotState,
    saveHome: (PlacePick) -> Boolean,
    controller: MyPlacesController,
    below: @Composable (SpotState) -> Unit,
) {
    var spot by remember { mutableStateOf(current()) }
    var mode by rememberSaveable { mutableStateOf(Mode.LIST) }
    var editId by rememberSaveable { mutableStateOf<String?>(null) }
    var homeMessage by remember { mutableStateOf<String?>(null) }
    var editProblemState by remember { mutableStateOf<PlaceEdit?>(null) }
    val places by controller.places.collectAsState()
    val problem by controller.lastProblem.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val failed = stringResource(R.string.place_save_failed)
    val savedText = stringResource(R.string.places_saved)
    val removedText = stringResource(R.string.places_removed)
    val undoText = stringResource(R.string.places_undo)
    val presetNames = PlacePreset.entries.associateWith { stringResource(presetRes(it)) }
    val editing = places.firstOrNull { it.id == editId }
    val blocked = controller.alertsBlocked()

    Box(Modifier.fillMaxSize()) {
        when {
            mode == Mode.HOME -> PlacePicker(
                onPicked = { pick ->
                    if (saveHome(pick)) { spot = current(); homeMessage = null; mode = Mode.LIST } else homeMessage = failed
                },
                onExit = { mode = Mode.LIST },
            )
            mode == Mode.ADD -> AddPlaceFlow(
                controller, preset = null,
                onDone = { p ->
                    mode = Mode.LIST
                    val n = p.custom ?: presetNames[p.preset].orEmpty()
                    scope.launch { snackbar.showSnackbar(String.format(savedText, n)) }
                },
                onExit = { mode = Mode.LIST },
            )
            mode == Mode.RENAME && editing != null -> PlaceLabelStep(
                areaName = editing.areaName,
                initial = editing.preset?.let { PlaceLabel.Preset(it) } ?: PlaceLabel.Custom(editing.custom.orEmpty()),
                error = editProblem(editProblemState),
                saveText = stringResource(R.string.places_save_name),
                onSave = { label ->
                    val r = controller.rename(editing.id, label)
                    editProblemState = r.takeUnless { it is PlaceEdit.Done }
                    if (r is PlaceEdit.Done) mode = Mode.EDIT
                },
                onBack = { editProblemState = null; mode = Mode.EDIT },
                onChangeArea = null,
            )
            mode == Mode.MOVE && editing != null -> PlacePicker(
                onPicked = { pick ->
                    val r = controller.move(editing.id, pick)
                    editProblemState = r.takeUnless { it is PlaceEdit.Done }
                    mode = Mode.EDIT
                },
                onExit = { mode = Mode.EDIT },
            )
            mode == Mode.EDIT && editing != null -> {
                val name = placeName(editing)
                PlaceEditPage(
                    place = editing, blocked = blocked, problem = editProblem(editProblemState),
                    followProblem = problem,
                    onRename = { editProblemState = null; mode = Mode.RENAME },
                    onMove = { editProblemState = null; mode = Mode.MOVE },
                    onAlerts = { on -> controller.setAlerts(editing.id, on) },
                    onRemove = {
                        val removed = controller.remove(editing.id)
                        mode = Mode.LIST
                        editId = null
                        if (removed != null) scope.launch {
                            snackbar.currentSnackbarData?.dismiss()
                            val r = snackbar.showSnackbar(String.format(removedText, name), actionLabel = undoText, withDismissAction = false)
                            if (r == SnackbarResult.ActionPerformed) controller.undo(removed)
                        }
                    },
                    onBack = { editProblemState = null; mode = Mode.LIST; editId = null },
                )
            }
            else -> MyPlacesList(
                spot = spot, places = places, blocked = blocked, followProblem = problem, homeMessage = homeMessage,
                onChangeHome = { homeMessage = null; mode = Mode.HOME },
                onOpen = { editId = it.id; mode = Mode.EDIT },
                onBell = { p, on -> controller.setAlerts(p.id, on) },
                onAdd = { mode = Mode.ADD },
                below = below,
            )
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp)) { data ->
            Snackbar(
                containerColor = Day.ink, contentColor = Day.onInk, shape = RoundedCornerShape(Tokens.cornerM),
                action = data.visuals.actionLabel?.let { label -> { TextAction(label, { data.performAction() }, color = Tokens.Colors.tileBlue) } },
            ) { Text(data.visuals.message, style = DayType.subhead) }
        }
    }
}

/** The list page: the Home card, the other places with their bells, "Add a place", then the Home follow section. */
@Composable
fun MyPlacesList(
    spot: SpotState,
    places: List<SavedPlace>,
    blocked: FollowResult?,
    followProblem: FollowResult?,
    homeMessage: String?,
    onChangeHome: () -> Unit,
    onOpen: (SavedPlace) -> Unit,
    onBell: (SavedPlace, Boolean) -> Unit,
    onAdd: () -> Unit,
    below: @Composable (SpotState) -> Unit,
) {
    FeaturePage(R.string.spot_title) {
        GroupHeader(stringResource(R.string.places_home_header))
        DayCard {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                IconTile(R.drawable.ic_sym_home, Tokens.Colors.tileBlue)
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.places_home), style = DayType.headline, color = Day.ink)
                    Text(
                        when {
                            spot.cell == null -> stringResource(R.string.spot_none)
                            spot.areaName != null -> spot.areaName
                            else -> stringResource(R.string.spot_current_unnamed)
                        },
                        style = DayType.subhead, color = Day.muted,
                    )
                }
            }
            RowDivider(TileInset)
            DayRow(
                stringResource(if (spot.cell == null || spot.needsRepick) R.string.spot_choose else R.string.places_change_home),
                titleColor = Day.link, chevron = true, onClick = onChangeHome,
            )
        }
        if (spot.needsRepick) GroupFooter(stringResource(R.string.spot_repick))
        homeMessage?.let { GroupFooter(it) }
        GroupFooter(stringResource(R.string.places_home_sub))

        GroupHeader(stringResource(R.string.places_others_header, places.size, MyPlaces.MAX_EXTRA))
        DayCard {
            places.forEachIndexed { i, p ->
                if (i > 0) RowDivider(TileInset)
                val name = placeName(p)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(role = Role.Button) { onOpen(p) }.padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    PlaceTile(name, placeColor(p))
                    Column(Modifier.weight(1f)) {
                        Text(name, style = DayType.headline, color = Day.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(p.areaName, style = DayType.subhead, color = Day.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    BellToggle(p.alerts && blocked == null, name, enabled = blocked == null) { onBell(p, it) }
                }
            }
            if (places.size < MyPlaces.MAX_EXTRA) {
                if (places.isNotEmpty()) RowDivider(TileInset)
                DayRow(
                    stringResource(R.string.places_add),
                    subtitle = stringResource(R.string.places_add_body),
                    tile = R.drawable.ic_sym_add to Tokens.Colors.tileGreen, titleColor = Day.link, chevron = true, onClick = onAdd,
                )
            }
        }
        if (places.size >= MyPlaces.MAX_EXTRA) GroupFooter(stringResource(R.string.places_full, MyPlaces.MAX_EXTRA))
        GroupFooter(stringResource(if (blocked != null) R.string.places_alerts_blocked else R.string.places_alerts_footer))
        if (blocked == null) placeFollowText(followProblem)?.let { GroupFooter(stringResource(it)) }
        GroupFooter(stringResource(R.string.places_privacy))
        Gap(8.dp)
        below(spot)
    }
}

/** One place's page: its name and area, its alerts, and Remove. */
@Composable
fun PlaceEditPage(
    place: SavedPlace,
    blocked: FollowResult?,
    problem: String?,
    followProblem: FollowResult?,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onAlerts: (Boolean) -> Unit,
    onRemove: () -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val name = placeName(place)
    DayPage(onBack = onBack) {
        Row(Modifier.fillMaxWidth().padding(start = Gutter, end = Gutter, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            PlaceTile(name, placeColor(place), 44.dp)
            Column(Modifier.weight(1f)) {
                Text(name, style = DayType.title1, color = Day.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(place.areaName, style = DayType.subhead, color = Day.muted)
            }
        }
        Gap(8.dp)
        DayCard {
            DayRow(stringResource(R.string.places_edit_name), value = name, chevron = true, onClick = onRename)
            RowDivider()
            DayRow(stringResource(R.string.places_edit_place), subtitle = place.areaName, chevron = true, onClick = onMove)
        }
        problem?.let { Text(it, style = DayType.footnote, color = LocalStatusColors.current.confirmed.color, modifier = Modifier.padding(start = Gutter + 16.dp, end = Gutter + 8.dp, top = 8.dp)) }
        Gap(12.dp)
        DayCard {
            SwitchRow(
                stringResource(R.string.places_edit_alerts), checked = place.alerts && blocked == null,
                tile = R.drawable.ic_sym_notifications to Tokens.Colors.tileRed, enabled = blocked == null, onChange = onAlerts,
            )
        }
        GroupFooter(stringResource(if (blocked != null) R.string.places_alerts_blocked else R.string.places_alerts_footer))
        if (blocked == null) placeFollowText(followProblem)?.let { GroupFooter(stringResource(it)) }
        Gap(24.dp)
        DayCard {
            DayRow(stringResource(R.string.places_remove), titleColor = LocalStatusColors.current.confirmed.color, onClick = onRemove)
        }
    }
}
