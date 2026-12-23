package technology.tiny.quack.kit

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Where ducks stand when a view shows several on one floor. Every simulated duck walks in a room of its own and starts in its
 * middle, and a real one does not say where it is, so each gets a spot here and moves around that.
 */
object DuckRoom {
    data class Circle(val middle: Vec2, val radius: Float)

    /** Spots for so many ducks: a ring for a few, an even field for more. */
    fun spots(count: Int, apart: Float = 0.34f): List<Vec2> {
        fun at(r: Float, a: Float) = Vec2(r * cos(a), r * sin(a))
        val full = 2 * PI.toFloat()
        return when {
            count <= 1 -> listOf(Vec2.zero)
            count <= 6 -> List(count) { at(apart / 2 / sin(PI.toFloat() / count), full * (it + 0.25f) / count) }
            else -> List(count) { at(apart * 0.62f * sqrt(it + 0.5f), it * 2.399963f) }
        }
    }
    /** Moves ducks that would stand in each other a little aside. */
    fun parted(wanted: List<Vec2>, apart: Float = 0.24f): List<Vec2> {
        val all = wanted.toMutableList()
        repeat(24) {
            var moved = false
            for (i in all.indices) for (j in i + 1 until all.size) {
                var way = all[j] - all[i]
                var gap = way.length
                if (gap >= apart - 0.0005f) continue
                // Two on the very same spot go apart in a way of their own.
                if (gap < 1e-4f) { val a = (i + j * 7).toFloat(); way = Vec2(cos(a), sin(a)); gap = 0f } else way /= gap
                val push = way * ((apart - gap) / 2)
                all[i] -= push; all[j] += push
                moved = true
            }
            if (!moved) return all
        }
        return all
    }
    /** The middle of a group and how far its outermost duck stands from it. */
    fun circle(all: List<Vec2>): Circle {
        var lo = all.firstOrNull() ?: return Circle(Vec2.zero, 0f)
        var hi = lo
        for (p in all) { lo = Vec2(min(lo.x, p.x), min(lo.y, p.y)); hi = Vec2(max(hi.x, p.x), max(hi.y, p.y)) }
        val middle = (lo + hi) / 2f
        return Circle(middle, all.maxOf { it.distance(middle) })
    }
}
