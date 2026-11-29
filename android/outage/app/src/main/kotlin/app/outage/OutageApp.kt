package app.outage

import android.app.Application
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.outage.log.AreaOutageSync
import app.outage.log.FileOutageCache
import app.outage.log.LogRecorder
import app.outage.log.LogStore
import app.outage.log.LogStores
import app.outage.log.PowerLogService
import app.outage.map.AreaMapSources
import app.outage.map.FileMapCache
import app.outage.map.MapHttp
import android.content.Intent
import android.provider.Settings
import androidx.compose.runtime.Composable
import app.outage.net.IngestApi
import app.outage.net.SensorOutbox
import app.outage.here.Here
import app.outage.ui.ExtraCluesScreen
import app.outage.ui.SettingsItems
import app.outage.ui.WhereIChargeScreen
import app.outage.ui.readWhereState
import app.outage.ui.whereStateRes
import app.outage.net.PushHost
import app.outage.onboarding.OnboardingFacts
import app.outage.onboarding.OnboardingFlow
import app.outage.places.PlacePick
import app.outage.places.PlacesAssets
import app.outage.places.SpotUpgrade
import app.outage.ui.AlarmSettingsScreen
import app.outage.ui.FollowSection
import app.outage.ui.PermissionsScreen
import app.outage.ui.SelfTestScreen
import app.outage.ui.SpotState
import app.outage.map.AreaMapSource
import app.outage.places.MyPlacesController
import app.outage.places.MyPlacesHub
import app.outage.places.PlacePreset
import app.outage.places.PlaceStatusLoader
import app.outage.places.PrefsMyPlacesBox
import app.outage.places.PrefsPlacesDeleteCells
import app.outage.places.PushPlaceFollowClient
import app.outage.ui.AddPlaceFlow
import app.outage.ui.MyPlacesScreen
import app.outage.ui.PLACES_KEY
import app.outage.ui.addPlaceKey
import app.outage.net.PrefsCredentials
import app.outage.net.UploadDriver
import app.outage.net.UrlConnectionPost
import app.outage.sensor.Sensor
import app.outage.shell.AreaStatusSync
import app.outage.shell.PrefsFollowedArea
import app.outage.shell.ShellGraph
import app.outage.ui.BatterySetupScreen
import app.outage.ui.DemoViewModel
import app.outage.ui.FeatureRegistry
import app.outage.ui.JudgeScreen
import app.outage.ui.loadReplayAsset
import app.outage.telemetry.PrefsTelemetryConsent
import app.outage.telemetry.TelemetryDriver
import app.outage.ui.SensorToggleScreen
import app.outage.ui.MapScreen
import app.outage.ui.PowerLogScreen
import app.outage.ui.PowerLogViewModel
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val PENDING_BACKFILL = 500

