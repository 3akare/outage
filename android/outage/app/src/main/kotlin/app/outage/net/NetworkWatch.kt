package app.outage.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities

/**
 * Calls [onBack] when the phone gets a working internet connection again (offline to online), so the Outbox uploads
 * at once (event-ingest R9.5). Uses the default-network callback, which needs only ACCESS_NETWORK_STATE (a normal
 * permission, already declared). Runs while the process lives; the sensor's foreground service keeps it alive.
 * https://developer.android.com/reference/android/net/ConnectivityManager#registerDefaultNetworkCallback(android.net.ConnectivityManager.NetworkCallback)
 */
class NetworkWatch(context: Context, private val onBack: () -> Unit) {
    private val manager = context.applicationContext.getSystemService(ConnectivityManager::class.java)
    private val edge = OnlineEdge()
    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            val online = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            if (edge.offer(online)) onBack()
        }

        override fun onLost(network: Network) {
            edge.offer(false)
        }
    }

    /** False when the system refused the callback (it then stays off; the timer retries still run). */
    fun start(): Boolean = try {
        manager?.registerDefaultNetworkCallback(callback) != null
    } catch (_: RuntimeException) {
        false
    }

    fun stop() {
        runCatching { manager?.unregisterNetworkCallback(callback) }
    }
}

/**
 * Pure: true only on an offline-to-online change. The first report counts as a change only when it is offline
 * followed by online, so registering while already online does not fire, and repeated "online" reports fire once.
 */
class OnlineEdge {
    private var last: Boolean? = null

    @Synchronized
    fun offer(online: Boolean): Boolean {
        val before = last
        last = online
        return online && before == false
    }
}
