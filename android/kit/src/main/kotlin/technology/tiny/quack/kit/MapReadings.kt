package technology.tiny.quack.kit

import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** The last minute of the values worth watching, one sample at a time. Times are seconds of [Clock]. */
data class Readings(val samples: Map<Value, List<Sample>> = emptyMap()) {
    enum class Value { battery, loop, temperature, speed }
    data class Sample(
        val time: Double,
        val value: Double,
        /** Samples with a gap between them are not joined by a line. */
        val run: Int,
    )

    fun add(live: Live, at: Double): Readings = Readings(Value.entries.associateWith { which ->
        var list = this[which]
        val value = value(which, live)
        if (value != null && value.isFinite()) {
            val last = list.lastOrNull()
            list = list + Sample(at, value, (last?.run ?: 0) + if (last != null && at - last.time > 3) 1 else 0)
        }
        // One older sample stays, so that the line reaches the left edge.
        when (val first = list.indexOfFirst { it.time >= at - SPAN }) {
            -1 -> emptyList()
            0, 1 -> list
            else -> list.drop(first - 1)
        }
    })
    operator fun get(which: Value): List<Sample> = samples[which] ?: emptyList()

    /** A calm scale: never so narrow that noise looks like an event. */
    fun scale(which: Value): ClosedFloatingPointRange<Double> {
        val all = this[which].map { it.value }
        val low = all.minOrNull() ?: 0.0; val high = all.maxOrNull() ?: 1.0
        return when (which) {
            Value.battery -> 0.0..100.0
            Value.loop -> 0.0..max(60.0, high * 1.1)
            Value.temperature -> min(20.0, low - 2)..max(80.0, high + 2)
            Value.speed -> 0.0..max(0.4, high * 1.1)
        }
    }

    companion object {
        const val SPAN = 60.0
        fun value(which: Value, of: Live): Double? = if (!of.online) null else when (which) {
            Value.battery -> of.health.battery?.percent
            Value.loop -> of.loop?.hz
            Value.temperature -> of.health.cpuTempC
            Value.speed -> of.move?.applied?.takeIf { it.size > 1 }?.let { hypot(it[0], it[1]) }
        }
    }
}

/** What a person should know first: is the duck well, and if not, why. */
data class Checkup(val well: Boolean, val title: String, val detail: String) {
    private constructor(found: Checkup) : this(found.well, found.title, found.detail)
    constructor(duck: Duck) : this(look(duck))

    companion object {
        private fun look(duck: Duck): Checkup {
            val live = duck.live; val name = duck.name; val battery = duck.battery
            fun bad(title: String, detail: String) = Checkup(false, "$name $title", detail)
            return when {
                !live.online -> bad("is offline", live.error.ifEmpty { "Waiting for a connection." })
                duck.fallen -> bad("has fallen", "Help it up, or use Get up.")
                live.safety?.pickedUp == true -> bad("is being held", "It does not walk until it stands on the floor.")
                live.safety?.limp == true -> bad("is limp", "Its motors are not holding it up.")
                live.health.healthy == false -> bad("needs a look", live.health.reason ?: "The robot reports a problem.")
                battery != null && battery < 15 -> bad("needs charging", "$battery% left.")
                live.captureError -> bad("could not save a recording", "Check the free space on the dashboard's computer.")
                else -> Checkup(true, "$name is well", doing(duck))
            }
        }
        internal fun doing(duck: Duck): String = buildList {
            add(duck.performing.ifEmpty { duck.mood.text })
            Readings.value(Readings.Value.speed, duck.live)?.takeIf { it >= 0.01 }?.let { add(String.format(Locale.ROOT, "%.2f m/s", it)) }
            duck.battery?.let { add("$it% battery") }
        }.joinToString(" · ")
    }
}

/** How far the body leans, in degrees. Right and forward are positive. */
data class Lean(val side: Double, val front: Double)
/** How far the body leans to the side and to the front, from where gravity pulls. */
val Safety.lean: Lean?
    get() {
        val g = gravity?.takeIf { it.size == 3 && hypot(hypot(it[0], it[1]), it[2]) > 0.5 } ?: return null
        // The trunk's x points forward and y to the left. Leaning forward lets gravity pull along +x.
        return Lean(side = atan2(-g[1], -g[2]) * 180 / PI, front = atan2(g[0], -g[2]) * 180 / PI)
    }

/** Angles in degrees, `velocity` in rad/s and `current` in mA. */
data class LiveJoint(val id: Int, val name: String, val target: Double?, val measured: Double?, val velocity: Double?, val current: Double?)
data class LiveLimb(val name: String, val joints: List<LiveJoint>) { val id: String get() = name }

private val leg = listOf("Hip yaw", "Hip roll", "Hip pitch", "Knee", "Ankle")
private val limbNames = listOf("Left leg" to leg, "Head" to listOf("Neck pitch", "Pitch", "Yaw", "Roll", "Beak"), "Right leg" to leg)
val Live.limbs: List<LiveLimb>
    get() = limbNames.mapIndexed { part, (name, names) ->
        LiveLimb(name, names.mapIndexed { i, joint ->
            val n = part * leg.size + i
            LiveJoint(n, joint, targets?.getOrNull(n)?.let { it * 180 / PI }, joints?.getOrNull(n)?.let { it * 180 / PI }, velocities?.getOrNull(n), currents?.getOrNull(n))
        })
    }
