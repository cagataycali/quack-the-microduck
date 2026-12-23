package technology.tiny.quack.call

import android.view.Window
import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.lang.ref.WeakReference
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.kit.DuckActivity
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.LiveSessionLink
import technology.tiny.quack.kit.LiveSessionReaction
import technology.tiny.quack.kit.LiveSessionStart
import technology.tiny.quack.kit.SharedKind
import technology.tiny.quack.kit.permit
import technology.tiny.quack.kit.words
import technology.tiny.quack.system.CallActivity

/**
 * The live Thinker: it watches and listens, and answers with a gesture and a line. Lives in `AppModel`.
 * It never starts again by itself, because every turn is paid and moves the duck.
 */
class LiveSession {
    sealed interface State {
        data object Off : State
        data object Connecting : State
        data object On : State
        data class Ended(val reason: String) : State
    }
    var state by mutableStateOf<State>(State.Off); private set
    /** The last thing the duck said, for the notification. */
    var line by mutableStateOf(""); private set
    val isOn: Boolean get() = state == State.On || state == State.Connecting

    /** The duck of the running or the last session. */
    var duck by mutableStateOf(""); private set
    var doing by mutableStateOf<LiveSessionLink.Doing>(LiveSessionLink.Doing.Watching); private set
    /** The newest last. */
    var reactions by mutableStateOf<List<LiveSessionReaction>>(emptyList()); private set
    var turn by mutableIntStateOf(0); private set
    /** The duck hears through its own microphone, and this phone's stays off. */
    var duckListens by mutableStateOf(false); private set
    /** How loud the phone's microphone is, 0…1. Read it only while drawing. */
    var level by mutableDoubleStateOf(0.0); private set
    /** Only the phone's Settings help. */
    var denied by mutableStateOf(false); private set
    /** The phone's camera while a simulated duck sees through it. */
    internal var camera by mutableStateOf<PhoneCamera?>(null); private set
    private var facesMe by mutableStateOf(true)
    var front: Boolean
        get() = facesMe
        set(value) { if (value != facesMe) { facesMe = value; camera?.turn(value) } }
    /** The live screen shows by itself why a session ended. */
    var isShown = false

    private var link: LiveSessionLink? = null
    private var jobs = mutableListOf<Job>()
    private var activity: CallActivity? = null
    /** This session's name at the microphone. Every session has its own, so one that just ended cannot close the next one's. */
    private var ear = ""
    private var window = WeakReference<Window>(null)

