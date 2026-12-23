package technology.tiny.quack.kit

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

internal typealias Span = ClosedFloatingPointRange<Double>

/** A spot on the floor, in metres. */
internal data class DemoSpot(val x: Double, val y: Double)

/** A solid thing that stands in a room: a box, an upright round column, a ball, or a limb between two points. */
internal class DemoSolid(
    val form: Form,
    val x0: Double, val y0: Double, val z0: Double, val x1: Double, val y1: Double, val z1: Double,
    val rgb: Int,
    val decals: List<Decal> = emptyList(),
) {
    sealed interface Form {
        data object Box : Form
        class Column(val r: Double) : Form
        class Cone(val r: Double) : Form
        class Ball(val r: Double) : Form
        class Limb(val a: DoubleArray, val b: DoubleArray, val r: Double) : Form
    }
    /** A coloured rectangle painted on one side, such as a window or a drawer. `side` is "-x", "+x", "-y" or "+y". */
    class Decal(val side: String, val from: Double, val to: Double, val low: Double, val high: Double, val rgb: Int)

    /** Its place in `DemoRoom.things`, or -1 for walls and what nobody would name. */
    var thing = -1
    val x = (x0 + x1) / 2
    val y = (y0 + y1) / 2
    /** Points spread over its outside, to find out how much of it is in view. */
    val points: List<DoubleArray> by lazy(::spread)

    /** How far along the ray `(ox, oy, oz) + t·(dx, dy, dz)` it is hit first, or -1. */
    fun hit(ox: Double, oy: Double, oz: Double, dx: Double, dy: Double, dz: Double): Double {
        if (form is Form.Column) return round(form.r, ox, oy, oz, dx, dy, dz)
        if (form is Form.Cone) return round(form.r, ox, oy, oz, dx, dy, dz)
        var near = 1e-6
        var far = Double.POSITIVE_INFINITY
        // Plain comparisons: a duck looks along thousands of rays, and `min` and `max` would be most of the work on a phone.
        for (side in 0..2) {
            val from = if (side == 0) ox else if (side == 1) oy else oz
            val way = if (side == 0) dx else if (side == 1) dy else dz
            val low = if (side == 0) x0 else if (side == 1) y0 else z0
            val high = if (side == 0) x1 else if (side == 1) y1 else z1
            if (way < 1e-9 && way > -1e-9) { if (from < low || from > high) return -1.0; continue }
            val a = (low - from) / way
            val b = (high - from) / way
            if (a < b) { if (a > near) near = a; if (b < far) far = b } else { if (b > near) near = b; if (a < far) far = a }
            if (near > far) return -1.0
        }
        return near
    }
    private fun round(r: Double, ox: Double, oy: Double, oz: Double, dx: Double, dy: Double, dz: Double): Double {
        val flat = dx * dx + dy * dy
        if (flat <= 1e-9) return -1.0
        val cx = x - ox
        val cy = y - oy
        val along = (cx * dx + cy * dy) / flat
        val beside = cx * cx + cy * cy - along * along * flat
        if (along <= 0 || beside >= r * r) return -1.0
        val near = along - sqrt((r * r - beside) / flat)
        val z = oz + near * dz
        return if (near > 0 && z >= z0 && z <= z1) near else -1.0
    }
    private fun spread(): List<DoubleArray> {
        fun around(x: Double, y: Double, z: Double, r: Double) = listOf(at(x - r, y, z), at(x + r, y, z), at(x, y - r, z), at(x, y + r, z), at(x, y, z + r), at(x, y, max(0.005, z - r)))
        return when (form) {
            is Form.Limb -> (0..4).flatMap { val t = it / 4.0; around(form.a[0] + (form.b[0] - form.a[0]) * t, form.a[1] + (form.b[1] - form.a[1]) * t, form.a[2] + (form.b[2] - form.a[2]) * t, form.r) }
            is Form.Ball -> around(x, y, (z0 + z1) / 2, form.r)
            // Slightly outside, so the thing does not hide its own corners.
            else -> (0..4).flatMap { i ->
                (0..4).flatMap { k ->
                    val z = z0 + (z1 - z0) * k / 4 + if (k == 0) 0.005 else 0.0
                    val x = x0 + (x1 - x0) * i / 4
                    val y = y0 + (y1 - y0) * i / 4
                    listOf(at(x, y0 - 0.003, z), at(x, y1 + 0.003, z), at(x0 - 0.003, y, z), at(x1 + 0.003, y, z))
                }
            }
        }
    }
    /** How far a point on the floor is outside of it. */
    fun gap(px: Double, py: Double): Double = when (form) {
        is Form.Column -> hypot(px - x, py - y) - form.r
        is Form.Cone -> hypot(px - x, py - y) - form.r
        is Form.Ball -> hypot(px - x, py - y) - form.r
        else -> hypot(maxOf(x0 - px, 0.0, px - x1), maxOf(y0 - py, 0.0, py - y1))
    }

    companion object {
        fun box(x: Span, y: Span, z: Span, rgb: Int, vararg decals: Decal) =
            DemoSolid(Form.Box, x.start, y.start, z.start, x.endInclusive, y.endInclusive, z.endInclusive, rgb, decals.toList())
        fun column(x: Double, y: Double, r: Double, z: Span, rgb: Int) = DemoSolid(Form.Column(r), x - r, y - r, z.start, x + r, y + r, z.endInclusive, rgb)
        fun cone(x: Double, y: Double, r: Double, top: Double, rgb: Int) = DemoSolid(Form.Cone(r), x - r, y - r, 0.0, x + r, y + r, top, rgb)
        fun ball(x: Double, y: Double, z: Double, r: Double, rgb: Int) = DemoSolid(Form.Ball(r), x - r, y - r, z - r, x + r, y + r, z + r, rgb)
        fun limb(a: DoubleArray, b: DoubleArray, r: Double, rgb: Int) = DemoSolid(
            Form.Limb(a, b, r), min(a[0], b[0]) - r, min(a[1], b[1]) - r, max(0.0, min(a[2], b[2]) - r),
            max(a[0], b[0]) + r, max(a[1], b[1]) + r, max(a[2], b[2]) + r, rgb,
        )
        fun at(x: Double, y: Double, z: Double) = doubleArrayOf(x, y, z)
    }
}

