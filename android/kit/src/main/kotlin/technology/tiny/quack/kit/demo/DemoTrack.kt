package technology.tiny.quack.kit

import kotlin.math.PI

/** What a duck's body does at one moment, on top of standing or walking. Radians and metres. */
internal class DemoPose private constructor(private val v: DoubleArray) {
    constructor() : this(DoubleArray(names.size))
    constructor(json: JSON) : this() {
        for ((name, value) in json.fields.orEmpty()) {
            val at = names.indexOf(name)
            if (at >= 0) v[at] = (value.double ?: 0.0) * if (at in angles) PI / 180 else 1.0
        }
    }

    /** Neck and head. Positive nod looks down, positive look turns left, positive tilt leans right. */
    var neck: Double get() = v[0]; set(x) { v[0] = x }
    var nod: Double get() = v[1]; set(x) { v[1] = x }
    var look: Double get() = v[2]; set(x) { v[2] = x }
    var tilt: Double get() = v[3]; set(x) { v[3] = x }
    /** The body: leaning forward and to the side, turned, bent in the knees (0…1), off the floor and moved from where it began. */
    val lean get() = v[4]
    val sway get() = v[5]
    val spin get() = v[6]
    val crouch get() = v[7]
    val hop get() = v[8]
    val ahead get() = v[9]
    val side get() = v[10]
    /** How far the beak is open, 0…1. */
    val beak get() = v[11]
    /** Stepping on the spot, 0…1. */
    val step get() = v[12]

    fun toward(b: DemoPose, t: Double) = DemoPose(DoubleArray(v.size) { v[it] + (b.v[it] - v[it]) * t })
    /** The head follows `goal`, each of its four joints by the same share of the way. */
    fun follow(goal: DemoPose, share: Double) { for (n in 0..3) v[n] += (goal.v[n] - v[n]) * share }

    private companion object {
        val names = listOf("neck", "nod", "look", "tilt", "lean", "sway", "spin", "crouch", "hop", "ahead", "side", "beak", "step")
        /** Written in degrees. */
        val angles = 0..6
    }
}

/** A short performance as key moments: an expression or a move. They are data, in demo.json. */
internal class DemoTrack(json: JSON) {
    private class Key(val at: Double, val pose: DemoPose)

    /** `[[0.4, {"nod": 20}], …]`. It starts from rest. */
    private val keys = listOf(Key(0.0, DemoPose())) + json["keys"].array.orEmpty().map { Key(it[0].double ?: 0.0, DemoPose(it[1])) }
    /** Ends sitting down. */
    val seats = json["seats"].bool ?: false
    val seconds: Double get() = keys.last().at

    /** Null when it is over. */
    fun pose(at: Double): DemoPose? {
        val next = keys.indexOfFirst { it.at >= at }
        if (next < 0) return null
        if (next == 0) return keys[0].pose
        val a = keys[next - 1]
        val b = keys[next]
        val share = (at - a.at) / maxOf(0.001, b.at - a.at)
        // Ease in and out of every key, as muscles do.
        return a.pose.toward(b.pose, share * share * (3 - 2 * share))
    }
}
