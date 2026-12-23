package technology.tiny.quack.kit

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** What draws an outline: the phone's own path, or a test's. */
interface MapPen {
    fun move(x: Double, y: Double)
    fun curve(controlX: Double, controlY: Double, x: Double, y: Double)
    fun close()
}

/** Turns the map's square cells into smooth outlines, in cells from the grid's corner with y up. */
object MapTrace {
    /** Walls keep their place and thickness; only the stairs are smoothed away. */
    fun walls(grid: Grid, cols: IntRange, rows: IntRange): List<List<MapPoint>> =
        outline(field(cols, rows) { c, r -> grid.cell(c, r) == Grid.Cell.wall }.blurred(1.0 / 8), 0.35)
    /** The seen floor, running under the walls so that no gap shows between them. */
    fun floor(grid: Grid, cols: IntRange, rows: IntRange): List<List<MapPoint>> =
        outline(field(cols, rows) { c, r -> grid.cell(c, r) != Grid.Cell.unseen }.blurred(1.0 / 4).blurred(1.0 / 4), 0.4)

    internal class Field(val col0: Int, val row0: Int, val width: Int, val height: Int, val values: DoubleArray) {
        operator fun get(x: Int, y: Int): Double = if (x >= 0 && y >= 0 && x < width && y < height) values[y * width + x] else 0.0
        /** Each value takes `side` from either neighbour, first along rows and then along columns. */
        fun blurred(side: Double): Field {
            val middle = 1 - 2 * side
            fun next(from: Field, dx: Int, dy: Int) = Field(col0, row0, width, height, DoubleArray(values.size) { i ->
                val x = i % width; val y = i / width
                from[x, y] * middle + (from[x - dx, y - dy] + from[x + dx, y + dy]) * side
            })
            return next(next(this, 1, 0), 0, 1)
        }
    }
    private fun field(cols: IntRange, rows: IntRange, inside: (Int, Int) -> Boolean): Field {
        // An empty rim closes every outline.
        val c0 = cols.first - 2; val r0 = rows.first - 2
        val w = cols.last - cols.first + 5; val h = rows.last - rows.first + 5
        val values = DoubleArray(w * h)
        for (r in rows) for (c in cols) if (inside(c, r)) values[(r - r0) * w + c - c0] = 1.0
        return Field(c0, r0, w, h, values)
    }

    /** Marching squares: closed outlines around everything above `level`, holes included. Fill them with the even-odd rule. */
    internal fun outline(f: Field, level: Double): List<List<MapPoint>> {
        // An edge between two samples has a number; an outline goes from edge to edge.
        fun flat(x: Int, y: Int) = (y * f.width + x) * 2
        fun upright(x: Int, y: Int) = (y * f.width + x) * 2 + 1
        val next = IntArray(f.width * f.height * 2) { -1 }
        for (y in 0 until f.height - 1) for (x in 0 until f.width - 1) {
            val a = f[x, y]; val b = f[x + 1, y]; val c = f[x + 1, y + 1]; val d = f[x, y + 1]
            val kind = (if (a > level) 1 else 0) + (if (b > level) 2 else 0) + (if (c > level) 4 else 0) + (if (d > level) 8 else 0)
            if (kind == 0 || kind == 15) continue
            val low = flat(x, y); val high = flat(x, y + 1); val left = upright(x, y); val right = upright(x + 1, y)
            // Two corners across are together when the middle is inside too.
            val together = (a + b + c + d) / 4 > level
            // The inside stays on the left hand.
            when (kind) {
                1 -> next[low] = left
                2 -> next[right] = low
                3 -> next[right] = left
                4 -> next[high] = right
                6 -> next[high] = low
                7 -> next[high] = left
                8 -> next[left] = high
                9 -> next[low] = high
                11 -> next[right] = high
                12 -> next[left] = right
                13 -> next[low] = right
                14 -> next[left] = low
                5 -> if (together) { next[low] = right; next[high] = left } else { next[low] = left; next[high] = right }
                else -> if (together) { next[right] = high; next[left] = low } else { next[right] = low; next[left] = high }
            }
        }
        fun point(edge: Int): MapPoint {
            val at = edge / 2; val x = at % f.width; val y = at / f.width; val up = edge % 2 == 1
            val from = f[x, y]; val to = if (up) f[x, y + 1] else f[x + 1, y]
            val t = (level - from) / (to - from)
            // A sample stands for the middle of its cell.
            return MapPoint(f.col0 + x + 0.5 + if (up) 0.0 else t, f.row0 + y + 0.5 + if (up) t else 0.0)
        }
        val loops = mutableListOf<List<MapPoint>>()
        for (start in next.indices) {
            if (next[start] < 0) continue
            val loop = mutableListOf<MapPoint>()
            var edge = start
            while (edge >= 0) {
                loop += point(edge)
                val following = next[edge]
                next[edge] = -1
                edge = if (following == start) -1 else following
            }
            if (loop.size > 2) loops += loop
        }
        return loops
    }

