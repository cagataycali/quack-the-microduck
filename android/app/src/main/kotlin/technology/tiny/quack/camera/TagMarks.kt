package technology.tiny.quack.camera

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import technology.tiny.quack.kit.AprilTag
import technology.tiny.quack.kit.MapLength
import technology.tiny.quack.kit.TagPoint
import technology.tiny.quack.kit.TagReading
import technology.tiny.quack.look.monospacedDigit

/** A tag on the screen, with the words beside it. What draws it and what has to keep clear of it both ask here. */
internal class TagMark(val tag: AprilTag, val corners: List<Offset>, val tips: List<Offset>, val words: TextLayoutResult?, val label: Rect?) {
    val outline: Rect get() = around(corners)
    /** The tag and its words. */
    val whole: Rect get() = around(corners + listOfNotNull(label?.topLeft, label?.bottomRight))
    /** And its arrows, each with the letter beyond its tip. */
    val covered: Rect get() {
        val letter = words?.size?.height?.toFloat() ?: 0f
        return around(tips.flatMap { listOf(it - Offset(letter, letter), it + Offset(letter, letter)) } + whole.topLeft + whole.bottomRight)
    }
}
internal val tagLetters = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Bold).monospacedDigit()

/** All tags of a reading in a picture of this size. With `far` the words say how far away each is. */
internal fun Density.tagMarks(reading: TagReading, room: Size, measurer: TextMeasurer, far: Boolean): List<TagMark> {
    val corners = reading.tags.map { tag -> tag.corners.map { reading.at(it, room) } }
    val tips = reading.tags.map { tag -> tag.axes.orEmpty().map { reading.at(it, room) } }
    // Too small a picture for words: the marks alone still help.
    if (room.width < 220.dp.toPx()) return reading.tags.mapIndexed { i, tag -> TagMark(tag, corners[i], tips[i], null, null) }
    val words = reading.tags.map { measurer.measure(TagWords.of(it, far), tagLetters, maxLines = 1, softWrap = false) }
    val places = TagWords.places(corners.map(::around), words.map { Size(it.size.width + 12.dp.toPx(), it.size.height + 2.dp.toPx()) }, room)
    return reading.tags.mapIndexed { i, tag -> TagMark(tag, corners[i], tips[i], words[i], places[i]) }
}
internal fun TagReading.at(p: TagPoint, room: Size) = Offset(((p.x + 0.5) / width * room.width).toFloat(), ((p.y + 0.5) / height * room.height).toFloat())
private fun around(points: List<Offset>) = Rect(points.minOf { it.x }, points.minOf { it.y }, points.maxOf { it.x }, points.maxOf { it.y })

/** The words beside the tags. Only numbers here, so that tests can check them. */
internal object TagWords {
    fun of(tag: AprilTag, far: Boolean = false): String = listOfNotNull(tag.name?.let { "${tag.id} $it" } ?: "${tag.id}", tag.distance?.takeIf { far && it > 0 }?.let(MapLength::words)).joinToString(" · ")
    /** How much of something that was missed is still seen: it goes slowly at first. */
    fun fade(late: Double, hold: Double): Float { val t = (late / hold).coerceIn(0.0, 1.0); return (1 - t * t).toFloat() }

    /** Below each tag, or above one at the lower edge, and further down while other words are there already. */
    fun places(tags: List<Rect>, words: List<Size>, room: Size): List<Rect> {
        val taken = mutableListOf<Rect>()
        for ((tag, one) in tags zip words) {
            val gap = one.height * 0.3f
            val x = (tag.center.x - one.width / 2).coerceIn(0f, maxOf(0f, room.width - one.width))
            var y = tag.bottom + gap
            if (y + one.height > room.height) y = maxOf(0f, tag.top - gap - one.height)
            while (taken.any { it.overlaps(Rect(Offset(x, y), one)) }) y += one.height
            taken += Rect(Offset(x, y), one)
        }
        return taken
    }
    /**
     * Where a button for each tag goes: below, or where something else lies there above, to the right or to the left.
     * `wholes` are the tags with their words. `free` is the part of the picture that is seen, and `others` lie over it.
     */
    fun buttons(tags: List<Rect>, wholes: List<Rect>, sizes: List<Size>, free: Rect, others: List<Rect> = emptyList()): List<Rect> {
        val taken = others.toMutableList()
        return tags.indices.map { i ->
            val tag = tags[i]; val whole = wholes[i]; val one = sizes[i]
            fun at(x: Float, y: Float) = Rect(Offset(x.coerceIn(free.left, maxOf(free.left, free.right - one.width)), y.coerceIn(free.top, maxOf(free.top, free.bottom - one.height))), one)
            val x = tag.center.x - one.width / 2; val y = tag.center.y - one.height / 2
            val ways = listOf(at(x, whole.bottom), at(x, whole.top - one.height), at(tag.right, y), at(tag.left - one.width, y))
            fun clear(way: Rect) = taken.none(way::overlaps)
            // Pushed back into the picture it may lie on its own tag, which is only the last choice.
            (ways.firstOrNull { clear(it) && !it.overlaps(tag) } ?: ways.firstOrNull(::clear) ?: ways[1]).also { taken += it }
        }
    }
}
