package app.outage.here

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.CancellationSignal
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import app.outage.places.PlacesAssets
import app.outage.sensor.AndroidSensorClock
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The person's choices for ADR 0063, in private SharedPreferences. "Where I charge" is off until they say Allow; the
 * extra clues are on by default and can be turned off in Settings.
 */
class HerePrefs(context: Context) : HereSettings {
    private val ctx = context.applicationContext
    private val prefs = ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    /** The person said yes to "Count my phone where I charge it". The permission may still be missing. */
    var wanted: Boolean
        get() = prefs.getBoolean(KEY_WANTED, false)
        set(v) { prefs.edit().putBoolean(KEY_WANTED, v).apply() }

    /** The system prompt has been shown at least once (so "denied and no rationale" means blocked). */
    var asked: Boolean
        get() = prefs.getBoolean(KEY_ASKED, false)
        set(v) { prefs.edit().putBoolean(KEY_ASKED, v).apply() }

    var clues: Boolean
        get() = prefs.getBoolean(KEY_CLUES, true)
        set(v) { prefs.edit().putBoolean(KEY_CLUES, v).apply() }

    override fun locationOn(): Boolean = wanted && LocationAccess.granted(ctx) != LocationGrant.NONE
    override fun cluesOn(): Boolean = clues

    fun clear() = prefs.edit().clear().apply()

    companion object {
        const val NAME = "here_prefs"
        private const val KEY_WANTED = "where_wanted"
        private const val KEY_ASKED = "where_asked"
        private const val KEY_CLUES = "clues"
    }
}

enum class LocationGrant { FINE, COARSE, NONE }

/** What Settings shows for "Where I charge". */
enum class WhereState { ON, APPROXIMATE, OFF, BLOCKED }

object LocationAccess {
    fun granted(ctx: Context): LocationGrant = when {
        ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED -> LocationGrant.FINE // privacy-guard:allow ADR 0063
        ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED -> LocationGrant.COARSE
        else -> LocationGrant.NONE
    }

    /** Pure: the Settings state from the choice, the grant, and whether the system would still show its prompt. */
    fun state(wanted: Boolean, grant: LocationGrant, asked: Boolean, canPrompt: Boolean): WhereState = when {
        !wanted -> WhereState.OFF
        grant == LocationGrant.FINE -> WhereState.ON
        grant == LocationGrant.COARSE -> WhereState.APPROXIMATE
        asked && !canPrompt -> WhereState.BLOCKED
        else -> WhereState.OFF
    }
}

/**
 * One position, read once when charging starts (ADR 0063). `LocationManager` only, no Play services. A recent last-known
 * fix (2 minutes) answers at once; otherwise `getCurrentLocation` (API 30+) or `requestSingleUpdate` (26 to 29), with a
 * 20 s limit. Every call is guarded: no permission, a provider that is off, or a `SecurityException` all give null.
 * https://developer.android.com/reference/android/location/LocationManager#getCurrentLocation(java.lang.String,%20android.os.CancellationSignal,%20java.util.concurrent.Executor,%20java.util.function.Consumer%3Candroid.location.Location%3E)
 * https://developer.android.com/reference/android/location/LocationManager#requestSingleUpdate(java.lang.String,%20android.location.LocationListener,%20android.os.Looper)
 */
class AndroidLocator(context: Context) {
    private val ctx = context.applicationContext
    private val main = Handler(Looper.getMainLooper())

