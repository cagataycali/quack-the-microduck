package technology.tiny.quack.wear

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest

/**
 * A watch saves power by leaving Wi-Fi and mobile data off while it can go through the phone, and it takes its time to
 * switch them on. While the app is open and the phone is not there, this asks for them, so that Stop has its way ready.
 */
class WatchNetwork(context: Context, private val came: () -> Unit) {
    private val system = context.getSystemService(ConnectivityManager::class.java)
    private var asked: ConnectivityManager.NetworkCallback? = null

    fun want(on: Boolean) {
        if (on == (asked != null)) return
        val before = asked
        if (before != null) { asked = null; runCatching { system.unregisterNetworkCallback(before) }; return }
        val request = NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI).addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR).build()
        val callback = object : ConnectivityManager.NetworkCallback() { override fun onAvailable(network: Network) = came() }
        // Some watches refuse it to apps. Then the system decides alone, a little later.
        if (runCatching { system.requestNetwork(request, callback) }.isSuccess) asked = callback
    }
}
