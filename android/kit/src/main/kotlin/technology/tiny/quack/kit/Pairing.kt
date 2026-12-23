package technology.tiny.quack.kit

import java.net.InetSocketAddress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** What a scanned, pasted or typed text turned out to be. People point the camera at all kinds of codes. */
sealed class ScannedCode {
    data class Link(val link: PairingLink) : ScannedCode()
    /** The address of a page, perhaps of the dashboard itself, but not a pairing code. */
    data class Page(val host: String) : ScannedCode()
    /** A pairing link to a public address without encryption. The key would travel in the open. */
    data class Open(val host: String) : ScannedCode()
    /** The start of a pairing link; the rest is missing. */
    data object Cut : ScannedCode()
    data object Other : ScannedCode()

    /** What to do instead, or null for a pairing link. */
    val advice: String?
        get() = when (this) {
            is Link -> null
            is Page -> "That is the address $host, not a pairing code. On your dashboard, open Settings → Phones and choose Pair a phone."
            is Open -> "$host does not use https, so the phone's key would not be safe on the way. Open your dashboard at its https address."
            Cut -> "Part of this link is missing. Copy it again with Copy link on the dashboard."
            Other -> "That is not a Quack code. It appears on your dashboard under Settings → Phones."
        }

    companion object {
        private val space = Regex("\\s+")
        /** `ScannedCode(text)` */
        operator fun invoke(text: String): ScannedCode {
            // A copied link may come with words around it, such as a message it was sent in.
            val word = text.split(space).firstOrNull { it.startsWith("quack:", ignoreCase = true) } ?: return page(text.trim())?.let(::Page) ?: Other
            PairingLink(word)?.let { return Link(it) }
            val parts = PairingLink.parts(word)
            val url = parts?.queryParameter("url")?.toHttpUrlOrNull()
            return if (url != null && !url.isHttps && !parts.queryParameter("code").isNullOrEmpty()) Open(url.host) else Cut
        }
        private fun page(text: String): String? {
            if (text.startsWith("http://", ignoreCase = true) || text.startsWith("https://", ignoreCase = true)) return text.toHttpUrlOrNull()?.host
            if ('.' !in text || space.containsMatchIn(text)) return null
            return "https://$text".toHttpUrlOrNull()?.host?.takeIf { '.' in it }
        }
    }
}

/** Why pairing did not work, in words that say what to do next. */
sealed class PairingProblem(val title: String, val advice: String) : Exception(advice, null, false, false) {
    /** The code works once and for five minutes. */
    data object Used : PairingProblem(
        "This code no longer works", "A code can be used once, within five minutes. Choose Pair a phone on your dashboard again and scan the new code.",
    )
    data object TooMany : PairingProblem("Too many attempts", "The dashboard takes a short break after many attempts. Wait a minute, then try again.")
    /** Something answered, but not as a dashboard that can pair phones. */
    data class NotQuack(val host: String) : PairingProblem(
        "That is not a Quack dashboard", "$host answered, but it cannot pair phones. Check the address, and update the dashboard if it is an older one.",
    )
    /** The address works, but the dashboard behind it does not run. */
    data class Down(val host: String) : PairingProblem("The dashboard is not running", "$host answers, but the dashboard behind it does not. Start it, then try again.")
    data class Unreachable(val host: String) : PairingProblem(
        "The dashboard cannot be reached",
        if (PairingLink.isLocal(host.substringBefore(":"))) "$host did not answer. The dashboard must be running, and this phone must be on the same network."
        else "$host did not answer. Check that the dashboard is running and that this phone is online.",
    )
    data object Offline : PairingProblem("You are offline", "Connect to Wi‑Fi or mobile data, then try again. The code still works for a few minutes.")
    /** The person said no to devices on the local network. Android calls that permission "Nearby devices". */
    data class LocalNetwork(val host: String) : PairingProblem(
        "Quack may not use your network", "$host is on your own network. Allow Nearby devices for Quack in Settings, then try again.",
    )
    /** The code was not used up, so the same one may still work. */
    val canRetry: Boolean get() = this != Used && this !is NotQuack
    final override fun toString(): String = title
}

/** What only the phone knows about its network. The app names its own at launch: `PhoneNetwork.phone = …`. */
interface PhoneNetwork {
    val isOnline: Boolean
    /** From Android 17 the person decides about it (`ACCESS_LOCAL_NETWORK`). Without a yes a connection just stays silent. */
    val mayReachLocal: Boolean

    companion object { @Volatile var phone: PhoneNetwork? = null }
}

val PairingLink.host: String get() = url.host
/** The host, with its port when that is not the usual one. */
val PairingLink.place: String get() = if (url.port == HttpUrl.defaultPort(url.scheme)) url.host else "${url.host}:${url.port}"
val PairingLink.isLocal: Boolean get() = PairingLink.isLocal(url.host)

/** Trades the code for this phone's key. A claim that arrives uses the code up, so call it once per tap. Throws [PairingProblem]. */
suspend fun PairingLink.claim(transport: Transport? = null): Dashboard {
    val api = API(Dashboard(url, ""), transport)
    val request = api.request("/api/phones/claim", method = "POST", body = json("code" to code).line.encodeToByteArray(), timeout = 15.0)
    val answer = try { api.transport.data(request) } catch (e: CancellationException) { throw e } catch (_: Exception) { throw PairingProblem.Unreachable(place) }
    val said = JSON.parse(answer.data) ?: JSON.Null
    // Another server also says 404, but not in the dashboard's words.
    val detail = said["detail"].string
    throw when (answer.status) {
        200 -> {
            val token = said["token"].string
            if (!token.isNullOrEmpty()) return Dashboard(url, token, said["id"].string ?: "", said["name"].string ?: "", said["dashboard"].string ?: "Quack")
            PairingProblem.NotQuack(place)
        }
        404 -> if (detail != null && detail != "Not Found") PairingProblem.Used else PairingProblem.NotQuack(place)
        410, 422 -> PairingProblem.Used
        429 -> PairingProblem.TooMany
        in 500..999 -> PairingProblem.Down(place)
        else -> PairingProblem.NotQuack(place)
    }
}

/** What lies between this phone and a dashboard. */
enum class PairingPath { ready, offline, denied, silent }
/** Opens a bare connection and says why it fails. */
suspend fun PairingLink.path(within: Double): PairingPath {
    val phone = PhoneNetwork.phone
    if (isLocal && phone?.mayReachLocal == false) return PairingPath.denied
    val time = (within * 1000).toLong().coerceIn(1, 60_000)
    val socket = java.net.Socket()
    val open = CompletableDeferred<Boolean>()
    // Looking up a name cannot be interrupted, so nobody waits for the thread that does it.
    background.launch(Dispatchers.IO) {
        open.complete(runCatching { socket.use { it.connect(InetSocketAddress(host, url.port), time.toInt()) } }.isSuccess)
    }
    val ready = try { withTimeoutOrNull(time) { open.await() } } finally { background.launch(Dispatchers.IO) { runCatching { socket.close() } } }
    return if (ready == true) PairingPath.ready else if (phone?.isOnline == false) PairingPath.offline else PairingPath.silent
}
