package technology.tiny.quack.app

import android.os.Bundle
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import technology.tiny.quack.QuackApp
import technology.tiny.quack.call.LiveSession
import technology.tiny.quack.call.VoiceSession
import technology.tiny.quack.kit.API
import technology.tiny.quack.kit.Consent
import technology.tiny.quack.kit.Dashboard
import technology.tiny.quack.kit.Drive
import technology.tiny.quack.kit.DriveShelf
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.Glance
import technology.tiny.quack.kit.PairingLink
import technology.tiny.quack.kit.QuackError
import technology.tiny.quack.kit.Remote
import technology.tiny.quack.kit.Settings
import technology.tiny.quack.kit.Sharing
import technology.tiny.quack.kit.Vault
import technology.tiny.quack.kit.permit
import technology.tiny.quack.kit.words
import technology.tiny.quack.settings.AppPreferences
import technology.tiny.quack.system.SystemLink
import technology.tiny.quack.talk.ChatModel

/** The live flock and the driving of the paired dashboard, for everything inside the tabs. */
val LocalFlock = compositionLocalOf<Flock> { error("Only inside the tabs, where a dashboard is paired") }
val LocalDrive = compositionLocalOf<Drive> { error("Only inside the tabs, where a dashboard is paired") }

/**
 * What the whole app shares: the paired dashboard, its live flock, driving, and where the person is.
 * There is one, made when the first screen opens. Use it on the main thread.
 */
class AppModel private constructor() {
    enum class Phase { active, inactive, background }
    data class Toast(val text: String, val bad: Boolean = false, val id: UUID = UUID.randomUUID())

    /** For work that goes on when a screen closes. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var dashboard by mutableStateOf<Dashboard?>(null); private set
    var flock by mutableStateOf<Flock?>(null); private set
    var drive by mutableStateOf<Drive?>(null); private set
    val chat = ChatModel()
    val voice = VoiceSession()
    val session = LiveSession()
    /** Favourite expressions, sounds, moves and combinations. The Duck and Drive tabs show the same ones. */
    val shelf = DriveShelf(Vault.defaults)
    /** `GET /api/config`: sounds, lights, reach and the agent's permissions. Reloaded with [loadSettings]. */
    var settings by mutableStateOf<Settings?>(null)
    var tab by mutableStateOf(AppPreferences.first)
    private val paths = Screen.tabs.associateWith(::TabPath)
    /** A short message at the top of the screen. */
    var toast by mutableStateOf<Toast?>(null); private set
    /** A scanned or tapped pairing link, waiting for the onboarding. */
    var pairing by mutableStateOf<PairingLink?>(null)
    /** Lets the phone tap back at the hand. The window sets it while there is one. */
    var feel: (() -> Unit)? = null
    /** A screen is shown, so the app is connected. */
    var visible by mutableStateOf(false); private set

    /** Reasons to stay connected in the background, such as a voice call. */
    var awake: Set<String> = emptySet()
        set(value) { field = value; if (value.isEmpty() && !visible) flock?.stop() else if (value.isNotEmpty()) flock?.start() }
    val keepsAwake: Boolean get() = awake.isNotEmpty()

    init {
        val address = Args.string("dashboard")?.toHttpUrlOrNull()
        when {
            Args.bool("demo") -> connect(Dashboard.demo, save = false)
            address != null -> connect(Dashboard(address, Args.string("token").orEmpty()), save = false)
            !Args.bool("fresh") -> Vault.load()?.let { connect(it, save = false) }
        }
        Screen.named(Args.string("screen"))?.let(::go)
        // A pairing link, also over a running flock.
        pairing = Args.string("onboarding")?.let { PairingLink(if (it in setOf("shortcuts", "controls") && dashboard != null) "quack://pair?url=https://duck.example.com&code=abc" else it) }
    }

    // Dashboard

