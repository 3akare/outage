package app.outage.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.outage.R
import app.outage.here.LocationAccess
import app.outage.here.WhereState

/**
 * "Count my phone where I charge it" (ADR 0063): one clear opt-in, never a cold system prompt. Shown once in first run,
 * after the home spot is picked, and mirrored in Settings. Allow opens the system prompt for precise and approximate
 * location; "Just use my home" keeps the home spot for every event.
 */
val LOCATION_PERMISSIONS = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION) // privacy-guard:allow ADR 0063

/** The first-run step: the card, and the system prompt behind Allow. [onDecided] gets true after Allow (granted or not). */
@Composable
fun ChargePlaceOptIn(onDecided: (Boolean) -> Unit) {
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { onDecided(true) }
    ChargePlaceCard(onAllow = { ask.launch(LOCATION_PERMISSIONS) }, onSkip = { onDecided(false) })
}

/** The card itself, with no system calls, so the screenshot test can draw it. */
@Composable
fun ChargePlaceCard(onAllow: () -> Unit, onSkip: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Day.page).systemBarsPadding()) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 24.dp, bottom = 24.dp)) {
            Column(Modifier.padding(horizontal = Gutter), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.clip(RoundedCornerShape(12.dp)).background(Tokens.Colors.tileBlue).padding(10.dp)) {
                    Glyph(R.drawable.ic_sym_plug, Day.onInk, 28.dp)
                }
                Text(stringResource(R.string.here_optin_title), style = DayType.title1, color = Day.ink, modifier = Modifier.padding(top = 8.dp))
                Text(stringResource(R.string.here_optin_body), style = DayType.body, color = Day.ink2)
            }
            Gap(20.dp)
            DayCard {
                PromiseLine(R.drawable.ic_sym_plug, Tokens.Colors.tileGreen, R.string.here_optin_once)
                RowDivider(TileInset)
                PromiseLine(R.drawable.ic_sym_place, Tokens.Colors.tileBlue, R.string.here_optin_block)
                RowDivider(TileInset)
                PromiseLine(R.drawable.ic_sym_lock, Tokens.Colors.tileGrey, R.string.here_optin_never_shared)
            }
            Gap(24.dp)
            ActionStack {
                InkButton(stringResource(R.string.here_optin_allow), onClick = onAllow, modifier = Modifier.fillMaxWidth())
                TextAction(stringResource(R.string.here_optin_skip), onClick = onSkip, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun PromiseLine(icon: Int, color: androidx.compose.ui.graphics.Color, text: Int) {
    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        IconTile(icon, color)
        Text(stringResource(text), style = DayType.subhead, color = Day.ink2, modifier = Modifier.weight(1f))
    }
}

/** The words for each state, also used as the value on the Settings row. */
fun whereStateRes(s: WhereState): Int = when (s) {
    WhereState.ON -> R.string.here_state_on
    WhereState.APPROXIMATE -> R.string.here_state_approx
    WhereState.OFF -> R.string.here_state_off
    WhereState.BLOCKED -> R.string.here_state_blocked
}

/** Reads the live state: the choice, the grant, and whether the system would still show its prompt. */
fun readWhereState(ctx: Context, wanted: Boolean, asked: Boolean): WhereState {
    val activity = ctx.findActivity()
    val canPrompt = activity == null || LOCATION_PERMISSIONS.any { activity.shouldShowRequestPermissionRationale(it) }
    return LocationAccess.state(wanted, LocationAccess.granted(ctx), asked, canPrompt)
}

/**
 * Settings, "Where I charge". [wanted] / [setWanted] are the person's choice; [asked] says the system prompt was shown
 * before. The state is read again each time the screen comes back from the system's app settings.
 */
@Composable
fun WhereIChargeScreen(wanted: () -> Boolean, asked: () -> Boolean, setWanted: (Boolean) -> Unit, markAsked: () -> Unit) {
    val ctx = LocalContext.current
    var state by remember { mutableStateOf(readWhereState(ctx, wanted(), asked())) }
    val refresh = { state = readWhereState(ctx, wanted(), asked()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh() }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { setWanted(true); refresh() }
    WhereIChargeContent(
        state = state,
        onToggle = { on ->
            when {
                !on -> { setWanted(false); refresh() }
                state == WhereState.BLOCKED -> openAppSettings(ctx)
                LocationAccess.granted(ctx) != app.outage.here.LocationGrant.NONE -> { setWanted(true); refresh() }
                else -> { markAsked(); ask.launch(LOCATION_PERMISSIONS) }
            }
        },
        onOpenSettings = { openAppSettings(ctx) },
    )
}

/** Stateless, for the screenshot test. */
@Composable
fun WhereIChargeContent(state: WhereState, onToggle: (Boolean) -> Unit, onOpenSettings: () -> Unit) {
    val on = state == WhereState.ON || state == WhereState.APPROXIMATE
    FeaturePage(R.string.settings_where_charge) {
        PageText(stringResource(R.string.here_optin_body))
        Gap()
        DayCard {
            SwitchRow(stringResource(R.string.here_toggle_label), checked = on, tile = R.drawable.ic_sym_plug to Tokens.Colors.tileBlue, onChange = onToggle)
            RowDivider(TileInset)
            DayRow(stringResource(R.string.here_status_label), tile = R.drawable.ic_sym_my_location to Tokens.Colors.tileGrey, value = stringResource(whereStateRes(state)))
            if (state == WhereState.BLOCKED || state == WhereState.APPROXIMATE) {
                RowDivider(TileInset)
                DayRow(stringResource(R.string.here_open_settings), tile = R.drawable.ic_sym_settings to Tokens.Colors.tileGrey, chevron = true, onClick = onOpenSettings)
            }
        }
        GroupFooter(stringResource(if (state == WhereState.APPROXIMATE) R.string.here_footer_approx else R.string.here_footer))
    }
}

/** Settings, "Extra clues": one switch, on by default. */
@Composable
fun ExtraCluesScreen(isOn: () -> Boolean, setOn: (Boolean) -> Unit) {
    var on by remember { mutableStateOf(isOn()) }
    ExtraCluesContent(on) { on = it; setOn(it) }
}

@Composable
fun ExtraCluesContent(on: Boolean, onChange: (Boolean) -> Unit) {
    FeaturePage(R.string.settings_extra_clues) {
        DayCard {
            SwitchRow(stringResource(R.string.clues_toggle_label), checked = on, tile = R.drawable.ic_sym_insights to Tokens.Colors.tileIndigo, onChange = onChange)
        }
        GroupFooter(stringResource(R.string.clues_footer))
    }
}

/** The system page for this app, where a blocked permission is turned back on. */
fun openAppSettings(ctx: Context) {
    val i = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { ctx.startActivity(i) }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
