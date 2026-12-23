package technology.tiny.quack.camera

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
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
import kotlinx.coroutines.flow.collectLatest
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.JSON
import technology.tiny.quack.kit.Seen
import technology.tiny.quack.kit.near
import technology.tiny.quack.kit.titled
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.hex
import technology.tiny.quack.look.monospacedDigit

/** Frames around what the duck recognises, and marks on the ball or the dot it plays with. `duck` is read while drawing. */
@Composable
fun CameraSights(duck: () -> Duck?, modifier: Modifier = Modifier) {
    val now by rememberUpdatedState(duck)
    val words = rememberTextMeasurer()
    val amber = Theme.amber
    // The boxes come a few times a second. Between two of them they glide, so the eye can follow.
    var from by remember { mutableStateOf(emptyList<Seen>()) }
    var to by remember { mutableStateOf(emptyList<Seen>()) }
    val way = remember { Animatable(1f) }
    fun between(): List<Seen> = to.mapIndexed { i, next -> from.getOrNull(i)?.takeIf { it.box.size == 4 && next.box.size == 4 && it.label == next.label }?.let { old ->
        next.copy(box = next.box.mapIndexed { k, v -> old.box[k] + (v - old.box[k]) * way.value })
    } ?: next }
    LaunchedEffect(Unit) {
        snapshotFlow { now()?.sees ?: emptyList() }.collectLatest { sees ->
            from = between(); to = sees; way.snapTo(0f); way.animateTo(1f, tween(120, easing = LinearEasing))
        }
    }
    Canvas(modifier) {
        for (seen in between()) if (seen.box.size == 4) frame(seen, amber, words)
        val play = now()?.play ?: return@Canvas
        mark(play["ball"], play["ball"]["r"].double ?: 0.03, hex(0xD79BFF))
        mark(play["laser"], 0.015, hex(0xFF5A4E))
    }
}

private fun DrawScope.frame(seen: Seen, amber: Color, words: TextMeasurer) {
    val (left, top, right, bottom) = seen.box.map { it.toFloat() }
    val box = Rect(left * size.width, top * size.height, maxOf(left, right) * size.width, maxOf(top, bottom) * size.height)
    val round = CornerRadius(8.dp.toPx())
    // Dark under it, or the frame is lost on a bright wall.
    drawRoundRect(Color.Black.copy(alpha = 0.35f), box.topLeft, box.size, round, Stroke(4.dp.toPx()))
    drawRoundRect(amber, box.topLeft, box.size, round, Stroke(2.dp.toPx()))
    // Too small a picture for words: the frames alone still help.
    if (size.width < 220.dp.toPx()) return
    val text = words.measure("${seen.label.titled} ${near(seen.score * 100)}%", label, maxLines = 1, softWrap = false)
    val tag = Size(text.size.width + 12.dp.toPx(), text.size.height + 4.dp.toPx())
    // Over a small thing the words stand above it instead of hiding it.
    val inside = box.width >= 130.dp.toPx() && box.height >= 40.dp.toPx()
    val y = if (inside) box.top + 4.dp.toPx() else if (box.top > tag.height + 4.dp.toPx()) box.top - tag.height - 4.dp.toPx() else box.bottom + 4.dp.toPx()
    val x = (box.left + if (inside) 4.dp.toPx() else 0f).coerceIn(0f, maxOf(0f, size.width - tag.width))
    drawRoundRect(amber, Offset(x, y), tag, CornerRadius(6.dp.toPx()))
    drawText(text, topLeft = Offset(x + 6.dp.toPx(), y + 2.dp.toPx()))
}
private val label = TextStyle(Color.Black, 11.sp, FontWeight.SemiBold).monospacedDigit()

private fun DrawScope.mark(thing: JSON, radius: Double, color: Color) {
    val x = thing["at"][0].double ?: return
    val y = thing["at"][1].double ?: return
    drawCircle(color, (radius * size.width).toFloat(), Offset((x * size.width).toFloat(), (y * size.height).toFloat()), style = Stroke(2.5.dp.toPx()))
}
