package technology.tiny.quack.app

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import technology.tiny.quack.kit.PhoneNetwork
import technology.tiny.quack.kit.Vault

/** What the phone knows about its networks. */
class AndroidNetwork(private val context: Context) : PhoneNetwork {
    override val isOnline: Boolean
        get() {
            val net = context.getSystemService(ConnectivityManager::class.java) ?: return true
            // A Wi-Fi without the internet still reaches a dashboard at home.
            return net.getNetworkCapabilities(net.activeNetwork ?: return false)?.let { has ->
                listOf(NetworkCapabilities.TRANSPORT_WIFI, NetworkCapabilities.TRANSPORT_CELLULAR, NetworkCapabilities.TRANSPORT_ETHERNET, NetworkCapabilities.TRANSPORT_VPN).any(has::hasTransport)
            } ?: false
        }
    override val mayReachLocal: Boolean get() = LocalNetwork.allowed(context)
}

/**
 * Asks for one of Android's permissions and waits for the answer:
 *
 *     if (Permit.ask(Manifest.permission.CAMERA)) …
 *
 * After a second no Android answers by itself without asking. [isFinal] is true then: say where the person finds the switch.
 */
object Permit {
    private var launcher: ActivityResultLauncher<Array<String>>? = null
    private var waiting: CompletableDeferred<Unit>? = null
    private var window: Activity? = null

    fun has(context: Context, permission: String): Boolean = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    fun has(permission: String): Boolean = window?.let { has(it, permission) } ?: false
    /** Android no longer asks for it, however often the app does. Only its settings help then. */
    fun isFinal(permission: String): Boolean {
        val here = window ?: return false
        return Vault.defaults["refused $permission"] != null && !has(here, permission) && !here.shouldShowRequestPermissionRationale(permission)
    }
    /** Remembers a no. Without it [isFinal] cannot tell "never asked" from "never again". */
    private fun refused(permission: String) { Vault.defaults["refused $permission"] = "yes" }

    /** False without a window to ask in. Call it on the main thread. */
    suspend fun ask(vararg permissions: String): Boolean {
        val context = window ?: return false
        if (permissions.all { has(context, it) }) return true
        // One question at a time.
        while (true) (waiting ?: break).await()
        val answer = CompletableDeferred<Unit>().also { waiting = it }
        (launcher ?: return false.also { done() }).launch(arrayOf(*permissions))
        answer.await()
        permissions.filterNot { has(context, it) }.forEach(::refused)
        return permissions.all { has(context, it) }
    }
    private fun done() { waiting?.complete(Unit); waiting = null }

    /** The window calls this in `onCreate`, and [leave] when it goes. */
    internal fun enter(activity: ComponentActivity) {
        window = activity
        launcher = activity.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { done() }
    }
    internal fun leave(activity: ComponentActivity) { if (window === activity) { window = null; launcher = null; done() } }
}
