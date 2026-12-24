package technology.tiny.quack.kit

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Something held counts only after it was at rest once. A duck must never start because a stick was already
 * pushed, or a key already down, when the screen opened, motion was switched on or a message closed.
 */
class GamepadGate {
    private var rested = false
    fun pass(input: Drive.Input, enabled: Boolean): Drive.Input {
        if (!enabled) { rested = false; return Drive.Input.zero }
        if (input.isZero) rested = true
        return if (rested) input else Drive.Input.zero
    }
}

/** True once for every press of a button that is read again and again: `if (stop(isDown)) …` */
class GamepadPress {
    private var down = false
    operator fun invoke(now: Boolean): Boolean { val fresh = now && !down; down = now; return fresh }
}

/** The keys that drive: the letters of the dashboard and the arrows. */
enum class GamepadKey {
    forward, back, stepLeft, stepRight, turnLeft, turnRight;

    companion object {
        fun input(held: Set<GamepadKey>): Drive.Input {
            fun way(more: GamepadKey, less: GamepadKey) = (if (more in held) 1.0 else 0.0) - (if (less in held) 1.0 else 0.0)
            return Drive.Input(x = way(forward, back), y = way(stepLeft, stepRight), turn = way(turnLeft, turnRight))
        }
    }
}

/** Turns where a thumb is into what the duck is asked, for sticks on the screen and on a gamepad. */
data class GamepadStick(
    /** The share of the stick's radius that counts as rest. */
    val rest: Double = 0.15,
    /** Degrees around straight that count as straight. */
    val straight: Double = 9.0,
) {
    data class Tilt(val right: Double, val up: Double)

    /** `right` and `up` in shares of the radius. Returns the same, from 0 at the edge of the rest zone to 1 at full reach. */
    fun shape(right: Double, up: Double): Tilt {
        val reach = minOf(hypot(right, up), 1.0)
        if (!right.isFinite() || !up.isFinite() || reach <= rest) return Tilt(0.0, 0.0)
        val way = snapped(atan2(up, right))
        val much = eased(reach)
        return Tilt(tidy(cos(way) * much), tidy(sin(way) * much))
    }
    /** One axis alone, for turning. */
    fun shape(value: Double): Double {
        val reach = minOf(abs(value), 1.0)
        if (!value.isFinite() || reach <= rest) return 0.0
        return tidy(if (value < 0) -eased(reach) else eased(reach))
    }
    /** Fine control near the middle, everything at the edge. */
    private fun eased(reach: Double): Double { val share = (reach - rest) / (1 - rest); return share * (0.6 + 0.4 * share) }
    private fun snapped(angle: Double): Double {
        val quarter = (angle / (PI / 2)).rounded() * (PI / 2)
        return if (abs(angle - quarter) <= Math.toRadians(straight)) quarter else angle
    }
    /** Adding zero turns −0 into 0, which would not be equal to it. */
    private fun tidy(v: Double): Double = (v * 1000).rounded() / 1000 + 0.0
}
