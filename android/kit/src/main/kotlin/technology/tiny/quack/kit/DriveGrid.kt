package technology.tiny.quack.kit

/** Lays several camera pictures out as big as the room allows, all of them in sight. */
data class DriveGrid(
    val columns: Int,
    /** The size of one picture, in the unit of the room. */
    val width: Double,
    val height: Double,
    /** Even the best layout makes them too small, so the person scrolls instead. */
    val scrolls: Boolean,
) {
    companion object {
        fun fit(count: Int, width: Double, height: Double, gap: Double = 8.0, least: Double = 96.0, aspect: Double = 4.0 / 3): DriveGrid {
            val all = (1..maxOf(1, count)).map { columns ->
                val rows = (count + columns - 1) / columns
                val wide = (width - gap * (columns - 1)) / columns
                val high = (height - gap * (rows - 1)) / maxOf(1, rows)
                val tile = minOf(wide, high * aspect)
                DriveGrid(columns, tile, tile / aspect, scrolls = false)
            }
            // Fewer rows look calmer, so they win while they cost little of the size.
            val most = all.maxOf { it.width }
            if (most >= least) all.lastOrNull { it.width >= maxOf(least, most * 0.8) }?.let { return it }
            val columns = maxOf(1, ((width + gap) / (least + gap)).toInt())
            val tile = maxOf(1.0, (width - gap * (columns - 1)) / columns)
            return DriveGrid(columns, tile, tile / aspect, scrolls = true)
        }
    }
}
