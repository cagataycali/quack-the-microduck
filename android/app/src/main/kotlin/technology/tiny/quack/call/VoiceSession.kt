package technology.tiny.quack.call

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.log10
import kotlin.math.max
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.kit.Clock
import technology.tiny.quack.kit.DuckActivity
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.QuackError
import technology.tiny.quack.kit.SharedKind
import technology.tiny.quack.kit.VoiceCall
import technology.tiny.quack.kit.VoiceCaptions
import technology.tiny.quack.kit.VoiceDuckCall
import technology.tiny.quack.kit.VoiceLine
import technology.tiny.quack.kit.permit
import technology.tiny.quack.kit.words
import technology.tiny.quack.system.CallActivity

/**
 * A voice call with the agent, through this phone or a duck's own microphone and speaker. Lives in `AppModel`, so it goes
 * on while other screens are open and, through this phone, while it is locked.
 */
class VoiceSession {
    sealed interface State {
        data object Off : State
        data object Connecting : State
        data object On : State
        data class Ended(val reason: String) : State
    }
    sealed interface Through {
        data object Phone : Through
        data class Duck(val id: String) : Through
    }
    enum class Speaker { nobody, person, duck }

    var state by mutableStateOf<State>(State.Off); private set
    /** The last thing said, for the notification and the Home screen. */
    var line by mutableStateOf(""); private set
    private var quiet by mutableStateOf(false)
    var muted: Boolean
        get() = quiet
        set(value) { quiet = value; sound?.muted = value }
    val isOn: Boolean get() = state == State.On || state == State.Connecting

    /** Whose microphone and speaker the running or the next call uses. */
    var through by mutableStateOf<Through>(Through.Phone)
    /** What the call waits for, in words. Empty while people can talk. */
    var waiting by mutableStateOf(""); private set
    var captions by mutableStateOf(VoiceCaptions()); private set
    var speaker by mutableStateOf(Speaker.nobody); private set
    /** How loud whoever speaks is, 0…1. It changes many times a second, so read it only while drawing. */
    var level by mutableDoubleStateOf(0.0); private set
    /** When people could first talk, on `Clock`. */
    var started by mutableStateOf<Double?>(null); private set
    /** The call ended because this phone may not use its microphone. */
    var denied by mutableStateOf(false); private set
    /** The call screen shows by itself why a call ended. */
    var isShown = false

    private var sound: VoiceLine? = null
    private var call: VoiceCall? = null
    private var duckCall: VoiceDuckCall? = null
    private var jobs = mutableListOf<Job>()
    private var activity: CallActivity? = null
    private var held = ""
    private var lastSpeech = 0.0
    private var wasVisible = true
    /** When Quack left the screen, on `Clock`. */
    private var left = 0.0

    fun start(way: Through = through) {
        if (isOn) return
        val model = AppModel.shared
        val flock = model.flock ?: run { state = State.Ended("Pair Quack with your dashboard first."); return }
        through = way
        state = State.Connecting; waiting = "Calling"; line = ""; captions = VoiceCaptions(); started = null; denied = false; held = ""
        speaker = Speaker.nobody; level = 0.0; muted = false; wasVisible = model.visible
        // Before the microphone opens.
        jobs += model.scope.launch {
            try {
                model.sharing { flock.api.permit(SharedKind.voice) }
                if (way == Through.Phone && !PhoneReason.call.ask(PhoneAudio.shared.context)) throw PhoneAudio.Trouble.denied
            } catch (e: Exception) { if (isActive) fail(e); return@launch }
            dial(way, flock)
        }
    }
    private fun dial(way: Through, flock: Flock) {
        // Android gives nobody the microphone who begins out of sight.
        if (!AppModel.shared.visible) return finish("Open Quack to start a call.")
        val duck = if (way is Through.Duck) flock.duck(way.id) else flock.focus ?: flock.targets.singleOrNull()
        activity = CallActivity(DuckActivity.Kind.call, duck?.id ?: "", duck?.name ?: "The flock", "Calling", duck?.battery, microphone = way == Through.Phone)
        val scope = AppModel.shared.scope
        when (way) { Through.Phone -> callHere(flock, scope); is Through.Duck -> callThere(way.id, flock, scope) }
        jobs += scope.launch { while (true) { look(flock, duck?.id); delay(66) } }
    }
    fun stop() = finish("")
    /** Stops the duck in the middle of what it says. */
    fun interrupt() { sound?.interrupt() }

    // Through this phone

