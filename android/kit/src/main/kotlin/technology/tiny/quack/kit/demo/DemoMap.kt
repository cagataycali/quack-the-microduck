package technology.tiny.quack.kit

import java.util.PriorityQueue
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

internal fun demoWrap(angle: Double): Double = atan2(sin(angle), cos(angle))

/** The floor map a duck draws itself. It grows wherever the duck stops and looks, like the real one's. */
internal class DemoMap(room: DemoRoom, seen: List<DemoSpot> = emptyList()) {
    val x0 = room.x.start - 0.2
    val y0 = room.y.start - 0.2
    val width = ceil((room.x.endInclusive - room.x.start + 0.4) / RES).toInt()
    val height = ceil((room.y.endInclusive - room.y.start + 0.4) / RES).toInt()
    val cells = CharArray(width * height) { UNSEEN }
    private val found = mutableListOf<Pose>()
    val stops: List<Pose> get() = found
    /** Rises with every change, so the drawing is only sent when it is new. */
    var version = 0
        private set
    private var still = 0.0
    private val walls = room.solids.filter { it.z0 < EYE && it.z1 > EYE }

    init { for (spot in seen) for (turn in 0..7) look(spot.x, spot.y, turn * PI / 4) }

    fun wipe() { cells.fill(UNSEEN); found.clear(); still = 0.0; version += 1 }

    /** Collects a stop when the duck has stood still long enough at a new spot. Returns whether it is collecting now. */
    fun survey(dt: Double, x: Double, y: Double, gaze: Double, moving: Boolean): Boolean {
        still = if (moving) 0.0 else still + dt
        if (still < 0.15 || found.any { hypot(it.x - x, it.y - y) < 0.25 && abs(demoWrap(gaze - it.yaw)) < 0.4 }) return false
        if (still < 0.9) return true
        look(x, y, gaze)
        return false
    }
    private fun look(x: Double, y: Double, gaze: Double) {
        found += Pose(x, y, demoWrap(gaze))
        for (i in 0..<90) {
            val side = gaze + (i / 89.0 - 0.5) * VIEW
            val dx = cos(side)
            val dy = sin(side)
            var far = REACH
            for (wall in walls) { val t = wall.hit(x, y, EYE, dx, dy, 0.0); if (t >= 0 && t < far) far = t }
            var at = 0.0
            while (at < far) { mark(x + at * dx, y + at * dy, FLOOR); at += RES / 2 }
            if (far < REACH) mark(x + (far + 0.01) * dx, y + (far + 0.01) * dy, WALL)
        }
        version += 1
    }
    private fun mark(x: Double, y: Double, what: Char) {
        val col = ((x - x0) / RES).toInt()
        val row = ((y - y0) / RES).toInt()
        if (col !in 0..<width || row !in 0..<height) return
        if (cells[row * width + col] != WALL) cells[row * width + col] = what
    }
    fun json(pose: Pose): JSON {
        fun place(p: Pose) = mapOf("x" to reading(p.x), "y" to reading(p.y), "yaw" to reading(p.yaw))
        return json(
            "res_m" to RES, "origin" to readings(x0, y0), "width" to width, "height" to height,
            "cells" to String(cells), "keyframes" to stops.map(::place), "pose" to place(pose),
        )
    }

    companion object {
        const val RES = 0.05
        const val VIEW = 45 * PI / 180
        const val REACH = 3.5
        const val EYE = 0.12
        const val UNSEEN = '?'
        const val FLOOR = '.'
        const val WALL = '#'
    }
}

/** The points to walk through, where the way ends, and whether that is exactly the goal. */
internal class DemoRoute(val points: List<DemoSpot>, val end: DemoSpot, val exact: Boolean)

/**
 * Finds a way on a duck's map, as the dashboard's `navigate.py` does: clear of walls, happier on floor it has seen.
 * `bumps` are where something stood on this trip that the map does not show.
 */
internal class DemoPlanner(private val map: DemoMap, bumps: List<DemoSpot> = emptyList()) {
    private val price = DoubleArray(map.cells.size) { when (map.cells[it]) { DemoMap.FLOOR -> 1.0; DemoMap.WALL -> BLOCKED; else -> 3.0 } }

    init {
        val reach = ceil(CLEARANCE / DemoMap.RES).toInt()
        for (at in map.cells.indices) if (map.cells[at] == DemoMap.WALL) {
            val col = at % map.width
            val row = at / map.width
            for (r in max(0, row - reach)..min(map.height - 1, row + reach)) for (c in max(0, col - reach)..min(map.width - 1, col + reach)) {
                val near = hypot((c - col).toDouble(), (r - row).toDouble()) * DemoMap.RES <= CLEARANCE
                if (near && price[r * map.width + c] < 12) price[r * map.width + c] = 12.0
            }
        }
        // Dear, not closed: the duck itself may stand in the middle of it.
        if (bumps.isNotEmpty()) for (at in price.indices) { val spot = centre(at); if (bumps.any { hypot(it.x - spot.x, it.y - spot.y) < 0.16 }) price[at] += 40 }
    }
    private fun cell(x: Double, y: Double): Int {
        val col = ((x - map.x0) / DemoMap.RES).toInt().coerceIn(0, map.width - 1)
        val row = ((y - map.y0) / DemoMap.RES).toInt().coerceIn(0, map.height - 1)
        return row * map.width + col
    }
    private fun centre(at: Int) = DemoSpot(map.x0 + (at % map.width + 0.5) * DemoMap.RES, map.y0 + (at / map.width + 0.5) * DemoMap.RES)

