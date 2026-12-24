package technology.tiny.quack.kit

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Where a zone of the distance sensor is in the camera's picture, as shares of its width and height. */
data class DepthSpot(val x: Double, val y: Double) {
    companion object : Reads<DepthSpot> {
        override fun read(json: JSON): DepthSpot? = json.doubles?.takeIf { it.size == 2 }?.let { DepthSpot(it[0], it[1]) }
    }
}

/**
 * What the distance sensor in the head says about the camera's picture. `hits` are its zones that measured something there.
 * Places count in heights of the picture, so that a step to the side is as long as one down. The arithmetic is the web
 * page's (`frontend/src/distance.ts`), so that both say the same number at the same place.
 *
 * @param gap how far apart two zones side by side are
 */
class DepthField(private val rows: Int, private val cols: Int, val hits: List<Hit>, val gap: Double, val aspect: Double) {
    data class Hit(val zone: Int, val mm: Double, val x: Double, val y: Double)
    /** `sure` goes from 1 to 0 where the sensor's view ends. */
    data class Measured(val mm: Double, val sure: Double)
    data class Part(val key: Int, val mm: Double, val x: Double, val y: Double)

    /** How far away things are at a place, from the zones around it. */
    fun measure(x: Double, y: Double): Measured? {
        var sum = 0.0; var all = 0.0
        for (hit in hits) {
            val apart = ((hit.x - x) * (hit.x - x) + (hit.y - y) * (hit.y - y)) / (gap * gap)
            if (apart > 7) continue
            val weight = exp(-apart)
            // Between a near and a far thing there is nothing halfway, so the near one counts more.
            sum += weight / hit.mm; all += weight
        }
        return if (all > 0) Measured(all / sum, ((all - 0.8) / 1.4).coerceIn(0.0, 1.0)) else null
    }

    /**
     * How many millimetres away a thing in a box is, or null where the sensor does not look. Around a thing the box also has
     * some of what is behind it, so the nearer zones in it count.
     */
    fun inBox(box: List<Double>): Double? {
        if (box.size != 4) return null
        val left = box[0] * aspect; val right = box[2] * aspect
        val inside = hits.filter { it.x in left..right && it.y in box[1]..box[3] }
        if (inside.isNotEmpty()) return share(inside.map { it.mm }, 0.25)
        return measure((left + right) / 2, (box[1] + box[3]) / 2)?.takeIf { it.sure > 0.5 }?.mm
    }

    /** The nearest distance in each ninth of what the sensor sees, at the middle of that ninth. */
    fun ninths(): List<Part> = hits.groupBy { it.zone / cols * 3 / rows * 3 + it.zone % cols * 3 / cols }.toSortedMap()
        .map { (key, all) -> Part(key, all.minOf { it.mm }, all.sumOf { it.x } / all.size, all.sumOf { it.y } / all.size) }

    /** A small picture to lay over the camera's: blue, stronger where things are nearer, and nothing where the sensor does not look. */
    fun wash(wide: Int, tall: Int): IntArray = IntArray(wide * tall) { i ->
        val at = measure((i % wide + 0.5) / wide * aspect, (i / wide + 0.5) / tall)
        val strength = if (at == null) 0 else (MOST * Depth.nearness(at.mm) * at.sure).roundToInt()
        if (strength == 0) 0 else strength shl 24 or BLUE
    }

    companion object {
        /** Of 255, so that the picture under it stays clear. */
        const val MOST = 72
        private const val BLUE = 0x184EFF
        internal fun share(values: List<Double>, part: Double): Double = values.sorted()[((values.size - 1) * part).toInt()]
    }
}

/** What to draw over a picture of this shape. Nothing when no zone has a place in it. */
fun Depth.field(aspect: Double): DepthField? {
    val at = at?.takeIf { isWhole } ?: return null
    val spots = mm.mapIndexed { i, far -> at[i]?.let { spot -> far?.let { DepthField.Hit(i, it, spot.x * aspect, spot.y) } } }
    val gaps = spots.indices.mapNotNull { i ->
        val here = spots[i]; val next = if (i % cols < cols - 1) spots[i + 1] else null
        if (here == null || next == null) null else hypot(next.x - here.x, next.y - here.y)
    }
    val gap = if (gaps.isEmpty()) 0.0 else DepthField.share(gaps, 0.5)
    return if (gap > 0) DepthField(rows, cols, spots.filterNotNull(), gap, aspect) else null
}

/** A sensor trembles by a centimetre or two. After `old`, small changes come in slowly and large ones at once. */
fun Depth.settled(old: Depth?): Depth {
    if (old == null || old.mm.size != mm.size) return this
    return copy(mm = mm.zip(old.mm) { now, before -> if (now == null || before == null || abs(now - before) > before * 0.12) now else before + (now - before) * 0.2 })
}