    /** A soft curve through the middles of an outline's sides. */
    fun path(loops: List<List<MapPoint>>, pen: MapPen) {
        for (loop in loops) {
            if (loop.size <= 2) continue
            val last = loop.last(); val first = loop[0]
            pen.move((last.x + first.x) / 2, (last.y + first.y) / 2)
            for ((i, corner) in loop.withIndex()) {
                val after = loop[(i + 1) % loop.size]
                pen.curve(corner.x, corner.y, (corner.x + after.x) / 2, (corner.y + after.y) / 2)
            }
            pen.close()
        }
    }
}

/** The map as a picture: drawn once for a grid, then only moved and scaled. The phone brings the kind of image and the brush. */
class MapPicture<Image : Any>(val image: Image, val area: MapArea) {
    /** Everything the picture depends on. The robot sends the same map again every second or two with another pose. */
    class Key(private val grid: Grid, val dark: Boolean) {
        private val hash = (grid.cells.contentHashCode() * 31 + grid.width) * 2 + if (dark) 1 else 0
        override fun hashCode(): Int = hash
        override fun equals(other: Any?): Boolean = this === other || other is Key && hash == other.hash && dark == other.dark &&
            (grid === other.grid || grid.width == other.grid.width && grid.res == other.grid.res && grid.origin == other.grid.origin && grid.cells.contentEquals(other.grid.cells))
    }
    /** What there is to paint, in pixels with y down. Both are filled with the even-odd rule. */
    class Sheet(val width: Int, val height: Int, val cell: Double, val floor: List<List<MapPoint>>, val walls: List<List<MapPoint>>)

    companion object {
        /** Null while there is nothing to see. Call it away from the main thread. A phone's graphics chip takes no image longer than 4096. */
        fun <Image : Any> draw(grid: Grid, longest: Int = 2048, paint: (Sheet) -> Image?): MapPicture<Image>? {
            if (!grid.hasSeen) return null
            val (cols, rows) = grid.seenArea
            val wide = cols.last - cols.first + 1; val tall = rows.last - rows.first + 1
            // Whole pixels for a cell, except on a map so large that they would not fit.
            val fit = longest.toDouble() / max(wide, tall)
            val cell = if (fit >= 1) min(36, fit.toInt()).toDouble() else fit
            val width = max(1, (wide * cell).roundToInt()); val height = max(1, (tall * cell).roundToInt())
            fun placed(loops: List<List<MapPoint>>) = loops.map { loop -> loop.map { MapPoint((it.x - cols.first) * cell, height - (it.y - rows.first) * cell) } }
            val sheet = Sheet(width, height, cell, placed(MapTrace.floor(grid, cols, rows)), placed(MapTrace.walls(grid, cols, rows)))
            return paint(sheet)?.let { MapPicture(it, grid.area) }
        }
    }
}