    private class Costs(size: Int) { val best = DoubleArray(size) { BLOCKED }; val came = IntArray(size) { -1 } }
    private class Step(val spent: Double, val at: Int)
    /** What it costs to reach every cell from a start, and where each was reached from. Ends early at `goal`. */
    private fun costs(start: Int, goal: Int = -1): Costs {
        val out = Costs(price.size)
        val best = out.best
        val next = PriorityQueue<Step>(compareBy { it.spent })
        best[start] = 0.0
        next += Step(0.0, start)
        while (true) {
            val here = next.poll() ?: break
            if (here.at == goal) break
            if (here.spent > best[here.at] + 1e-9) continue
            val col = here.at % map.width
            val row = here.at / map.width
            for (dr in -1..1) for (dc in -1..1) {
                val c = col + dc
                val r = row + dr
                if (dr == 0 && dc == 0 || c !in 0..<map.width || r !in 0..<map.height) continue
                val to = r * map.width + c
                val cost = price[to]
                if (cost == BLOCKED) continue
                val across = dr != 0 && dc != 0
                if (across && (price[row * map.width + c] == BLOCKED || price[r * map.width + col] == BLOCKED)) continue
                val total = best[here.at] + cost * if (across) 1.41421 else 1.0
                if (total < best[to]) { best[to] = total; out.came[to] = here.at; next += Step(total, to) }
            }
        }
        return out
    }

    fun route(ax: Double, ay: Double, bx: Double, by: Double): DemoRoute {
        val start = cell(ax, ay)
        var goal = cell(bx, by)
        val exact = price[goal] <= 3 && bx > map.x0 && by > map.y0
        if (!exact) {
            fun gap(at: Int) = centre(at).let { hypot(it.x - bx, it.y - by) }
            goal = price.indices.filter { price[it] <= 3 && gap(it) <= 0.6 }.minByOrNull(::gap)
                ?: throw DemoRefused("That spot is inside a wall or furniture on the map, with no open floor near it")
        }
        val (best, came) = costs(start, goal).let { it.best to it.came }
        if (best[goal] == BLOCKED) throw DemoRefused("The map shows no way there")
        val cells = generateSequence(goal) { if (it == start || came[it] < 0) null else came[it] }.toList().asReversed()
        // Leave out the corners a straight line can cut for the same price.
        val kept = mutableListOf<Int>()
        var at = 0
        while (at < cells.size - 1) {
            val next = (cells.size - 1 downTo at + 2).firstOrNull { line(cells[at], cells[it]) <= best[cells[it]] - best[cells[at]] + 0.5 } ?: (at + 1)
            kept += cells[next]
            at = next
        }
        val end = if (exact) DemoSpot(bx, by) else centre(goal)
        return DemoRoute(kept.dropLast(1).map(::centre) + end, end, exact)
    }
    private fun line(a: Int, b: Int): Double {
        val from = centre(a)
        val to = centre(b)
        val length = hypot(to.x - from.x, to.y - from.y) / DemoMap.RES
        val steps = max(1, (length * 2).toInt())
        var total = 0.0
        for (i in 1..steps) {
            val t = i.toDouble() / steps
            val cost = price[cell(from.x + (to.x - from.x) * t, from.y + (to.y - from.y) * t)]
            if (cost == BLOCKED) return BLOCKED
            total += cost * length / steps
        }
        return total
    }

    /** The most promising open edge of the map: large and near. */
    fun frontier(x: Double, y: Double, avoid: List<DemoSpot>): DemoSpot? {
        val w = map.width
        val edge = price.indices.filterTo(sortedSetOf()) { at ->
            price[at] == 1.0 && at % w in 1..<w - 1 && at in w..<price.size - w && intArrayOf(at - 1, at + 1, at - w, at + w).any { map.cells[it] == DemoMap.UNSEEN }
        }
        val best = costs(cell(x, y)).best
        var top = 0.0
        var found: DemoSpot? = null
        while (edge.isNotEmpty()) {
            val group = mutableListOf(edge.pollFirst()!!)
            var next = 0
            while (next < group.size) {
                val at = group[next++]
                for (step in intArrayOf(-1, 1, -w, w, -w - 1, -w + 1, w - 1, w + 1)) if (edge.remove(at + step)) group += at + step
            }
            if (group.size < 4) continue
            val points = group.map(::centre)
            val mx = points.sumOf { it.x } / group.size
            val my = points.sumOf { it.y } / group.size
            val target = group.minBy { hypot(centre(it).x - mx, centre(it).y - my) }
            val spot = centre(target)
            if (best[target] == BLOCKED || avoid.any { hypot(it.x - spot.x, it.y - spot.y) < 0.4 }) continue
            val score = group.size * DemoMap.RES / (1 + best[target] * DemoMap.RES)
            if (score > top) { top = score; found = spot }
        }
        return found
    }

    private companion object {
        const val CLEARANCE = 0.13
        const val BLOCKED = Double.POSITIVE_INFINITY
    }
}