    fun connect(dashboard: Dashboard, save: Boolean = true) {
        letGo()
        if (save) Vault.save(dashboard)
        val flock = Flock(API(dashboard), CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate), Vault.defaults["lastDuck"])
        this.dashboard = dashboard; this.flock = flock; drive = Drive(flock, AppPreferences.speed); settings = null
        Remote.shared = flock
        // Before the window is shown, and without one, nobody needs the link yet. `active` starts it then.
        if (visible || keepsAwake) flock.start()
        scope.launch { loadSettings() }
    }
    /** Forgets the dashboard on this phone. The owner can also remove the phone under Settings → Phones there. */
    fun disconnect() {
        voice.stop(); session.stop()
        letGo()
        Vault.save(null); Glance.clear(); Consent.phone.forget(); Vault.defaults["lastDuck"] = null
        dashboard = null; flock = null; drive = null; settings = null; Remote.shared = null
        SystemLink.wipe(QuackApp.shared)
        tab = Screen.duck
    }
    /** Pages that were open belong to the dashboard before. */
    private fun letGo() { flock?.run { stop(); scope.cancel() }; paths.values.forEach(TabPath::home) }

    suspend fun loadSettings() {
        val flock = flock ?: return
        for (wait in listOf(0L, 1000, 3000, 8000)) {
            delay(wait)
            val found = try { flock.api.settings() } catch (e: CancellationException) { throw e } catch (_: Exception) { continue }
            // Another dashboard may have been chosen in the meantime.
            if (this.flock === flock) settings = found
            return
        }
    }
    fun active(phase: Phase) {
        when (phase) {
            Phase.active -> {
                visible = true
                // Started before the phone was first unlocked, the key could not be read yet.
                if (flock == null && !Args.bool("fresh")) Vault.load()?.let { connect(it, save = false) }
                scope.launch {
                    // It connects meanwhile: only a dashboard at home needs the answer, and it tries again by itself.
                    flock?.start()
                    dashboard?.takeIf { !it.isDemo }?.let { LocalNetwork.allowOnce(it.url.host) }
                    if (visible) flock?.start()
                    askWhatWasWanted()
                }
            }
            Phase.inactive -> drive?.release()
            Phase.background -> { visible = false; if (!keepsAwake) flock?.stop() }
        }
    }

    // Getting around

    fun path(tab: Screen): TabPath = paths.getValue(tab)
    fun go(screen: Screen) {
        tab = screen.tab
        if (screen != screen.tab) path(tab).show(screen)
    }
    fun show(duck: String?) {
        flock?.show(duck)
        if (duck != null) Vault.defaults["lastDuck"] = duck
    }
    /** quack://pair?…, quack://open/<screen> and quack://duck/<id>/<screen> */
    fun open(url: String) {
        PairingLink(url)?.let { pairing = it; return }
        val link = android.net.Uri.parse(url)
        if (link.scheme != "quack") return
        val parts = link.pathSegments.orEmpty()
        when (link.host) {
            "open" -> Screen.named(parts.firstOrNull())?.let(::go)
            "duck" -> {
                parts.firstOrNull()?.let(::show)
                go(Screen.named(parts.getOrNull(1)) ?: Screen.duck)
            }
        }
    }
    /** The system ended the app in the background, and the person comes back to where they were. */
    fun keep(to: Bundle) {
        to.putString("tab", tab.name)
        for ((tab, path) in paths) to.putStringArray("path " + tab.name, path.screens.map { it.name }.toTypedArray())
    }
    fun restore(from: Bundle) {
        tab = Screen.named(from.getString("tab")) ?: return
        for ((tab, path) in paths) path.restore(from.getStringArray("path " + tab.name).orEmpty().mapNotNull(Screen::named))
    }

    // Doing things

    fun say(text: String, bad: Boolean = false) {
        if (text.isEmpty()) return
        val said = Toast(text, bad)
        toast = said
        scope.launch { delay(if (bad) 5000 else 2500); if (toast == said) toast = null }
    }
    fun hush() { toast = null }
    /** Runs something and shows what the dashboard answered, or why it failed. */
    fun attempt(quiet: Boolean = false, job: suspend () -> String) {
        scope.launch {
            try { val text = sharing(job); if (!quiet) say(text) } catch (e: CancellationException) { throw e } catch (e: Exception) { say(e.words, bad = true) }
        }
    }
    /** One command to the chosen ducks: `model.send("sound", mapOf("name" to "chirp"))`. */
    fun send(action: String, params: Map<String, Any?> = emptyMap(), quiet: Boolean = false, to: (Duck) -> Boolean = Duck::ready) {
        val flock = flock ?: return
        attempt(quiet) { flock.send(action, params, to = to) }
    }
    fun stopAll() {
        val flock = flock ?: return
        attempt { flock.halt() }
        if (AppPreferences.haptics) feel?.invoke()
    }

    // Asking first. See AskFirst.kt.

    /**
     * Runs something that may go to an AI service. When it says "ask first", this asks, and after a yes runs it again.
     * A no is like a cancel: nobody needs a message about their own answer.
     */
    suspend fun <T> sharing(job: suspend () -> T): T = try { job() } catch (e: QuackError.AskFirst) {
        if (!allows(e.sharing)) throw CancellationException("The person said no")
        job()
    }
    suspend fun allows(sharing: Sharing, note: String = ""): Boolean {
        val dashboard = dashboard ?: return false
        val yes = AskFirst.shared.ask(sharing, note) ?: return false
        if (yes) Consent.phone.allow(sharing, dashboard) else Consent.phone.answered()
        return yes
    }
    /** A shortcut, a widget or the assistant wanted to send something a moment ago and said "Open Quack first". */
    private suspend fun askWhatWasWanted() {
        val flock = flock ?: return
        val kind = Consent.phone.wanted() ?: return
        try { flock.api.permit(kind); Consent.phone.answered() } catch (e: QuackError.AskFirst) { if (allows(e.sharing)) say("Allowed. Now ask again.") } catch (e: CancellationException) { throw e } catch (_: Exception) {}
    }

    companion object { val shared: AppModel by lazy { AppModel() } }
}
