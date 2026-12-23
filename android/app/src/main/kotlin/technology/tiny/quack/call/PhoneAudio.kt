package technology.tiny.quack.call

import android.Manifest
import android.content.Context
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import technology.tiny.quack.QuackApp
import technology.tiny.quack.app.Permit
import technology.tiny.quack.kit.AudioPlayout
import technology.tiny.quack.kit.Clock

/**
 * The phone's microphone and speaker, shared by a voice call and a live session. It is open exactly as long as somebody
 * uses it, and comes back by itself after a phone call, another app, or headphones that come and go.
 * Use it on the main thread.
 */
internal class PhoneAudio private constructor(val context: Context) {
    sealed interface Change {
        /** Somebody else has the sound for now. */
        class Held(val why: String) : Change
        data object Back : Change
        class Failed(val why: String) : Change
    }
    class User(val hears: Hears, val speaker: AudioPlayout?, val changed: (Change) -> Unit)
    /** @param denied only the phone's Settings help */
    class Trouble(text: String, val denied: Boolean = false) : Exception(text) {
        companion object {
            val denied get() = Trouble("Quack may not use the microphone. Allow it in the phone's Settings.", denied = true)
            val busy get() = Trouble("A phone call or another app is using the microphone. End it and try again.")
            val closed get() = Trouble("The microphone could not be opened. Close other apps that use it and try again.")
        }
    }

    var route by mutableStateOf(AudioRoute.usual); private set
    /** All that can be chosen now. */
    var routes by mutableStateOf<List<AudioRoute>>(emptyList()); private set
    /** The phone takes its own sound out of the microphone, or the sound never gets there. */
    val cancelsEcho: Boolean get() = cancels || !route.builtIn
    /** At which rate an [AudioPlayout] has to play. */
    val rate: Double get() = hardware.rate.toDouble()

    private val manager = context.getSystemService(AudioManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val hardware = AudioHardware(context, ::silenced)
    private val ways = AudioRoutes(context)
    private val users = LinkedHashMap<String, User>()
    private var repair: Job? = null
    private var watch: Job? = null
    private var held = false
    /** Android hands out silence now. Held only for that, the microphone stays open. */
    private var quiet = false
    private var waitsForSound = false
    private var cancels = false
    private var chosen: Int? = null
    private var loud = true

    // Use

    val allowed: Boolean get() = Permit.has(context, Manifest.permission.RECORD_AUDIO)

    /** Throws [Trouble] with the reason when there is no sound to be had. */
    suspend fun open(name: String, user: User) {
        if (!PhoneReason.microphone.ask(context)) throw Trouble.denied
        val first = users.isEmpty()
        users[name] = user; serve()
        if (!first) return
        try { begin() } catch (e: Throwable) { close(name); throw e }
        if (users.isEmpty()) return
        held = false
        observe()
    }
    fun close(name: String) {
        if (users.remove(name) == null) return
        serve()
        if (users.isNotEmpty()) return
        ways.forget()
        repair?.cancel(); repair = null
        watch?.cancel(); watch = null
        held = false; chosen = null
        hardware.stop(ways::leave)
        manager.abandonAudioFocusRequest(focus)
    }
    /** Whoever opens the app again wants to talk, and the end of an interruption is not always told. */
    fun retry() { if (held) reopen() }

    fun toggleSpeaker() { loud = !loud; chosen = null; follow() }
    fun choose(to: AudioRoute) { chosen = to.id; if (to.builtIn) loud = to.kind == AudioRoute.Kind.speaker; follow() }

    private fun serve() = hardware.serve(users.values.map { it.hears }, users.values.firstNotNullOfOrNull { it.speaker })
    private fun tell(change: Change) = users.values.toList().forEach { it.changed(change) }

    /** One start of everything. */
    private suspend fun begin() {
        if (manager.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) throw Trouble.busy
        quiet = false; waitsForSound = false
        cancels = hardware.start { AudioRoute.pick(ways.all, chosen, loud)?.let(ways::go) }
        look()
    }

    // Whatever happens to the hardware

    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(AudioHardware.sound)
        .setOnAudioFocusChangeListener({ change ->
            when (change) {
                AudioManager.AUDIOFOCUS_GAIN -> if (held) reopen()
                // A notification or a direction from the map only talks over it for a moment.
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {}
                else -> hold("A phone call or another app is using the microphone.", close = true)
            }
        }, main).build()

    private fun silenced(now: Boolean) {
        quiet = now
        if (now) hush() else if (waitsForSound) reopen()
    }
    /** The microphone stays open here, because only then Android says when the silence is over. */
    private fun hush() {
        if (held) return
        waitsForSound = true
        hold("Android silenced the microphone. A phone call, another app or the switch in Quick Settings can do that.", close = false)
    }
    private fun observe() {
        ways.observe(came = { chosen = null; follow() }, gone = ::follow, moved = ::look)
        watch = scope.launch {
            var silent = 0
            while (true) {
                delay(1000)
                look()
                // A fresh start is no sound yet. Otherwise it would try for as long as the call lasts.
                if (hardware.silence < 4) { if (hardware.hasHeard) silent = 0; continue }
                if (held || repair != null) continue
                // It looks as if it runs, but nothing arrives.
                silent += 1
                if (silent > 2) { tell(Change.Failed("No sound arrives from the microphone.")); return@launch }
                reopen()
            }
        }
    }
    private fun hold(why: String, close: Boolean) {
        if (users.isEmpty()) return
        if (close) { waitsForSound = false; hardware.stop(ways::leave) }
        if (held) return
        held = true
        repair?.cancel()
        tell(Change.Held(why))
        repair = scope.launch {
            delay(PATIENCE)
            repair = null
            tell(Change.Failed("The microphone was needed elsewhere for too long."))
        }
    }
    private fun reopen() {
        if (users.isEmpty()) return
        repair?.cancel()
        repair = scope.launch {
            var wait = 300L
            val limit = Clock.now() + PATIENCE / 1000
            while (true) {
                try {
                    begin()
                    held = false; repair = null
                    if (quiet) hush() else tell(Change.Back)
                    return@launch
                } catch (e: CancellationException) { throw e } catch (e: Trouble) {
                    if (Clock.now() > limit) { repair = null; tell(Change.Failed(e.message.orEmpty())); return@launch }
                }
                delay(wait)
                wait = minOf(5000, wait * 2)
            }
        }
    }
    /** Without its headphones the call goes on where it was before them. */
    private fun follow() {
        if (users.isEmpty()) return
        if (!held) hardware.later { AudioRoute.pick(ways.all, chosen, loud)?.let(ways::go); main.post(::look) }
        look()
    }
    private fun look() {
        if (users.isEmpty()) return
        val all = ways.all
        if (all != routes) routes = all
        if (chosen != null && all.none { it.id == chosen }) chosen = null
        val now = ways.now ?: return
        if (now != route) route = now
    }

    companion object {
        /** How long a call waits for the microphone to come back, in milliseconds. */
        private const val PATIENCE = 45_000L
        val shared by lazy { PhoneAudio(QuackApp.shared) }
    }
}
