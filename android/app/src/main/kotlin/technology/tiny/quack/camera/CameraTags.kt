package technology.tiny.quack.camera

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.min
import kotlin.math.roundToInt
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.kit.AprilTag
import technology.tiny.quack.kit.Clock
import technology.tiny.quack.kit.MapLength
import technology.tiny.quack.kit.TagPoint
import technology.tiny.quack.kit.TagReading
import technology.tiny.quack.kit.VideoFeed
import technology.tiny.quack.look.QuackColors
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.hex
import technology.tiny.quack.map.hasHelper
import technology.tiny.quack.settings.Haptic

/** Marks on the AprilTags of the picture, as on the dashboard. They are read while drawing, so a new picture composes nothing. `far` says how far away each is. */
@Composable
internal fun CameraTags(feed: VideoFeed, far: Boolean, modifier: Modifier = Modifier) {
    val picks = AppModel.shared.chat.tags
    val words = rememberTextMeasurer(cacheSize = 32)
    val colors = Theme.colors
    val fades by remember(feed) { derivedStateOf { feed.frame?.tags?.tags.orEmpty().any { it.late } } }
    val beat = remember { mutableLongStateOf(0) }
    // A tag fades between two pictures too, and also when no other one comes.
    if (fades) LaunchedEffect(Unit) { while (true) withFrameNanos { beat.longValue = it } }
    LaunchedEffect(feed, picks) { snapshotFlow { feed.frame?.tags }.collect { if (it != null) picks.see(it.tags) } }
    Haptic(HapticFeedbackType.SegmentTick, picks.taps)
    Canvas(modifier) {
        val reading = feed.frame?.tags ?: return@Canvas
        if (fades) beat.longValue
        tags(reading, far, picks::has, colors, words, Clock.now())
    }
}

private val shell = hex(0xFFF5D8)
private val casing = hex(0x222322)
/** The usual colours of a tag's axes, bright enough for any picture. */
private val axes = listOf("X" to hex(0xFF5A4E), "Y" to hex(0x45E08A), "Z" to hex(0x5CB0FF))
private val letter = tagLetters.copy(fontSize = 10.sp)

private fun DrawScope.tags(reading: TagReading, far: Boolean, picked: (AprilTag) -> Boolean, colors: QuackColors, words: TextMeasurer, now: Double) {
    fun alpha(tag: AprilTag) = if (tag.late) TagWords.fade(now - tag.at, TagReading.HOLD) else 1f
    val marks = tagMarks(reading, size, words, far)
    for (one in marks) {
        val alpha = alpha(one.tag)
        val outline = Path().apply { one.corners.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }; close() }
        if (picked(one.tag)) drawPath(outline, colors.green, 0.28f * alpha)
        line(outline, if (picked(one.tag)) colors.green else shell, alpha)
        one.tips.forEachIndexed { i, tip -> arrow(reading.at(one.tag.center, size), tip, axes[i].second, axes[i].first.takeIf { one.words != null }, words, alpha) }
    }
    // The words come last, or the next tag's lines would cross them.
    for (one in marks) {
        val place = one.label ?: continue
        val from = Offset(place.left + 6.dp.toPx(), place.top + 1.dp.toPx())
        if (picked(one.tag)) { drawRoundRect(colors.green, place.topLeft, place.size, CornerRadius(7.dp.toPx()), alpha = alpha(one.tag)); drawText(one.words!!, colors.onGreen, from, alpha(one.tag), drawStyle = Fill) }
        else cased(one.words!!, shell, from, alpha(one.tag))
    }
}
/** Dark under it, or it is lost on a bright wall. */
private fun DrawScope.line(path: Path, color: Color, alpha: Float) {
    drawPath(path, casing, 0.55f * alpha, Stroke(4.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(path, color, alpha, Stroke(2.25.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}
private fun DrawScope.cased(words: TextLayoutResult, color: Color, at: Offset, alpha: Float) {
    drawText(words, casing, at, alpha, drawStyle = Stroke(3.5.dp.toPx(), join = StrokeJoin.Round))
    // The words keep the style they were drawn with before.
    drawText(words, color, at, alpha, drawStyle = Fill)
}
private fun DrawScope.arrow(from: Offset, to: Offset, color: Color, name: String?, words: TextMeasurer, alpha: Float) {
    val long = (to - from).getDistance()
    if (long < 1) return
    val way = (to - from) / long
    val head = min(long / 2, 6.dp.toPx())
    fun wing(side: Float) = Offset(to.x - head * (way.x + side * way.y * 0.6f), to.y - head * (way.y - side * way.x * 0.6f))
    line(Path().apply { moveTo(from.x, from.y); lineTo(to.x, to.y); wing(1f).let { moveTo(it.x, it.y) }; lineTo(to.x, to.y); wing(-1f).let { lineTo(it.x, it.y) } }, color, alpha)
    val text = words.measure(name ?: return, letter)
    cased(text, color, to + way * (text.size.height * 0.55f) - Offset(text.size.width / 2f, text.size.height / 2f), alpha)
}

/** The tags for TalkBack and other helpers: buttons nobody sees, each where its tag is. `place` is the picture's. */
@Composable
internal fun CameraTagsSpoken(feed: VideoFeed, place: Rect) {
    if (!hasHelper()) return
    val picks = AppModel.shared.chat.tags
    // The distance trembles a little with each picture. Said in tenths, it stays the same button.
    val all by remember(feed) { derivedStateOf { feed.frame?.tags?.tags.orEmpty().map { it.copy(corners = emptyList(), center = nowhere, axes = null, distance = it.distance?.let { far -> (far * 10).roundToInt() / 10.0 }, at = 0.0, late = false) } } }
    Layout({
        for (tag in all) {
            val picked = picks.has(tag)
            Box(Modifier.size(48.dp).semantics {
                contentDescription = listOfNotNull(tag.name, "tag ${tag.id}", tag.distance?.let { "${MapLength.words(it)} away" }).joinToString(", ").replaceFirstChar(Char::uppercase)
                role = Role.Button; selected = picked; stateDescription = if (picked) "Picked" else "Not picked"
                onClick(if (picked) "Take it away" else "Pick it for the agent") { picks.toggle(tag); true }
            })
        }
    }, Modifier.fillMaxSize()) { marks, room ->
        val ready = marks.map { it.measure(room.copy(minWidth = 0, minHeight = 0)) }
        layout(room.maxWidth, room.maxHeight) {
            val reading = feed.frame?.tags ?: return@layout
            ready.forEachIndexed { i, mark ->
                val at = reading.tags.getOrNull(i)?.center ?: return@forEachIndexed
                mark.place((place.left + at.x / reading.width * place.width).roundToInt() - mark.width / 2, (place.top + at.y / reading.height * place.height).roundToInt() - mark.height / 2)
            }
        }
    }
}
private val nowhere = TagPoint(0.0, 0.0)
