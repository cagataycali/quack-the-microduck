package technology.tiny.quack.kit

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** The duck's floor map. Row 0 is the lowest y, so +y points up on screen. Two maps are equal only when they are the same one. */
class Grid(
    val res: Double,
    val origin: List<Double>,
    val width: Int,
    val height: Int,
    /** One byte for each cell, row after row. See [Cell]. */
    val cells: ByteArray,
    val keyframes: List<Pose> = emptyList(),
    val pose: Pose? = null,
) {
    constructor(res: Double, origin: List<Double>, width: Int, height: Int, cells: String, keyframes: List<Pose> = emptyList(), pose: Pose? = null) :
        this(res, origin, width, height, cells.encodeToByteArray(), keyframes, pose)

    enum class Cell(val byte: Byte) { unseen('?'.code.toByte()), floor('.'.code.toByte()), wall('#'.code.toByte()) }
    /** A place in the grid, which may lie outside of it. */
    data class Spot(val col: Int, val row: Int)
    /** Columns and rows, the last ones included. */
    data class Area(val cols: IntRange, val rows: IntRange)

    // Whether anything was seen, and the first and last column and row where. Found once, because the map's screen asks
    // with every reading and a map can have a million cells.
    private val seen: Area? = edges()
    private fun edges(): Area? {
        if (width <= 0) return null
        var c0 = Int.MAX_VALUE; var c1 = -1; var r0 = -1; var r1 = -1; var row = 0; var start = 0
        while (start < cells.size) {
            val end = min(start + width, cells.size)
            var first = start
            while (first < end && cells[first] == Cell.unseen.byte) first++
            if (first < end) {
                var last = end - 1
                while (cells[last] == Cell.unseen.byte) last--
                c0 = min(c0, first - start); c1 = max(c1, last - start); r1 = row
                if (r0 < 0) r0 = row
            }
            start = end; row++
        }
        return if (c1 < 0) null else Area(c0..c1, r0..r1)
    }

    fun cell(col: Int, row: Int): Cell {
        if (col !in 0 until width || row !in 0 until height) return Cell.unseen
        return when (cells.getOrNull(row * width + col)) { Cell.floor.byte -> Cell.floor; Cell.wall.byte -> Cell.wall; else -> Cell.unseen }
    }
    /** The cell under a point in metres. */
    fun cell(x: Double, y: Double): Spot = Spot(near(floor((x - origin[0]) / res)), near(floor((y - origin[1]) / res)))
    /** The seen part of the map in cells, with a little room around it. */
    val seenArea: Area
        get() {
            val seen = seen ?: return Area(0 until width, 0 until height)
            val pad = max(2, near(0.3 / res))
            return Area(seen.cols.first - pad..seen.cols.last + pad, seen.rows.first - pad..seen.rows.last + pad)
        }
    /** False until the duck has looked around once. */
    val hasSeen: Boolean get() = seen != null
    /** Square metres of floor seen. */
    val floorArea: Double by lazy { cells.count { it == Cell.floor.byte } * res * res }

    companion object : Reads<Grid> {
        override fun read(json: JSON): Grid? {
            val res = json["res_m"].double ?: return null
            val origin = json["origin"].doubles ?: return null
            val width = json["width"].int ?: return null
            val height = json["height"].int ?: return null
            val cells = json["cells"].string?.encodeToByteArray() ?: return null
            // Sizes are compared without multiplying them: a wrong one would be too large for that. Beyond these lengths the
            // way across the map can no longer be counted in cells.
            if (origin.size != 2 || origin.any { abs(it) >= 1e5 } || res !in 0.001..10.0 || width <= 0 || height <= 0) return null
            if (cells.size % width != 0 || cells.size / width != height) return null
            return Grid(res, origin, width, height, cells, json["keyframes"].list(Pose) ?: emptyList(), json["pose"].read(Pose))
        }
    }
}
