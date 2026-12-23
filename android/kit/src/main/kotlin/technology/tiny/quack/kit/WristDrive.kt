package technology.tiny.quack.kit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay

/** One moment of a held pad, ten times a second. */
data class WristDrive(
    val duck: String,
    /** Which press this belongs to. */
    val hold: Int,
    val input: Drive.Input,
    /** When it was made, on the watch's own clock. Nobody can set that one, so a walk never jumps with the time of day. */
    val at: Double = Clock.now(),
) : Writes {
    override val json: JSON get() = json("duck" to duck, "hold" to hold, "at" to at, "x" to input.x, "y" to input.y, "turn" to input.turn)

    companion object : Reads<WristDrive> {
        /** How long the phone waits for the next one before it lets go, in seconds. */
        const val PATIENCE = 0.3
        const val PACE = 0.1
        override fun read(json: JSON): WristDrive? = WristDrive(
            json["duck"].string ?: return null, json["hold"].int ?: return null,
            Drive.Input(json["x"].double ?: return null, json["y"].double ?: return null, json["turn"].double ?: return null), json["at"].double ?: return null,
        )
    }
}

/**
 * Which of the watch's drive messages still count when they reach the phone.
 * Messages held up on the way arrive in a burst after the finger has lifted. Walking on them would be wrong.
 */
internal class WristGate {
    private var ended: Int? = null
    /** The shortest way so far, including the difference between the two clocks. */
    private var lag = Double.POSITIVE_INFINITY
    private var heard = Double.NEGATIVE_INFINITY
    fun admits(m: WristDrive, now: Double): Boolean {
        // After a pause one of the two may have started anew, and its clock with it.
        if (now - heard > 60 || now < heard) lag = Double.POSITIVE_INFINITY
        heard = now
        lag = minOf(lag, now - m.at)
        if (m.input.isZero) { ended = m.hold; return true }
        return m.hold != ended && now - m.at - lag < WristDrive.PATIENCE
    }
}

/** From a finger on the round pad to walking. Up is forward. */
object WristPad {
    private const val STILL = 0.16
    /** `dx` and `dy` are the way from the middle, down and right positive, in the same unit as `radius`. */
    fun input(dx: Double, dy: Double, radius: Double): Drive.Input {
        if (!(radius > 0)) return Drive.Input.zero
        val far = minOf(1.0, hypot(dx, dy) / radius)
        if (!(far > STILL)) return Drive.Input.zero
        var angle = atan2(dy, dx)
        // A finger is wide and the pad is small: nearly straight means straight.
        val quarter = (angle / (PI / 2)).rounded() * PI / 2
        if (abs(angle - quarter) < PI / 14) angle = quarter
        // Very slow commands leave a duck's legs still, so the edge of the still zone already walks a little.
        val strength = 0.35 + 0.65 * (far - STILL) / (1 - STILL)
        fun tidy(v: Double) = if (abs(v) < 0.001) 0.0 else v
        return Drive.Input(x = tidy(-sin(angle) * strength), y = tidy(-cos(angle) * strength))
    }
}

/** Turning while the crown or the bezel turns. Neither can be held, so the duck turns as long as it moves and a moment longer. */
class WristCrown {
    private var last = Double.NEGATIVE_INFINITY
    private var speed = 0.0
    /** `delta` in turns of the crown; up is positive and turns left. */
    fun moved(by: Double, at: Double) {
        if (by == 0.0 || !by.isFinite()) return
        val v = by / (at - last).coerceIn(0.02, 0.3)
        speed = if (v * speed < 0) v else speed * 0.6 + v * 0.4
        last = at
    }
    fun turn(at: Double): Double = if (at - last >= REST || speed == 0.0) 0.0 else (if (speed < 0) -1 else 1) * abs(speed).coerceIn(0.4, 1.0)
    fun stop() { last = Double.NEGATIVE_INFINITY; speed = 0.0 }

    private companion object { const val REST = 0.35 }
}

/** The watch's side of driving: it repeats what is held and says once when it ends. Use it on the dispatcher of [scope]. */
class WristHold(private val scope: CoroutineScope) {
    var input by mutableStateOf(Drive.Input.zero); private set
    var active by mutableStateOf(false); private set
    /** Why the last hold ended by itself. */
    var trouble by mutableStateOf<String?>(null); private set
    /** The duck to walk, or null when none can. */
    internal var duck: () -> String? = { null }
    internal var send: (WristDrive) -> Unit = {}
    private var pad = Drive.Input.zero
    private val crown = WristCrown()
    private var hold = Random.nextInt(1, 1_000_000_000)
    private var walking = ""
    private var loop: Job? = null
    /** The finger must lift before the pad counts again. */
    private var spent = false

    /** The finger's place, or null once it lifted. */
    fun pad(input: Drive.Input?) {
        if (input == null) { spent = false; pad = Drive.Input.zero; beat(); return }
        if (spent) return
        pad = input
        begin()
    }
    fun crown(by: Double, now: Double = Clock.now()) {
        crown.moved(by, now)
        begin()
    }
    /** Ends the walk at once: the wrist dropped, the screen closed, Stop, or the phone said why it cannot go on. */
    fun letGo(why: String? = null) {
        spent = !pad.isZero
        pad = Drive.Input.zero; crown.stop()
        if (why != null && active) trouble = why
        beat()
    }
    private fun begin() {
        if (loop != null || pad.isZero && crown.turn(Clock.now()) == 0.0) return
        walking = duck() ?: return
        hold += 1; trouble = null; active = true
        scope.begin({ loop = it }) { while (beat()) delay((WristDrive.PACE * 1000).toLong()) }
    }
    private fun beat(): Boolean {
        if (!active) return false
        input = Drive.Input(pad.x, pad.y, crown.turn(Clock.now()))
        val last = input.isZero
        // Before sending: when that fails, this is called again.
        if (last) { loop?.cancel(); loop = null; active = false }
        send(WristDrive(walking, hold, input))
        return !last && active
    }
}