    @SuppressLint("MissingPermission") // checked by LocationAccess.granted just before; SecurityException is caught
    fun request(onResult: (Fix?) -> Unit) {
        val done = AtomicBoolean(false)
        val finish: (Location?) -> Unit = { loc -> if (done.compareAndSet(false, true)) onResult(loc?.let(::toFix)) }
        val grant = LocationAccess.granted(ctx)
        val lm = ctx.getSystemService(LocationManager::class.java)
        if (grant == LocationGrant.NONE || lm == null) return finish(null)
        try {
            val providers = buildList {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(LocationManager.FUSED_PROVIDER)
                add(LocationManager.NETWORK_PROVIDER)
                if (grant == LocationGrant.FINE) add(LocationManager.GPS_PROVIDER)
            }.filter { p -> runCatching { lm.isProviderEnabled(p) }.getOrDefault(false) }
            if (providers.isEmpty()) return finish(null)
            val nowNs = SystemClock.elapsedRealtimeNanos()
            val recent = providers.mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }
                .filter { nowNs - it.elapsedRealtimeNanos in 0..RECENT_NS && FixPolicy.usable(toFix(it)) }
                .minByOrNull { it.accuracy }
            if (recent != null) return finish(recent)
            val provider = providers.first()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val cancel = CancellationSignal()
                lm.getCurrentLocation(provider, cancel, fixExecutor) { loc -> finish(loc) }
                main.postDelayed({ if (!done.get()) { runCatching { cancel.cancel() }; finish(null) } }, TIMEOUT_MS)
            } else {
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) = finish(location)
                    @Deprecated("API 29 and lower still call it") override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
                    override fun onProviderEnabled(provider: String) {}
                    override fun onProviderDisabled(provider: String) { finish(null) }
                }
                @Suppress("DEPRECATION") lm.requestSingleUpdate(provider, listener, Looper.getMainLooper())
                main.postDelayed({ if (!done.get()) { runCatching { lm.removeUpdates(listener) }; finish(null) } }, TIMEOUT_MS)
            }
        } catch (e: SecurityException) {
            finish(null)
        } catch (e: RuntimeException) {
            finish(null)
        }
    }

    private fun toFix(l: Location): Fix {
        val mock = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) l.isMock else @Suppress("DEPRECATION") l.isFromMockProvider
        return Fix(l.latitude, l.longitude, if (l.hasAccuracy()) l.accuracy else null, mock)
    }

    private companion object {
        const val TIMEOUT_MS = 20_000L
        const val RECENT_NS = 120_000_000_000L
        val fixExecutor: java.util.concurrent.Executor by lazy { Executors.newSingleThreadExecutor { r -> Thread(r, "here-fix").apply { isDaemon = true } } }
    }
}

/**
 * Watches whether the phone is on Wi-Fi, while the sensor service runs (ADR 0063). Only the times the connection came
 * and went are kept, for a minute, in memory: no network name, no address. ACCESS_NETWORK_STATE is a normal permission.
 * https://developer.android.com/reference/android/net/ConnectivityManager#registerNetworkCallback(android.net.NetworkRequest,%20android.net.ConnectivityManager.NetworkCallback)
 */
object WifiWatch {
    private val changes = ArrayDeque<WifiChange>()
    private var before = false
    private val networks = HashSet<Network>()
    private var callback: ConnectivityManager.NetworkCallback? = null
    @Volatile var onChange: () -> Unit = {}

    @Synchronized
    fun start(ctx: Context) {
        if (callback != null) return
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = changed(network, true)
            override fun onLost(network: Network) = changed(network, false)
        }
        try {
            val req = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
            cm.registerNetworkCallback(req, cb)
            callback = cb
        } catch (e: RuntimeException) {
            // SecurityException or too many callbacks: no Wi-Fi clue, nothing else changes.
        }
    }

    @Synchronized
    fun stop(ctx: Context) {
        val cb = callback ?: return
        runCatching { ctx.getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb) }
        callback = null
        networks.clear()
        changes.clear()
        before = false
    }

    private fun changed(network: Network, up: Boolean) {
        synchronized(this) {
            val was = networks.isNotEmpty()
            if (up) networks += network else networks -= network
            val now = networks.isNotEmpty()
            if (was != now) {
                val t = SystemClock.elapsedRealtime()
                changes.addLast(WifiChange(t, now))
                while (changes.size > 1 && t - changes.first().atMs > KEEP_MS) before = changes.removeFirst().connected
            }
        }
        runCatching { onChange() }
    }

    /** Null when not watching. */
    @Synchronized
    fun history(): WifiHistory? = if (callback == null) null else WifiHistory(before, changes.toList())

    private const val KEEP_MS = 60_000L
}

/**
 * About 12 s of accelerometer after an unplug, at `SENSOR_DELAY_NORMAL`, then unregistered (ADR 0063). Only the
 * magnitudes are kept, in memory, until [MotionClassifier] reduces them to STILL or MOVED. No permission is needed for
 * the accelerometer. Stops early once the phone is clearly moving.
 * https://developer.android.com/reference/android/hardware/SensorManager#registerListener(android.hardware.SensorEventListener,%20android.hardware.Sensor,%20int,%20android.os.Handler)
 */
