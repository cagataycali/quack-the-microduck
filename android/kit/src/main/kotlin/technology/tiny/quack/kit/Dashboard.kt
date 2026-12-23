package technology.tiny.quack.kit

import java.util.concurrent.ConcurrentHashMap
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** A paired dashboard, and this phone's key to it. */
data class Dashboard(
    val url: HttpUrl,
    val token: String,
    val id: String = "",
    /** The name the owner gave this phone. */
    val name: String = "",
    /** The dashboard's own name. */
    val dashboard: String = "Quack",
) : Writes {
    val isDemo: Boolean get() = id == "demo" && token.isEmpty()
    /** Holds the key: only for the vault and the watch. */
    override val json: JSON get() = json("url" to url.toString(), "token" to token, "id" to id, "name" to name, "dashboard" to dashboard)
    /** Never the key. */
    override fun toString(): String = "$dashboard at $url"

    companion object : Reads<Dashboard> {
        /** The built-in pretend dashboard. Nothing leaves the phone. */
        val demo = Dashboard("https://demo.quack.invalid".toHttpUrl(), "", "demo", "Demo", "Demo flock")
        override fun read(json: JSON): Dashboard? = Dashboard(
            json["url"].string?.toHttpUrlOrNull() ?: return null, json["token"].string ?: return null,
            json["id"].string ?: "", json["name"].string ?: "", json["dashboard"].string ?: "Quack",
        )
    }
}

/** What the dashboard's QR code says: `quack://pair?url=<origin>&code=<code>`. */
data class PairingLink(val url: HttpUrl, val code: String) {
    companion object {
        /** `PairingLink("quack://pair?…")`, or null when the text is no complete and safe pairing link. */
        operator fun invoke(text: String): PairingLink? {
            val parts = parts(text) ?: return null
            if (parts.host != "pair") return null
            val origin = parts.queryParameter("url") ?: return null
            val code = parts.queryParameter("code")?.takeIf { it.isNotEmpty() && it.length <= 100 } ?: return null
            val url = origin.toHttpUrlOrNull()?.takeIf { it.username.isEmpty() && it.password.isEmpty() } ?: return null
            // The key travels with every request, so only a private network may go without encryption.
            return if (url.isHttps || isLocal(url.host)) PairingLink(url, code) else null
        }
        /** The parts of a `quack://` link. OkHttp takes web addresses apart, and nothing else differs. */
        internal fun parts(text: String): HttpUrl? {
            val link = text.trim()
            if (!link.startsWith("quack://", ignoreCase = true)) return null
            return ("https" + link.drop(5).replace("+", "%2B")).toHttpUrlOrNull()
        }
        fun isLocal(host: String): Boolean {
            if (host == "localhost" || host.endsWith(".local")) return true
            val n = host.split(".").map { it.toIntOrNull()?.takeIf { part -> part in 0..255 } ?: return false }
            if (n.size != 4) return false
            return n[0] == 127 || n[0] == 10 || n[0] == 192 && n[1] == 168 || n[0] == 172 && n[1] in 16..31
        }
    }
}

/** Small values that stay on this phone. Safe from every thread. Null removes one. */
interface Defaults {
    operator fun get(key: String): String?
    operator fun set(key: String, value: String?)
}
fun Defaults.json(key: String): JSON = this[key]?.let(JSON::parse) ?: JSON.Null
fun <T : Any> Defaults.read(key: String, kind: Reads<T>): T? = json(key).read(kind)
fun Defaults.keep(key: String, value: Writes?) { this[key] = value?.json?.line }

/** For tests, and until the app has said where to keep things. */
class MemoryDefaults : Defaults {
    private val all = ConcurrentHashMap<String, String>()
    override fun get(key: String): String? = all[key]
    override fun set(key: String, value: String?) { if (value == null) all.remove(key) else all[key] = value }
}

/**
 * Where the key lives, and the small shared settings and last known state that widgets read. The app names its own at
 * launch, before anything else: `Vault.phone = …`. Everybody then uses `Vault.load()` and `Vault.defaults`.
 */
interface Vault {
    /** The paired dashboard with its key, or null. */
    fun load(): Dashboard?
    /** Null forgets it. False when it could not be kept. */
    fun save(dashboard: Dashboard?): Boolean
    val defaults: Defaults

    companion object : Vault {
        @Volatile var phone: Vault = MemoryVault()
        override fun load(): Dashboard? = phone.load()
        override fun save(dashboard: Dashboard?): Boolean = phone.save(dashboard)
        override val defaults: Defaults get() = phone.defaults
    }
}
class MemoryVault : Vault {
    @Volatile private var kept: Dashboard? = null
    override fun load(): Dashboard? = kept
    override fun save(dashboard: Dashboard?): Boolean { kept = dashboard; return true }
    override val defaults: Defaults = MemoryDefaults()
}
