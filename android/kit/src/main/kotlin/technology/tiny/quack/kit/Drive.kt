package technology.tiny.quack.kit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay

/**
 * Walks the chosen ducks while something is held: a stick, a gamepad, a key or the watch's crown.
 * Sends ten times a second and lets go the moment the input ends, the link breaks or the controls change.
 * Use it on the dispatcher of [flock].
 */
class Drive(val flock: Flock, speed: Double = 0.4) {
    /** Forward, left and turn-left are positive, each −1…1. */
    class Input(x: Double = 0.0, y: Double = 0.0, turn: Double = 0.0) {
        val x = clamp(x)
        val y = clamp(y)
        val turn = clamp(turn)
        val isZero: Boolean get() = this == zero
        operator fun plus(other: Input) = Input(x + other.x, y + other.y, turn + other.turn)
        override fun equals(other: Any?) = other is Input && x == other.x && y == other.y && turn == other.turn
        override fun hashCode() = 31 * (31 * x.hashCode() + y.hashCode()) + turn.hashCode()
        override fun toString() = "$x $y $turn"
        companion object {
            val zero = Input()
            private fun clamp(v: Double) = if (v.isFinite()) v.coerceIn(-1.0, 1.0) + 0.0 else 0.0
        }
    }

    /** Metres a second at full stick. */
    var speed by mutableStateOf(speed)
    /** The person drives by the camera picture: the dashboard then also stops the duck when its camera stops. */
    var camera by mutableStateOf(false)
    /** The pictures they look at. With [camera] on, driving lasts only while all of them are fresh. */
    var feeds: List<VideoFeed> = emptyList()
    var active by mutableStateOf(false); private set
    /** Why the last drive ended by itself, or null. */
    var trouble by mutableStateOf<String?>(null); private set
    private val inputs = mutableMapOf<String, Input>()
    private var loop: Job? = null
    private var epochs = mapOf<String, Int>()
    /** Sources that must return to the centre before they count again. */
    private val tired = mutableSetOf<String>()

    init {
        flock.onHalt["drive"] = ::release
        flock.onRefused["drive"] = { why -> if (active) { trouble = why; release() } }
    }

    /** The sum of everything held. */
    val total: Input get() = inputs.values.fold(Input.zero, Input::plus)
    /** Sets what one source asks for. Zero lets go of it. */
    fun set(input: Input, from: String) {
        if (input.isZero) { inputs.remove(from); tired.remove(from); if (inputs.isEmpty()) release(); return }
        if (from in tired) return
        if (isBlind) { trouble = blind; tired += from; return }
        inputs[from] = input
        if (loop != null) return
        trouble = null
        epochs = flock.targets.associate { it.id to it.live.control.epoch }
        active = true
        flock.scope.begin({ loop = it }) { while (tick()) delay(100) }
    }
    /** Lets go of everything. What is still held counts again only after it returned to the centre. */
    fun release() {
        tired += inputs.keys
        inputs.clear()
        val held = loop ?: return
        held.cancel(); loop = null
        active = false
        flock.fire("release")
    }
    private val blind = "The camera picture stopped, so the duck stopped too."
    private val isBlind: Boolean get() = camera && feeds.any { it.state != VideoFeed.State.fresh }
    private fun tick(): Boolean {
        if (isBlind) { trouble = blind; release(); return false }
        // A duck that was not there at the start counts too. When the one that is driven goes, the others take its place on
        // the screen, and the stick was not meant for them.
        if (flock.targets.any { epochs[it.id] != it.live.control.epoch }) {
            trouble = "The controls changed. Let go and try again."; release(); return false
        }
        val i = total
        val sent = flock.fire("drive", mapOf("x" to i.x, "y" to i.y, "turn" to i.turn, "speed" to speed.coerceIn(0.03, 0.4), "camera" to camera), Duck::canWalk)
        if (!sent) { trouble = flock.whyNot ?: "The duck cannot walk now."; release() }
        return sent
    }
}