class OutageApp : Application() {
    lateinit var graph: ShellGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = ShellGraph(this)
        app.outage.alarm.ChannelSetup.ensure(this)
        registerPowerLog()
        registerHere()
        registerMap()
        registerSensor()
        forgetHomeWatch()
        registerJudgeMode()
        registerAlarmAndSpot()
        // A server delete that failed earlier is retried here, off the main thread (R5.3). After registerSensor,
        // which registers the server half.
        if (graph.store.pendingServerDelete) Thread { graph.deletes.retryPending() }.start()
        // Feature packages register their screens and delete functions on `graph.features` and
        // `graph.deletes` here, as they are built. Nothing else starts at app start (R1.4).
    }

    private lateinit var logStore: LogStore
    private lateinit var mapSource: AreaMapSource

    /**
     * Power Log (spec power-log): the log database, sensor events into the log, the Power Log screen.
     * Opens nothing at start.
     */
    private fun registerPowerLog() {
        logStore = LogStores.get(this)
        val recorder = LogRecorder(
            store = logStore,
            onChange = {},
            onDetectionPlug = { Sensor.get(this).onDetectionPlug() },
            queueReport = { Sensor.get(this).recordReport() != null },
        )
        // Every process that builds the sensor writes its events into the log (power-log R1). Events still waiting in the
        // Outbox are read back first, so a gap while the process was dead is filled; duplicates are ignored by key.
        Sensor.onCreated = { sensor ->
            runCatching { recorder.onSensorEvents(sensor.getPendingEvents(PENDING_BACKFILL)) }
            sensor.addListener(recorder::onSensorEvent)
        }
        val outageCache = FileOutageCache(File(filesDir, "outages"))
        val sync = if (BuildConfig.API_BASE.isNotBlank()) AreaOutageSync(BuildConfig.API_BASE, logStore, outageCache) else null
        val service = PowerLogService(logStore, recorder, sync, cell = { graph.onboarding.load()?.cell })

        graph.todayPowerHours = { service.load().todayWatchedPowerHours }
        graph.features.register(
            FeatureRegistry.LOG,
            R.string.log_title,
            {
                val vm: PowerLogViewModel = viewModel(factory = viewModelFactory { initializer { PowerLogViewModel(service) } })
                PowerLogScreen(vm)
            },
            null,
        )
        // Delete-my-data (power-log R1.6): the log and its settings, the cached area outages and the
        // share picture an older version may have cached.
        graph.deletes.register("power_log") {
            logStore.clear()
            outageCache.clear()
            File(cacheDir, "share").deleteRecursively()
        }
    }

    /**
     * Sensor and upload (sensor-android, station-mode, event-ingest task 10). The sensor itself is built lazily on first
     * use, off the main thread. Upload runs only with a Worker address (ADR 0024) and only once a cell is chosen.
     */
    private fun registerSensor() {
        val credentials = PrefsCredentials(this)
        val onboarding = graph.onboarding
        val io = Executors.newSingleThreadExecutor()
        var upload: UploadDriver? = null
        val prefs = getSharedPreferences("sensor_switch", MODE_PRIVATE)
        val consent = PrefsTelemetryConsent(this)
        graph.deletes.register("telemetry_consent") { consent.clear() }
        graph.sensorStarter = {
            if (prefs.getBoolean("on", true)) io.execute {
                val sensor = Sensor.get(this)
                sensor.start()
                // A start while unplugged changes the phase without an event; tell visible screens to read again.
                app.outage.sensor.SensorPulse.bump()
                // Opening the app also sends anything waiting, at once (the driver exists from the first start).
                upload?.retryNow()
                if (upload == null && BuildConfig.API_BASE.isNotBlank()) {
                    // ADR 0063: each event carries the cell fixed when it was recorded (where the phone was charging) and
                    // its clues; the home spot is only the fallback for events with no stamp.
                    val here = Here.get(this)
                    val outbox = SensorOutbox(sensor, here, onCellUsed = credentials::rememberCell) { onboarding.load()?.cell }
                    upload = UploadDriver(IngestApi(BuildConfig.API_BASE, UrlConnectionPost), credentials, sensor, outbox)
                        .also { d -> here.onSettled = { d.nudge() }; d.start() }
                    // Events queued while offline go out as soon as the internet is back, not after the retry delay.
                    app.outage.net.NetworkWatch(this) { upload?.retryNow() }.start()
                    // Daily anonymous diagnostics, only with the user's opt-in (field-telemetry R1.1).
                    TelemetryDriver(this, IngestApi(BuildConfig.API_BASE, UrlConnectionPost), credentials, sensor, consent).start()
                }
            }
        }
        graph.features.register("battery", R.string.settings_battery, { BatterySetupScreen() }, null)
        graph.features.register(
            "sensor",
            R.string.settings_sensor,
            {
                SensorToggleScreen({ prefs.getBoolean("on", true) }) { on ->
                    prefs.edit().putBoolean("on", on).apply()
                    if (on) graph.sensorStarter() else io.execute { Sensor.peek()?.stop(); app.outage.sensor.SensorPulse.bump() }
                }
            },
            null,
        )
        graph.sensorState = { Sensor.peek()?.state() }
        graph.deletes.register("sensor") { Sensor.get(this).deleteAllData() }
        graph.deletes.register("alarm") { app.outage.alarm.AlarmHost.get(this).deleteAll() }
        graph.alarmState = { app.outage.alarm.AlarmHost.get(this).state() }
        if (BuildConfig.API_BASE.isNotBlank()) {
            val api = IngestApi(BuildConfig.API_BASE, UrlConnectionPost)
            // Saved places may hold follows in other areas (ADR 0065); their cells are listed so those rows go too.
            val placeCells = PrefsPlacesDeleteCells(this)
            graph.deletes.registerServer {
                val id = credentials.installId()
                val token = credentials.token()
                if (id == null || token == null) true.also { placeCells.clear() }
                else api.delete(id, token, (credentials.cells() + placeCells.read()).distinct())
                    .also { ok -> if (ok) { credentials.clear(); placeCells.clear() } }
            }
        }
    }

    /**
     * "Where I charge" and the extra clues (ADR 0063). The recorder hears every sensor event of the process, like the Power
     * Log, and fixes each event's cell (a location read once at plug-in, turned into a block, or the home spot) and the
     * Wi-Fi and movement clues of an unplug. Two Settings rows; delete-my-data clears its table and choices.
     */
    private fun registerHere() {
        val prefs = Here.prefs(this)
        Here.spot = { graph.onboarding.load()?.cell }
        val previous = Sensor.onCreated
        Sensor.onCreated = { sensor ->
            previous(sensor)
            val here = Here.get(this)
            sensor.addListener(here::onEvent)
        }
        val setWhere: (Boolean) -> Unit = { on ->
            prefs.wanted = on
            if (!on) Thread { Here.get(this).forgetSession() }.start()
            // Restart the sensor service with (or without) the location type; the app is in the foreground now.
            graph.sensorStarter()
        }
        graph.chargePlaceChoice = { wanted -> if (wanted) prefs.asked = true; setWhere(wanted) }
        graph.settingsValue = { ctx, key ->
            when (key) {
                SettingsItems.WHERE_CHARGE -> whereStateRes(readWhereState(ctx, prefs.wanted, prefs.asked))
                SettingsItems.EXTRA_CLUES -> if (prefs.clues) R.string.here_state_on else R.string.here_state_off
                else -> null
            }
        }
        graph.features.register(
            SettingsItems.WHERE_CHARGE,
            R.string.settings_where_charge,
            { WhereIChargeScreen({ prefs.wanted }, { prefs.asked }, setWhere) { prefs.asked = true } },
            null,
        )
        graph.features.register(SettingsItems.EXTRA_CLUES, R.string.settings_extra_clues, { ExtraCluesScreen({ prefs.clues }) { prefs.clues = it } }, null)
        graph.deletes.register("here") {
            Here.get(this).clearAll()
            prefs.clear()
        }
    }

    /**
     * Home Watch was removed (ADR 0055). Its two preference files (saved pairs, pair ids awaiting a server delete) are
     * dropped off the main thread. Safe on every start: deleting a missing file does nothing.
     * https://developer.android.com/reference/android/content/Context#deleteSharedPreferences(java.lang.String)
     */
    private fun forgetHomeWatch() {
        Thread {
            deleteSharedPreferences("home_watch")
            deleteSharedPreferences("home_watch_pending_delete")
        }.start()
    }

    /**
     * Judge mode (demo-mode task 6): reads only the bundled replay asset, writes nothing, so it has no delete function.
     * Opens from the first screen and from Settings.
     */
    private fun registerJudgeMode() {
        graph.features.register(FeatureRegistry.JUDGE, R.string.demo_home_title, {
            val vm: DemoViewModel = viewModel(factory = viewModelFactory { initializer { DemoViewModel({ loadReplayAsset(this@OutageApp) }) } })
            JudgeScreen(vm, onLeave = { graph.goBack() })
        }, null)
    }

    /**
     * Light Alarm settings, notification permission, spot, follow and charger test screens (alerts-and-light-alarm task 8,
     * onboarding tasks 5 to 7). Each is opened from Settings or a Home card. Push is off without Firebase config (ADR 0036).
     */
    private fun registerAlarmAndSpot() {
        val credentials = PrefsCredentials(this)
        val push = PushHost.get(this)
        val openBatteryList = {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        val alarmScreen: @Composable () -> Unit = { AlarmSettingsScreen({ credentials.installId() != null }, openBatteryList) }
        graph.features.register("alarm_settings", R.string.settings_alarm, alarmScreen, null)
        graph.features.register(FeatureRegistry.ALARM, R.string.alarm_title, alarmScreen, null)
        graph.features.register("notifications", R.string.settings_notifications, { PermissionsScreen() }, null)
        graph.features.register("self_test", R.string.settings_self_test, { SelfTestScreen() }, null)
        val places = registerMyPlaces(push)
        graph.features.register(
            PLACES_KEY,
            R.string.settings_followed_area,
            {
                MyPlacesScreen(
                    current = {
                        val r = graph.onboarding.load()
                        SpotState(r?.cell, r?.areaName, SpotUpgrade.needsRepick(r, PlacesAssets.cachedPlaces()))
                    },
                    saveHome = { pick -> saveSpot(push, pick) },
                    controller = places.controller,
                    below = { spot -> FollowSection(spot) },
                )
            },
            null,
        )
        graph.deletes.register("follow") { push.deleteLocal() }

        // First run picks the spot by local government and ward (ADR 0056): no position is ever read.
        graph.saveSpot = { pick -> saveSpot(push, pick) }

        // Upgrade from the nine-area map: a saved Lagos land cell gets its "Ward, LGA" name. Parsing the places is the only
        // work, off the main thread, and it warms the cache the spot picker and the map search use.
        Thread {
            val places = PlacesAssets.places(this) ?: return@Thread
            runCatching { SpotUpgrade.run(graph.onboarding, places) }
        }.start()
    }

    /**
     * My places (ADR 0065): Home plus up to four more cells, each with its own alerts, saved in `my_places`. Their power is
     * read from the same map source as the Map tab. The add flow is a feature screen so Now can open it with a quick label.
     */
    private fun registerMyPlaces(push: PushHost): MyPlacesHub {
        val box = PrefsMyPlacesBox(this)
        val controller = MyPlacesController(
            box, PushPlaceFollowClient(push),
            homeCell = { graph.onboarding.load()?.cell },
            homeFollowedCell = { push.store.read()?.cell },
        )
        push.placeCells = { controller.list().filter { it.alerts }.map { it.cell } }
        val hub = MyPlacesHub(controller, PlaceStatusLoader(mapSource), { box.nudgeDismissed }, { box.nudgeDismissed = it })
        graph.myPlaces = hub
        for (preset in listOf<PlacePreset?>(null) + PlacePreset.entries) {
            graph.features.register(addPlaceKey(preset), R.string.places_add, {
                AddPlaceFlow(controller, preset, onDone = { hub.dismissNudge(); graph.goBack() }, onExit = { graph.goBack() })
            }, null)
        }
        // Delete-my-data: the server rows of followed places go with the install's delete call, so their cells are kept
        // aside until the server confirms (real builds only; a demo build has no server).
        val deleteCells = PrefsPlacesDeleteCells(this)
        graph.deletes.register("my_places") {
            if (BuildConfig.API_BASE.isNotBlank()) deleteCells.add(controller.serverCells())
            hub.clearLocal()
        }
        return hub
    }

    /**
     * Stores the cell and "Ward, LGA" only (O2, ADR 0056). No postcode is kept: the old prefix, if any, is cleared. A follow
     * on the old cell moves to the new one.
     */
    private fun saveSpot(push: PushHost, pick: PlacePick): Boolean {
        val flow = OnboardingFlow.open(graph.onboarding, OnboardingFacts(notificationsOk = true, fullScreenOk = true, batteryExempt = false))
        if (!flow.changeSpot(pick.cell, pick.areaName, null)) return false
        // Home now sits on a saved place's hexagon: that place is the same box, so it goes (its unfollow runs before Home's follow).
        graph.myPlaces?.controller?.let { c -> c.list().firstOrNull { it.cell == pick.cell }?.let { c.remove(it.id) } }
        val old = push.store.read()
        if (old != null && old.cell != pick.cell) push.follow(old.copy(cell = pick.cell)) { }
        // The saved state belonged to the old spot; Now asks the Worker about the new one.
        graph.areaCache.clear()
        graph.areaSync?.reset()
        return true
    }

    /** Area map (spec app-map-insights). History is the Power Log screen, registered in [registerPowerLog] (ADR 0057). */
    private fun registerMap() {
        val cache = FileMapCache(File(filesDir, "map"))
        val followed = PrefsFollowedArea(this)
        val source = AreaMapSources.choose(BuildConfig.API_BASE, cache, demoData = { PlacesAssets.demoData(this) }) { url -> withContext(Dispatchers.IO) { MapHttp.get(url) } }
        mapSource = source
        graph.features.register(FeatureRegistry.AREA, R.string.nav_home, { MapScreen(source, followed, spotCell = { graph.onboarding.load()?.cell }, myPlaces = graph.myPlaces) }, null)
        graph.deletes.register("map_cache") { cache.clear(); app.outage.ui.MapSession.clear() }
        // Now shows the Worker's state for the user's own cell (real builds only; a demo build has no Worker address).
        if (BuildConfig.API_BASE.isNotBlank()) {
            graph.areaSync = AreaStatusSync(
                BuildConfig.API_BASE, cell = { graph.onboarding.load()?.cell },
                save = { graph.areaCache.save(it) }, clear = { graph.areaCache.clear() },
            )
        }
        graph.deletes.register("followed_area") { followed.clear() }
    }
}
