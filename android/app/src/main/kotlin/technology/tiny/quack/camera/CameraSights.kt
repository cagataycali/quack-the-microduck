package technology.tiny.quack.camera

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import technology.tiny.quack.kit.Clock
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.Followed
import technology.tiny.quack.kit.JSON
import technology.tiny.quack.kit.Seen
import technology.tiny.quack.kit.near
import technology.tiny.quack.kit.shownBoxes
import technology.tiny.quack.kit.titled
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.hex
import technology.tiny.quack.look.monospacedDigit
import technology.tiny.quack.settings.AppPreferences

/** Frames around what the duck recognises, unless they are switched off, and marks on the ball or the dot it plays with. `duck` is read while drawing. With `depth` each says how far away it is. */
@Composable
internal fun CameraSights(duck: () -> Duck?, modifier: Modifier = Modifier, depth: CameraDepth? = null) {
    val now by rememberUpdatedState(duck)
    val words = rememberTextMeasurer()
    val amber = Theme.amber
    val glide = remember { SightGlide() }
    LaunchedEffect(Unit) { snapshotFlow { now()?.live }.collect { glide.show(it?.shownBoxes.orEmpty(), Clock.now()) } }
    val moves by remember { derivedStateOf { glide.marks.any { glide.moves(it) } } }
    if (moves) LaunchedEffect(Unit) { while (true) withFrameNanos { glide.now = Clock.now() } }
    Canvas(modifier) {
        if (AppPreferences.cameraObjects) for (mark in glide.marks) if (mark.to.size == 4) mark.box(glide.now).let { frame(it, mark.last, amber, words, mark.alpha(glide.now), depth?.behind(it).orEmpty()) }
        val play = now()?.play ?: return@Canvas
        mark(play["ball"], play["ball"]["r"].double ?: 0.03, hex(0xD79BFF))
        mark(play["laser"], 0.015, hex(0xFF5A4E))
    }
}

/** The boxes on their way: they come a few times a second at most, and between two of them the eye follows. */
internal class SightGlide {
    class Mark(val last: Followed, private val from: List<Double>, private val since: Double) {
        val to: List<Double> get() = last.seen.box
        /** How far it is on its way, 0…1. */
        private fun way(now: Double) = ((now - since) / 0.25).coerceIn(0.0, 1.0)
        fun box(now: Double): List<Double> = if (from.size != to.size) to else to.mapIndexed { i, v -> from[i] + (v - from[i]) * way(now) }
        fun alpha(now: Double): Float = if (last.late) TagWords.fade(now - last.at, Followed.KEEP) else 1f
        fun rests(now: Double): Boolean = !last.late && (from == to || way(now) == 1.0)
        fun next(to: Followed, now: Double) = if (to.seen.box == this.to) Mark(to, from, since) else Mark(to, box(now), now)
    }
    var marks by mutableStateOf<List<Mark>>(emptyList()); private set
    /** The time that is drawn. */
    var now by mutableDoubleStateOf(0.0)
    fun moves(mark: Mark): Boolean = !mark.rests(now)

    /** Hears every state of the duck, so a box that stays where it is was seen just now. */
    fun show(boxes: List<Seen>, at: Double) {
        if (marks.isEmpty() && boxes.isEmpty()) return
        now = at
        val before = marks.associateBy { it.last.key }
        marks = Followed.follow(marks.map { it.last }, boxes, at).map { one -> before[one.key]?.next(one, at) ?: Mark(one, one.seen.box, at) }
    }
}

private fun DrawScope.frame(place: List<Double>, one: Followed, amber: Color, words: TextMeasurer, alpha: Float, far: String) {
    val seen = one.seen
    val (left, top, right, bottom) = place.map { it.toFloat() }
    val box = Rect(left * size.width, top * size.height, maxOf(left, right) * size.width, maxOf(top, bottom) * size.height)
    val round = CornerRadius(8.dp.toPx())
    // Dark under it, or the frame is lost on a bright wall.
    drawRoundRect(Color.Black, box.topLeft, box.size, round, Stroke(4.dp.toPx()), 0.35f * alpha)
    drawRoundRect(amber, box.topLeft, box.size, round, Stroke(2.dp.toPx()), alpha)
    // Too small a picture for words: the frames alone still help.
    if (size.width < 220.dp.toPx()) return
    val text = words.measure(listOfNotNull(seen.label.titled, seen.score?.let { "${near(it * 100)}%" }).joinToString(" ") + far, label, maxLines = 1, softWrap = false)
    val tag = Size(text.size.width + 12.dp.toPx(), text.size.height + 4.dp.toPx())
    // Over a small thing the words stand above it instead of hiding it.
    val inside = box.width >= 130.dp.toPx() && box.height >= 40.dp.toPx()
    val y = if (inside) box.top + 4.dp.toPx() else if (box.top > tag.height + 4.dp.toPx()) box.top - tag.height - 4.dp.toPx() else box.bottom + 4.dp.toPx()
    val x = (box.left + if (inside) 4.dp.toPx() else 0f).coerceIn(0f, maxOf(0f, size.width - tag.width))
    drawRoundRect(amber, Offset(x, y), tag, CornerRadius(6.dp.toPx()), alpha = alpha)
    drawText(text, topLeft = Offset(x + 6.dp.toPx(), y + 2.dp.toPx()), alpha = alpha)
}
private val label = TextStyle(Color.Black, 12.sp, FontWeight.SemiBold).monospacedDigit()

private fun DrawScope.mark(thing: JSON, radius: Double, color: Color) {
    val x = thing["at"][0].double ?: return
    val y = thing["at"][1].double ?: return
    drawCircle(color, (radius * size.width).toFloat(), Offset((x * size.width).toFloat(), (y * size.height).toFloat()), style = Stroke(2.5.dp.toPx()))
}
