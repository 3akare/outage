package app.outage.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import app.outage.R
import app.outage.alarm.AlarmState
import app.outage.map.CellState
import app.outage.places.PlaceLabel
import app.outage.places.PlacePreset
import app.outage.places.PlaceStatus
import app.outage.places.PlaceStatusView
import app.outage.places.SavedPlace
import app.outage.sensor.SensorKind
import app.outage.sensor.SensorState
import app.outage.shell.AreaStatus
import app.outage.shell.HomeUiState
import app.outage.shell.StatusLevel
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * My places on the JVM (ADR 0059, ADR 0065): Now with three places in different states, the first-visit nudge, Settings >
 * Your places, one place's page and the "What's this place?" step. PNGs go to docs/visual like the other screenshots.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class MyPlacesScreenshotTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private fun save(name: String) {
        rule.waitForIdle()
        val view = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bmp))
        val dir = File("../../../docs/visual").also { it.mkdirs() }
        val file = File(dir, "android-$name.png")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(file.length() > 5_000)
    }

    private val now = System.currentTimeMillis()
    private val places = listOf(
        SavedPlace("work1", PlacePreset.WORK, null, "88754e6499fffff", "Ikoyi-Obalende, Eti-Osa", alerts = true, synced = true),
        SavedPlace("mum12", PlacePreset.PARENTS, null, "88754e649bfffff", "Ojodu, Ikeja", alerts = true, synced = true),
        SavedPlace("shop1", null, "Aunty Bisi's shop", "88754e6491fffff", "Oke-Ira, Eti-Osa", alerts = false, synced = true),
        SavedPlace("gym01", PlacePreset.SCHOOL, null, "88754e6493fffff", "Ilasamaja, Mushin", alerts = true, synced = true),
    )
    private val view = PlaceStatusView(
        mapOf(
            places[0].cell to PlaceStatus(CellState.CONFIRMED, now - 95 * 60_000L, false),
            places[1].cell to PlaceStatus(CellState.NORMAL, null, false),
            places[2].cell to PlaceStatus(CellState.NO_DATA, null, false),
            places[3].cell to PlaceStatus(CellState.RESTORED, now - 40 * 60_000L, false),
        ),
        loaded = true,
    )
    private val home = HomeUiState(
        sensor = SensorState(SensorKind.ARMED),
        area = AreaStatus(StatusLevel.NORMAL, now - 120_000),
        ageMinutes = 2, offline = false, todayPowerHours = 14.5, alarm = AlarmState.OFF, simulated = false,
    )

    @Test
    fun now_with_places() {
        rule.setContent {
            OutageTheme {
                DayPage {
                    LargeTitle("Yaba, Lagos Mainland", supporting = stringResource(R.string.now_your_spot), top = 20.dp)
                    HomeContent(home, {}, {}, {}, hasSpot = true, places = {
                        YourPlacesSection(places.take(3), view, now, showNudge = false, onOpen = {}, onAdd = {}, onEdit = {}, onDismissNudge = {})
                    })
                }
            }
        }
        save("now-places")
    }

    @Test
    fun now_first_visit_nudge() {
        rule.setContent {
            OutageTheme {
                DayPage {
                    LargeTitle("Yaba, Lagos Mainland", supporting = stringResource(R.string.now_your_spot), top = 20.dp)
                    HomeContent(home, {}, {}, {}, hasSpot = true, places = {
                        YourPlacesSection(emptyList(), PlaceStatusView.Empty, now, showNudge = true, onOpen = {}, onAdd = {}, onEdit = {}, onDismissNudge = {})
                    })
                }
            }
        }
        save("now-places-nudge")
    }

    @Test
    fun settings_your_places() {
        rule.setContent {
            OutageTheme {
                CompositionLocalProvider(LocalBack provides {}) {
                    MyPlacesList(
                        spot = SpotState("88754e64dffffff", "Yaba, Lagos Mainland"), places = places.take(3),
                        blocked = null, followProblem = null, homeMessage = null,
                        onChangeHome = {}, onOpen = {}, onBell = { _, _ -> }, onAdd = {}, below = {},
                    )
                }
            }
        }
        save("places-settings")
    }

    @Test
    fun settings_full_list_without_push() {
        rule.setContent {
            OutageTheme {
                CompositionLocalProvider(LocalBack provides {}) {
                    MyPlacesList(
                        spot = SpotState("88754e64dffffff", "Yaba, Lagos Mainland"), places = places,
                        blocked = app.outage.net.FollowResult.NO_SERVER, followProblem = null, homeMessage = null,
                        onChangeHome = {}, onOpen = {}, onBell = { _, _ -> }, onAdd = {}, below = {},
                    )
                }
            }
        }
        save("places-settings-full")
    }

    @Test
    fun place_page() {
        rule.setContent {
            OutageTheme {
                PlaceEditPage(places[0], blocked = null, problem = null, followProblem = null, onRename = {}, onMove = {}, onAlerts = {}, onRemove = {}, onBack = {})
            }
        }
        save("place-page")
    }

    @Test
    fun label_step() {
        rule.setContent {
            OutageTheme {
                PlaceLabelStep(
                    areaName = "Ikoyi-Obalende, Eti-Osa", initial = PlaceLabel.Preset(PlacePreset.WORK), error = null,
                    saveText = stringResource(R.string.places_save), onSave = {}, onBack = {}, onChangeArea = null,
                )
            }
        }
        save("places-label-step")
    }
}