    private fun callHere(flock: Flock, scope: CoroutineScope) {
        val model = AppModel.shared
        model.awake += "call"
        val audio = PhoneAudio.shared
        val sound = VoiceLine(audio.rate).also { it.muted = muted }
        val call = VoiceCall(sound, alive = { flock.connection == Flock.Connection.open && flock.peer == it }) {
            when {
                model.flock !== flock -> VoiceCall.Dial.Give("The call ended with the change of the dashboard.")
                flock.connection == Flock.Connection.signedOut -> VoiceCall.Dial.Give(QuackError.SignedOut.words)
                flock.connection != Flock.Connection.open || flock.peer.isEmpty() -> VoiceCall.Dial.Wait
                else -> VoiceCall.Dial.Call(flock.peer, flock.api.socket("/ws/voice"))
            }
        }
        this.sound = sound; this.call = call
        jobs += scope.launch {
            // The microphone comes first: without it nobody should pay for a call.
            try {
                audio.open("call", PhoneAudio.User({ samples, count, rate -> sound.hear(samples, rate, count) }, sound.speaker, ::changed))
            } catch (e: Exception) { if (isActive && this@VoiceSession.call === call) fail(e); return@launch }
            // Hung up while the microphone opened.
            if (this@VoiceSession.call !== call) return@launch
            sound.cancelsEcho = audio.cancelsEcho
            call.run()
            val end = call.state
            if (this@VoiceSession.call === call && end is VoiceCall.State.Ended) finish(end.reason)
        }
    }
    private fun changed(change: PhoneAudio.Change) {
        when (change) {
            // What the duck still wanted to say was not heard.
            is PhoneAudio.Change.Held -> { held = change.why; sound?.interrupt() }
            PhoneAudio.Change.Back -> held = ""
            is PhoneAudio.Change.Failed -> finish(change.why)
        }
    }

    // Through the duck

    private fun callThere(id: String, flock: Flock, scope: CoroutineScope) {
        val call = VoiceDuckCall(id, flock)
        duckCall = call
        jobs += scope.launch {
            call.run()
            val end = call.state
            if (duckCall === call && end is VoiceCall.State.Ended) finish(end.reason)
        }
    }

    // Both

    /** Takes over what changed. Assigning only then keeps still screens still. */
    private fun look(flock: Flock, duck: String?) {
        val now = call?.state ?: duckCall?.state ?: return
        if (!isOn) return
        val visible = AppModel.shared.visible
        if (visible != wasVisible) {
            wasVisible = visible; left = Clock.now()
            // Nothing keeps the app running then, and the dashboard hangs up when this phone leaves.
            if (!visible && duckCall != null) return finish("A call through the duck needs Quack open on this phone.")
            if (visible && call != null) PhoneAudio.shared.retry()
        }
        // The notification keeps the microphone. Without it Android hands out silence, and nobody should pay for that. It
        // needs a moment to appear when the call has only just begun.
        if (!visible && call != null && activity?.holds == false && Clock.now() - left > 2) return finish("Android ended the call, because Quack left the screen. Keep it open while you talk.")
        val words = call?.captions ?: duckCall!!.captions
        if (words !== captions) { captions = words; line = words.last }
        val wait = when (now) {
            VoiceCall.State.On -> { if (state != State.On) { state = State.On; started = started ?: Clock.now() }; held }
            VoiceCall.State.Connecting -> held.ifEmpty { "Calling" }
            VoiceCall.State.Reconnecting -> { state = State.Connecting; held.ifEmpty { if (duckCall == null) "Reconnecting" else "Waiting for the duck's microphone" } }
            is VoiceCall.State.Ended -> return
        }
        if (waiting != wait) waiting = wait
        sound?.let(::listen)
        activity?.update(waiting.ifEmpty { line.ifEmpty { "Listening" } }, duck?.let(flock::duck)?.battery, speaker == Speaker.duck)
    }
    private fun listen(sound: VoiceLine) {
        // Nobody talks while somebody else has the sound. What was last heard would stay on the screen as a loud voice.
        if (held.isNotEmpty()) { speaker = Speaker.nobody; level = 0.0; return }
        // Headphones that come or go change whether the duck can hear itself.
        val cancels = PhoneAudio.shared.cancelsEcho
        if (sound.cancelsEcho != cancels) sound.cancelsEcho = cancels
        val duck = sound.speaker.level
        val mine = sound.level
        val new = if (duck > 0.004f || sound.speaker.unplayed > 0) Speaker.duck else if (mine > 0.02f) Speaker.person else Speaker.nobody
        // Pauses between words are part of talking.
        if (new != Speaker.nobody) lastSpeech = Clock.now()
        if (new != speaker && (new != Speaker.nobody || Clock.now() - lastSpeech > 0.5)) speaker = new
        val smooth = max(loudness(if (speaker == Speaker.duck) duck else mine), level * 0.78)
        level = if (smooth < 0.01) 0.0 else smooth
    }
    /** Loudness as the ear hears it: −50 dB is nothing, −10 dB is full. */
    private fun loudness(level: Float): Double = ((20 * log10(max(level, 1e-6f).toDouble()) + 50) / 40).coerceIn(0.0, 1.0)

    private fun fail(why: Exception) {
        denied = (why as? PhoneAudio.Trouble)?.denied == true
        finish(if (why is CancellationException) "" else why.words)
    }
    private fun finish(reason: String) {
        if (!isOn) return
        call?.end(reason); duckCall?.end(reason)
        (call?.captions ?: duckCall?.captions)?.let { captions = it }
        val old = jobs; jobs = mutableListOf()
        val wasHere = call != null
        call = null; duckCall = null; sound = null
        if (wasHere) PhoneAudio.shared.close("call")
        muted = false; waiting = ""; speaker = Speaker.nobody; level = 0.0
        state = if (reason.isEmpty()) State.Off else State.Ended(reason)
        activity?.end(reason); activity = null
        val model = AppModel.shared
        if (reason.isNotEmpty() && !isShown) model.say(reason, bad = true)
        // Last, because it lets the link go when nothing else needs it and the app is out of sight.
        model.awake -= "call"
        old.forEach(Job::cancel)
    }
}
