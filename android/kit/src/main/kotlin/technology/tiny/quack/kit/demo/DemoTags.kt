package technology.tiny.quack.kit

/**
 * Two printed tags, always at the same place in the practice camera's picture, so that picking them can be tried and tested
 * without a duck. The numbers are what the dashboard measures in such a picture of 640 × 480 pixels.
 */
internal class DemoTag(val id: Int, val name: String?, val away: Double?, val corners: List<List<Double>>, val center: List<Double>, val axes: List<List<Double>>, private val rows: List<String>) {
    val json: JSON get() = json("id" to id, "corners_px" to corners, "center_px" to center, "axes_px" to axes, "name" to name, "distance_m" to away)

    fun paint(page: DemoPage, scale: Double) {
        /** A square of the tag, which has eight in each direction with its black edge, in the picture. */
        fun cell(x0: Double, y0: Double, x1: Double, y1: Double, color: Int) {
            fun at(x: Double, y: Double, k: Int): Float {
                val (a, b, c, d) = corners.map { it[k] }
                return (((a * (1 - x / 8) + b * x / 8) * (1 - y / 8) + (d * (1 - x / 8) + c * x / 8) * y / 8 + 0.5) * scale).toFloat()
            }
            page.fill(floatArrayOf(at(x0, y0, 0), at(x0, y0, 1), at(x1, y0, 0), at(x1, y0, 1), at(x1, y1, 0), at(x1, y1, 1), at(x0, y1, 0), at(x0, y1, 1)), color)
        }
        cell(-1.2, -1.2, 9.2, 9.2, PAPER)
        cell(0.0, 0.0, 8.0, 8.0, INK)
        rows.forEachIndexed { y, row ->
            // White squares side by side are one, so that no thin line shows between them.
            for (run in WHITE.findAll(row)) cell(run.range.first + 1.0, y + 1.0, run.range.last + 2.0, y + 2.0, PAPER)
        }
    }

    companion object {
        private const val PAPER = 0xFFFBFAF6.toInt()
        private const val INK = 0xFF1C1C1E.toInt()
        private val WHITE = Regex("\\.+")

        val all = listOf(
            DemoTag(
                12, null, null, listOf(listOf(413.5, 184.9), listOf(457.8, 185.1), listOf(465.5, 238.0), listOf(420.8, 240.9)), listOf(440.0, 212.0),
                listOf(listOf(482.1, 210.7), listOf(432.6, 158.4), listOf(482.7, 198.8)), listOf("#.#..#", "#.#.##", "..##.#", ".##.##", "#.#...", "####.#"),
            ),
            DemoTag(
                198, "Sock basket", 0.315, listOf(listOf(228.9, 204.5), listOf(289.4, 204.9), listOf(283.3, 274.2), listOf(221.8, 270.0)), listOf(255.0, 238.0),
                listOf(listOf(319.6, 240.4), listOf(261.5, 172.1), listOf(216.7, 226.3)), listOf(".#...#", "..#.##", "#..###", ".###.#", ".#.##.", "..#..."),
            ),
        )
        /** What the dashboard sends before a picture that was asked for with its tags. */
        fun header(at: Double): JSON = json(
            "frame_time" to at, "frame_age_ms" to 24.5, "unavailable" to false, "wait_ms" to 61.2,
            "apriltags" to json("size" to listOf(640, 480), "tags" to all.map { it.json }, "lens_corrected" to true, "lane" to null, "issue" to "incomplete"),
        )
    }
}
