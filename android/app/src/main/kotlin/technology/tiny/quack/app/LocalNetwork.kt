package technology.tiny.quack.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.net.Inet6Address
import java.net.InetAddress
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull
import technology.tiny.quack.kit.PairingLink
import technology.tiny.quack.kit.Vault
import technology.tiny.quack.look.Theme
import technology.tiny.quack.onboarding.NextButton
import technology.tiny.quack.onboarding.OtherButton

/**
 * From Android 17 the person decides whether an app may reach devices in the home network. Without a yes a connection
 * just stays silent. Android's own question speaks of "nearby devices", so the app says the reason before it.
 *
 *     if (LocalNetwork.allow(link.url.host)) …connect…      true at once before Android 17 and for dashboards elsewhere
 */
object LocalNetwork {
    internal class Question(val refused: Boolean) { val answer = CompletableDeferred<Boolean>() }
    internal var question by mutableStateOf<Question?>(null); private set

    private val permission: String? get() = if (Build.VERSION.SDK_INT >= 37) Manifest.permission.ACCESS_LOCAL_NETWORK else null
    fun allowed(context: Context): Boolean = permission?.let { Permit.has(context, it) } ?: true

    /** Asks when `host` is at home and nobody has said yes yet. After two no's only Android's settings help, and it leads there. */
    suspend fun allow(host: String): Boolean {
        val permission = permission ?: return true
        if (Permit.has(permission) || !isHome(host)) return true
        question?.let { return it.answer.await() }
        val asked = Question(refused = Permit.isFinal(permission))
        question = asked
        val goes = asked.answer.await()
        question = null
        if (!goes || asked.refused) return Permit.has(permission)
        return Permit.ask(permission)
    }
    /** The dashboard is at home, and nobody has said yes yet. */
    internal suspend fun isMissing(host: String): Boolean = permission?.let { !Permit.has(it) && isHome(host) } ?: false
    /** The app asks by itself once. After that the person taps the bar above the tabs. */
    internal suspend fun allowOnce(host: String) {
        if (Vault.defaults[ASKED] != null) return
        if (permission != null && isHome(host)) { Vault.defaults[ASKED] = "yes"; allow(host) }
    }
    /** The home router may also give a dashboard with a public name an address at home. */
    private suspend fun isHome(host: String): Boolean {
        if (host == "localhost" || host.startsWith("127.")) return false
        if (PairingLink.isLocal(host)) return true
        // Looking up a name cannot be interrupted, so nobody waits for it longer than this.
        val found = AppModel.shared.scope.async(Dispatchers.IO) { runCatching { InetAddress.getAllByName(host).toList() }.getOrDefault(emptyList()) }
        return withTimeoutOrNull(2000) { found.await() }.orEmpty().any {
            it.isSiteLocalAddress || it.isLinkLocalAddress || it is Inet6Address && it.address[0].toInt() and 0xFE == 0xFC
        }
    }
    private const val ASKED = "askedLocalNetwork"
}

/** Part of the root view. */
@Composable
internal fun LocalNetworkView() {
    val question = LocalNetwork.question ?: return
    val context = LocalContext.current
    Sheet({ question.answer.complete(false) }, if (question.refused) "Quack may not use your network" else "Your dashboard is on your own network") { close ->
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
            Text(
                if (question.refused) "Open Permissions there and allow Nearby devices for Quack."
                else "Quack connects to a dashboard on your own network. Android asks for this as “nearby devices”.",
                style = MaterialTheme.typography.bodyLarge, color = Theme.sub,
            )
        }
        Column(Modifier.padding(horizontal = 24.dp).padding(top = 20.dp, bottom = 12.dp), Arrangement.spacedBy(8.dp)) {
            if (question.refused) NextButton("Open Settings", icon = "gear") {
                close { question.answer.complete(true) }
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
            } else NextButton("Continue") { close { question.answer.complete(true) } }
            OtherButton("Not now") { close { question.answer.complete(false) } }
        }
    }
}
