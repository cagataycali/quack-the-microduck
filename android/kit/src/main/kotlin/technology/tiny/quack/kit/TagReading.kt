package technology.tiny.quack.kit

import kotlin.math.hypot
import kotlin.math.max

/** A place in the camera's picture, in its pixels. Whole numbers mean the middle of a pixel, so the edge is at -0.5. */
data class TagPoint(val x: Double, val y: Double) {
    fun distance(to: TagPoint): Double = hypot(x - to.x, y - to.y)

    companion object : Reads<TagPoint> {
        override fun read(json: JSON): TagPoint? = json.doubles?.takeIf { it.size == 2 }?.let { TagPoint(it[0], it[1]) }
    }
}

/** An AprilTag in the camera's picture. */
data class AprilTag(
    val id: Int,
    /** Around its black square, from the top left as it is printed. */
    val corners: List<TagPoint>,
    val center: TagPoint,
    /** The tips of its arrows X, Y and Z. A camera whose lens nobody measured has none. */
    val axes: List<TagPoint>? = null,
    /** What it stands for, and how many metres it is away: only for tags of the printed set. */
    val name: String? = null,
    val distance: Double? = null,
    /** When it was measured, on [Clock]. */
    val at: Double = 0.0,
    /** This picture misses it. It was in one just before. */
    val late: Boolean = false,
) {
    /** How long its edges are in the picture. */
    val side: Double get() = corners.indices.sumOf { corners[it].distance(corners[(it + 1) % corners.size]) } / corners.size

    companion object : Reads<AprilTag> {
        override fun read(json: JSON): AprilTag? {
            val corners = json["corners_px"].every(TagPoint)?.takeIf { it.size == 4 } ?: return null
            return AprilTag(
                json["id"].int ?: return null, corners, json["center_px"].read(TagPoint) ?: TagPoint(corners.sumOf { it.x } / 4, corners.sumOf { it.y } / 4),
                json["axes_px"].every(TagPoint)?.takeIf { it.size == 3 }, json["name"].string?.ifEmpty { null }, json["distance_m"].double,
            )
        }
    }
}

/** The AprilTags of one picture. They belong to that picture only, so [VideoFrame] keeps both together. */
data class TagReading(val width: Int, val height: Int, val tags: List<AprilTag>) {
    /** The tag that a finger at this point means: the nearest within `reach` of its middle, and all of a large one. */
    fun near(point: TagPoint, reach: Double): AprilTag? = tags.filter { it.center.distance(point) <= max(reach, it.side / 2) }.minByOrNull { it.center.distance(point) }
    /** The middle of a tag as the head's `aim` command wants it: from -1 to 1, across and down the picture. */
    fun aim(tag: AprilTag): TagPoint = TagPoint((2 * tag.center.x + 1) / width - 1, (2 * tag.center.y + 1) / height - 1)

    companion object : Reads<TagReading> {
        /** How long a tag stays, fading out, after the last picture that showed it. */
        const val HOLD = 0.4

        override fun read(json: JSON): TagReading? =
            TagReading(json["size"][0].int ?: return null, json["size"][1].int ?: return null, json["tags"].list(AprilTag) ?: emptyList())

        /**
         * What to draw after `last` when a picture says `next`. A picture that misses a tag must not make it blink, and
         * the arrows follow without trembling.
         */
        fun steady(last: TagReading?, next: TagReading?, now: Double): TagReading? {
            val known = last?.takeIf { next == null || it.width == next.width && it.height == next.height }
            val before = known?.tags.orEmpty().filterTo(mutableListOf()) { now - it.at < HOLD }
            val tags = next?.tags.orEmpty().map { tag ->
                val same = before.filter { it.id == tag.id }.minByOrNull { it.center.distance(tag.center) }
                before.remove(same)
                tag.copy(axes = tag.axes?.mapIndexed { i, tip -> same?.axes?.let { between(tip, tag.center, it[i], same.center) } ?: tip }, at = now, late = false)
            }
            val late = before.map { it.copy(late = true) }
            if (next == null) return if (late.isEmpty()) null else known!!.copy(tags = late)
            return next.copy(tags = (tags + late).sortedBy { it.id })
        }
        /** Half of the way an arrow has turned. It moves with its tag at once. */
        private fun between(tip: TagPoint, center: TagPoint, old: TagPoint, oldCenter: TagPoint) =
            TagPoint(center.x + (tip.x - center.x + old.x - oldCenter.x) / 2, center.y + (tip.y - center.y + old.y - oldCenter.y) / 2)
    }
}