/** Something in a room with a name that a camera could recognise. */
internal class DemoThing(val label: String, val x: Double, val y: Double)
/** A flat part of the floor: a room, a rug. */
internal class DemoPatch(val x: Span, val y: Span, val rgb: Int, val planks: Boolean = false, val tiles: Boolean = false)

/** The world a duck lives in. Biscuit has a furnished flat; the simulated ducks have the practice room every simulated duck has. */
internal class DemoRoom(val x: Span, val y: Span, furnish: DemoRoom.() -> Unit) {
    private val all = mutableListOf<DemoSolid>()
    val solids: List<DemoSolid> get() = all
    val things = mutableListOf<DemoThing>()
    var floor = listOf<DemoPatch>()
    var places = listOf<Place>()
    /** Where a duck stood and looked around before, so the map is not empty. */
    var known = listOf<DemoSpot>()
    var ball = DemoSpot(0.3, -0.85)
    var dot = DemoSpot(0.4, 0.8)
    /** What a duck can walk into. */
    private val low: List<DemoSolid>

    init { furnish(); low = all.filter { it.z0 < 0.3 } }

    fun add(label: String?, vararg solids: DemoSolid) {
        val at = if (label == null) -1 else things.size
        if (label != null) things += DemoThing(label, (solids.minOf { it.x0 } + solids.maxOf { it.x1 }) / 2, (solids.minOf { it.y0 } + solids.maxOf { it.y1 }) / 2)
        for (solid in solids) { solid.thing = at; all += solid }
    }

    /** How far a ray goes until it meets something, at most `far`. */
    fun reach(ox: Double, oy: Double, oz: Double, dx: Double, dy: Double, dz: Double, far: Double): Double {
        var best = far
        for (solid in all) { val t = solid.hit(ox, oy, oz, dx, dy, dz); if (t >= 0 && t < best) best = t }
        return best
    }
    /** The nearest thing a ray meets before `far`. */
    fun meets(ox: Double, oy: Double, oz: Double, dx: Double, dy: Double, dz: Double, far: Double): DemoSolid? {
        var best = far
        var found: DemoSolid? = null
        for (solid in all) { val t = solid.hit(ox, oy, oz, dx, dy, dz); if (t >= 0 && t < best) { best = t; found = solid } }
        return found
    }
    fun free(px: Double, py: Double, room: Double = 0.1): Boolean =
        px > x.start + room && px < x.endInclusive - room && py > y.start + room && py < y.endInclusive - room && low.none { it.gap(px, py) < room }
    /** Whether a duck can walk straight from one point to another. */
    fun clear(ax: Double, ay: Double, bx: Double, by: Double, room: Double = 0.13): Boolean {
        val n = max(1, (hypot(bx - ax, by - ay) / 0.08).toInt())
        return (0..n).all { val t = it.toDouble() / n; free(ax + (bx - ax) * t, ay + (by - ay) * t, room) }
    }

    companion object {
        /** The same room, cones included, in which the real dashboard simulates its ducks. */
        val practice by lazy(::practiceRoom)
        val flat by lazy(::furnishedFlat)
    }
}