class MotionSampler(context: Context) {
    private val ctx = context.applicationContext

    fun start(onResult: (MotionClue?) -> Unit): Boolean {
        val sm = ctx.getSystemService(SensorManager::class.java) ?: return false
        val acc = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return false // privacy-guard:allow ADR 0063: 12 s, reduced to STILL/MOVED
        val handler = Handler(thread.looper)
        val startedAt = SystemClock.elapsedRealtime()
        val mags = ArrayList<Double>(80)
        val done = AtomicBoolean(false)
        lateinit var listener: SensorEventListener
        fun finish(clue: MotionClue?) {
            if (!done.compareAndSet(false, true)) return
            runCatching { sm.unregisterListener(listener) }
            onResult(clue)
        }
        listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (SystemClock.elapsedRealtime() - startedAt < MotionClassifier.SETTLE_MS) return
                mags += MotionClassifier.magnitude(event.values[0], event.values[1], event.values[2])
                if (MotionClassifier.clearlyMoved(mags)) finish(MotionClue.MOVED)
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        val ok = try { sm.registerListener(listener, acc, SensorManager.SENSOR_DELAY_NORMAL, handler) } catch (e: RuntimeException) { false }
        if (!ok) return false
        handler.postDelayed({ finish(MotionClassifier.classify(mags)) }, MotionClassifier.SETTLE_MS + MotionClassifier.SAMPLE_MS)
        return true
    }

    private companion object {
        val thread: HandlerThread by lazy { HandlerThread("here-motion").apply { start() } }
    }
}

/** The real probes. */
class AndroidHereProbes(context: Context) : HereProbes {
    private val locator = AndroidLocator(context)
    private val motion = MotionSampler(context)
    private val timer = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "here").apply { isDaemon = true } }

    override fun requestFix(onResult: (Fix?) -> Unit) = locator.request { fix -> timer.execute { onResult(fix) } }
    override fun wifi(): WifiHistory? = WifiWatch.history()
    override fun startMotion(onResult: (MotionClue?) -> Unit): Boolean = motion.start { clue -> timer.execute { onResult(clue) } }
    override fun schedule(delayMs: Long, block: () -> Unit) {
        timer.schedule({ runCatching(block) }, delayMs, TimeUnit.MILLISECONDS)
    }
}

/**
 * One recorder per process (ADR 0063). [spot] is the home spot (`onboarding.load()?.cell`), set by the app. The Lagos cell
 * outlines are parsed on first use, off the main thread (the fix callback runs on the "here" thread).
 */
object Here {
    @Volatile private var instance: HereRecorder? = null
    @Volatile private var prefs: HerePrefs? = null
    @Volatile var spot: () -> String? = { null }
    @Volatile private var locator: CellLocator? = null

    /** Whether the sensor service currently runs with the location type, so a fix can be read in the background. */
    @Volatile var serviceHasLocation: Boolean = false

    fun prefs(ctx: Context): HerePrefs = prefs ?: synchronized(this) { prefs ?: HerePrefs(ctx).also { prefs = it } }

    fun get(ctx: Context): HereRecorder = instance ?: synchronized(this) {
        instance ?: run {
            val app = ctx.applicationContext
            val clock = AndroidSensorClock(app)
            HereRecorder(
                store = SqliteHereStore(app),
                clock = { SystemClock.elapsedRealtime() },
                boot = { clock.bootCount() },
                spot = { spot() },
                settings = prefs(app),
                probes = AndroidHereProbes(app),
                locator = { locator(app) },
            ).also { r ->
                instance = r
                WifiWatch.onChange = { r.onWifiChanged() }
            }
        }
    }

    private fun locator(ctx: Context): CellLocator? = locator ?: synchronized(this) {
        locator ?: PlacesAssets.geo(ctx)?.let { CellLocator(it.cells) }?.also { locator = it }
    }

    /** True when the service should run with the location type: the person opted in and a location permission is granted. */
    fun wantsServiceLocation(ctx: Context): Boolean = prefs(ctx).locationOn()
}