    /** `window` is where the session was started. Its screen stays on, because a dark one would end the session. */
    fun start(id: String, seconds: Int, window: Window?) {
        if (isOn) return
        val model = AppModel.shared
        val flock = model.flock
        if (flock?.duck(id) == null) { state = State.Ended("Choose a duck first."); return }
        state = State.Connecting; doing = LiveSessionLink.Doing.Watching; line = ""; reactions = emptyList(); turn = 0; level = 0.0
        duck = id; denied = false; duckListens = false
        this.window = WeakReference(window)
        // Before the camera and the microphone open.
        jobs += model.scope.launch {
            try {
                model.sharing { flock.api.permit(SharedKind.live) }
                // A real duck has senses of its own, and may not need the phone's at all.
                if (flock.duck(id)?.isReal == false && !PhoneReason.live.ask(PhoneAudio.shared.context))
                    throw if (PhoneAudio.shared.allowed) PhoneCamera.Trouble.denied else PhoneAudio.Trouble.denied
            } catch (e: Exception) { if (isActive) fail(e); return@launch }
            begin(id, seconds, flock)
        }
    }
    private fun begin(id: String, seconds: Int, flock: Flock) {
        val bird = flock.duck(id) ?: return finish("That duck is gone.")
        val model = AppModel.shared
        window.get()?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Other screens leave the sound setup alone while this is set. The duck's gestures make sounds of their own.
        model.awake += "live"
        activity = CallActivity(DuckActivity.Kind.live, id, bird.name, "Connecting", bird.battery)

        // A real duck has a camera of its own. A simulated one sees through this phone.
        val camera = if (bird.isReal) null else PhoneCamera(PhoneAudio.shared.context, model.scope)
        this.camera = camera
        camera?.onLost = { if (this.camera === camera) finish(it) }
        val link = LiveSessionLink(camera?.let { it::jpeg })
        this.link = link
        val ear = "live " + UUID.randomUUID()
        this.ear = ear
        link.isPresent = { model.visible }
        val listen = suspend {
            val user = PhoneAudio.User({ samples, count, rate -> link.hear(samples, rate, count) }, null) { change ->
                when (change) {
                    is PhoneAudio.Change.Held -> finish(change.why)
                    is PhoneAudio.Change.Failed -> finish(change.why)
                    PhoneAudio.Change.Back -> {}
                }
            }
            try { PhoneAudio.shared.open(ear, user) } catch (e: PhoneAudio.Trouble) { if (this.link === link) denied = e.denied; throw e }
            // Ended while the microphone opened.
            if (this.link !== link) PhoneAudio.shared.close(ear)
        }
        // The dashboard says whether a real duck hears by itself, before this phone's microphone opens.
        if (bird.isReal) link.openMicrophone = listen

        val peer = flock.peer
        val start = LiveSessionStart(peer, id, bird.live.control.epoch, seconds)
        jobs += model.scope.launch {
            try {
                if (camera != null) { camera.start(front); listen() }
            } catch (e: Exception) { if (isActive && this@LiveSession.link === link) fail(e); return@launch }
            if (this@LiveSession.link !== link) return@launch
            link.run(start, flock.api.socket("/ws/thinker"))
            val end = link.state
            if (this@LiveSession.link === link && end is LiveSessionLink.State.Ended) finish(end.reason)
        }
        jobs += model.scope.launch { while (true) { look(flock, peer); delay(100) } }
    }
    fun stop() = finish("")

    /** Takes over what changed. Assigning only then keeps still screens still. */
    private fun look(flock: Flock, peer: String) {
        val link = link ?: return
        if (!isOn) return
        // The dashboard asks for somebody who watches the duck before every gesture, so nobody watching ends it.
        if (!AppModel.shared.visible) return finish("The live session ended, because Quack left the screen.")
        if (flock.connection != Flock.Connection.open || flock.peer != peer) return finish("The connection broke off. Start the live session again.")
        val bird = flock.duck(duck)
        if (bird == null || !bird.live.control.armed) return finish("The controls changed or expired.")
        if (link.state == LiveSessionLink.State.On && state != State.On) { state = State.On; duckListens = link.duckListens == true }
        if (doing != link.doing) doing = link.doing
        if (turn != link.turn) turn = link.turn
        if (reactions !== link.reactions) { reactions = link.reactions; line = link.reaction?.message ?: "" }
        val smooth = max(min(1.0, link.level * 8.0), level * 0.7)
        level = if (smooth < 0.02) 0.0 else smooth
        activity?.update(if (state == State.Connecting) "Connecting" else line.ifEmpty { "Watching and listening" }, bird.battery, false)
    }

    private fun fail(why: Exception) {
        denied = (why as? PhoneAudio.Trouble)?.denied == true || (why as? PhoneCamera.Trouble)?.denied == true
        finish(if (why is CancellationException) "" else why.words)
    }
    private fun finish(reason: String) {
        if (!isOn) return
        val link = link
        this.link = null
        link?.end(reason)
        val old = jobs; jobs = mutableListOf()
        if (ear.isNotEmpty()) PhoneAudio.shared.close(ear)
        camera?.stop(); camera = null
        window.get()?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        level = 0.0; doing = LiveSessionLink.Doing.Watching
        state = if (reason.isEmpty()) State.Off else State.Ended(reason)
        activity?.end(reason); activity = null
        val model = AppModel.shared
        if (reason.isNotEmpty() && !isShown) model.say(reason, bad = true)
        // Last, because it lets the link go when nothing else needs it and the app is out of sight.
        model.awake -= "live"
        old.forEach(Job::cancel)
    }
}
