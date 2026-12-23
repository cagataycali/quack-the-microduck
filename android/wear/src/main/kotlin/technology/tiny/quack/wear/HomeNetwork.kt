package technology.tiny.quack.wear

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import java.net.Inet6Address
import java.net.InetAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import technology.tiny.quack.kit.PairingLink
import technology.tiny.quack.kit.Vault

/**
 * From Android 17 the person decides whether an app may reach devices in the home network. Without a yes the watch only
 * gets to a dashboard there through the phone, and its own Stop would not arrive. So it asks once, before that matters.
 */
@Composable
fun HomeNetwork() {
    if (Build.VERSION.SDK_INT < 37) return
    val model = LocalWatch.current
    val context = LocalContext.current
    val host = model.host
    var asking by remember { mutableStateOf(false) }
    val system = rememberLauncherForActivityResult(RequestPermission()) { model.scope.launch { model.refresh() } }
    LaunchedEffect(host) {
        val missing = context.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED
        if (host != null && missing && Vault.defaults[ASKED] != host && isHome(host)) { Vault.defaults[ASKED] = host; asking = true }
    }
    WatchQuestion(asking, "Quack connects to a dashboard on your own network. Android asks for this as “nearby devices”.", "Continue", { asking = false }) {
        system.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
    }
}
private const val ASKED = "askedLocalNetwork"

/** The home router may also give a dashboard with a public name an address at home. */
private suspend fun isHome(host: String): Boolean = when {
    host == "localhost" || host.startsWith("127.") -> false
    PairingLink.isLocal(host) -> true
    else -> withContext(Dispatchers.IO) { runCatching { InetAddress.getAllByName(host).toList() }.getOrDefault(emptyList()) }
        .any { it.isSiteLocalAddress || it.isLinkLocalAddress || it is Inet6Address && it.address[0].toInt() and 0xFE == 0xFC }
}
