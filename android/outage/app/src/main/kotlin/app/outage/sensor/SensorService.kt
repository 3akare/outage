package app.outage.sensor

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import app.outage.MainActivity
import app.outage.R

/**
 * The primary driver (ADR 0032, station-mode design section 6): a `specialUse` foreground service with dynamic
 * `ACTION_POWER_CONNECTED` / `ACTION_POWER_DISCONNECTED` receivers. These broadcasts reach only context-registered
 * receivers since Android 8, which is why the service exists. It also sends an ARMED heartbeat every 10 minutes while
 * armed (station-mode R5), and returns `START_STICKY` so the OS restarts it after a kill.
 * https://developer.android.com/reference/android/content/Intent#ACTION_POWER_DISCONNECTED
 * https://developer.android.com/develop/background-work/services/fgs/service-types#special-use
 * https://developer.android.com/reference/android/app/Service#startForeground(int,%20android.app.Notification,%20int)
 */
class SensorService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var registered = false
    private var notification: Notification? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            val input = when (intent.action) {
                Intent.ACTION_POWER_CONNECTED -> Input.PowerConnected
                Intent.ACTION_POWER_DISCONNECTED -> Input.PowerDisconnected
                else -> return
            }
            val pending = goAsync()
            Thread {
                try { Sensor.get(ctx).handle(input) } finally { pending.finish() }
            }.start()
        }
    }

    private val heartbeat = object : Runnable {
        override fun run() {
            val ctx = this@SensorService
            Thread { Sensor.get(ctx).handle(Input.Heartbeat) }.start()
            main.postDelayed(this, HEARTBEAT_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.sensor_channel), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, SensorService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, CHANNEL)
            .setContentTitle(getString(R.string.sensor_notification_title))
            .setContentText(getString(R.string.sensor_notification_body))
            .setSmallIcon(R.drawable.ic_sensor_armed)
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, getString(R.string.sensor_notification_stop), stop).build())
            .build()
        notification = n
        goForeground(n)
        // ADR 0063: the Wi-Fi drop clue. Only connection times, in memory; a normal permission.
        app.outage.here.WifiWatch.start(this)
        if (!registered) {
            val filter = IntentFilter().apply { addAction(Intent.ACTION_POWER_CONNECTED); addAction(Intent.ACTION_POWER_DISCONNECTED) }
            // System broadcasts; NOT_EXPORTED keeps other apps out.
            // https://developer.android.com/reference/android/content/Context#registerReceiver(android.content.BroadcastReceiver,%20android.content.IntentFilter,%20int)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            else registerReceiver(receiver, filter)
            registered = true
        }
        val sensor = Sensor.get(this)
        sensor.setReceiverActive(true)
        // The plug may have changed while no receiver listened: feed the current state once.
        Thread { sensor.handle(if (sensor.onDetectionPlug()) Input.PowerConnected else Input.PowerDisconnected) }.start()
        main.postDelayed(heartbeat, HEARTBEAT_MS)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            Thread { Sensor.get(this).stop() }.start()
            return START_NOT_STICKY
        }
        // ADR 0063: every start from the app (it is in the foreground then) brings the service type in line with the
        // person's choice: add the location type after they allowed it, or after a restart from the background left it
        // out (on Android 11 to 13 that restart does not throw, it just reads no location, so this runs every time).
        val n = notification
        if (n != null && (app.outage.here.Here.wantsServiceLocation(this) || app.outage.here.Here.serviceHasLocation)) {
            runCatching { goForeground(n) }
        }
        return START_STICKY
    }

    /**
     * Starts (or updates) the foreground service. `specialUse` always (API 34+); `location` too when the person opted in to
     * "Where I charge" and a location permission is granted (ADR 0063), so the one fix at plug-in can be read while the app
     * is in the background, without background location. Android 14+ refuses the location type unless the app may use
     * location right now (started from the foreground); a start from boot or a sticky restart then throws
     * `SecurityException`, and the service runs as `specialUse` only (the session falls back to the home spot) until the
     * app is next opened.
     * https://developer.android.com/develop/background-work/services/fgs/service-types#location
     * https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start#wiu-restrictions
     */
    private fun goForeground(n: Notification) {
        val wantLocation = runCatching { app.outage.here.Here.wantsServiceLocation(this) }.getOrDefault(false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val base = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
            if (wantLocation) {
                try {
                    startForeground(NOTIFICATION_ID, n, base or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
                    app.outage.here.Here.serviceHasLocation = true
                    return
                } catch (e: SecurityException) {
                    // Not allowed to use location from here: fall through to specialUse only.
                } catch (e: IllegalArgumentException) {
                    // A type the manifest does not declare (should not happen): same fallback.
                }
            }
            startForeground(NOTIFICATION_ID, n, base)
            app.outage.here.Here.serviceHasLocation = false
        } else {
            // API 26 to 28 have no service types; a foreground service may read location while it runs.
            startForeground(NOTIFICATION_ID, n)
            app.outage.here.Here.serviceHasLocation = wantLocation
        }
    }

    /** API 35. `specialUse` has no time limit today; if one is ever applied, stop cleanly and record it (station-mode R6.4). */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Sensor.get(this).receiverBlocked("FGS_TIMEOUT")
        stopSelf()
    }

    override fun onDestroy() {
        main.removeCallbacks(heartbeat)
        app.outage.here.WifiWatch.stop(this)
        app.outage.here.Here.serviceHasLocation = false
        if (registered) runCatching { unregisterReceiver(receiver) }
        registered = false
        Sensor.get(this).setReceiverActive(false)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL = "sensor"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_STOP = "app.outage.sensor.STOP"
        /** station-mode design decision 5: 10 minutes, so three missed beats stay under the 30-minute silence limit (T7). */
        const val HEARTBEAT_MS = 600_000L

        /**
         * Returns null when started, or `FGS_START_BLOCKED` when Android refused a start from the background.
         * https://developer.android.com/reference/android/app/ForegroundServiceStartNotAllowedException (API 31+)
         */
        fun start(ctx: Context): String? = try {
            ctx.startForegroundService(Intent(ctx, SensorService::class.java))
            null
        } catch (e: IllegalStateException) {
            // ForegroundServiceStartNotAllowedException (API 31+) extends IllegalStateException.
            "FGS_START_BLOCKED"
        } catch (e: SecurityException) {
            "FGS_START_DENIED"
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, SensorService::class.java))
        }
    }
}
