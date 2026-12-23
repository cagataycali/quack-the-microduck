package technology.tiny.quack.map

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import technology.tiny.quack.app.Card
import technology.tiny.quack.app.LimitedText
import technology.tiny.quack.kit.Readings
import technology.tiny.quack.kit.near
import technology.tiny.quack.look.QuackColors
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.monospacedDigit

/** The last minute of one value, with a scale. A finger on it reads one moment. */
@Composable
fun MinuteChart(which: Readings.Value, readings: Readings, modifier: Modifier = Modifier) {
    /** Where the finger is, from the left edge 0 to the right edge 1. */
    var touched by remember(which) { mutableStateOf<Float?>(null) }
    val samples = readings[which]
    val now = samples.lastOrNull()?.time ?: 0.0
    val shown = touched?.let { at -> val time = now - Readings.SPAN * (1 - at); samples.minByOrNull { abs(it.time - time) } }
    Card(modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            FittingPair(
                first = { Text(which.title, style = MaterialTheme.typography.titleMedium) },
                second = { Text(shown?.let { "${which.words(it.value)}, ${near(now - it.time)} s ago" } ?: range(which, samples), style = MaterialTheme.typography.bodyMedium.monospacedDigit(), color = Theme.sub) },
            )
            LimitedText { Chart(which, samples, readings.scale(which), now, shown) { touched = it } }
            Text(which.about, style = MaterialTheme.typography.bodySmall, color = Theme.sub)
        }
    }
}
@Composable
private fun Chart(which: Readings.Value, samples: List<Readings.Sample>, scale: ClosedFloatingPointRange<Double>, now: Double, shown: Readings.Sample?, touch: (Float?) -> Unit) {
    val colors = Theme.colors
    val letters = rememberTextMeasurer(24)
    val small = MaterialTheme.typography.labelSmall.monospacedDigit().copy(color = colors.sub)
    val marks = remember(scale) { ticks(scale) }
    val names = remember(marks, letters, small) { marks.map { letters.measure(if (which == Readings.Value.speed) String.format(Locale.ROOT, "%.1f", it) else near(it).toString(), small) } }
    val times = remember(letters, small) { listOf("60 s ago", "40 s ago", "20 s ago", "now").map { letters.measure(it, small) } }
    val right = names.maxOfOrNull { it.size.width } ?: 0
    Canvas(
        Modifier.fillMaxWidth().height(184.dp).clearAndSetSemantics {}.pointerInput(right) {
            fun at(x: Float) = (x / (size.width - right - 8.dp.toPx())).coerceIn(0f, 1f)
            // Up and down still scrolls the page.
            awaitEachGesture {
                val down = awaitFirstDown()
                touch(at(down.position.x))
                val pull = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume(); touch(at(change.position.x)) }
                if (pull != null) horizontalDrag(pull.id) { it.consume(); touch(at(it.position.x)) }
                touch(null)
            }
        },
    ) {
        val above = names.firstOrNull()?.let { it.size.height / 2f } ?: 0f
        val plot = Size(size.width - right - 8.dp.toPx(), size.height - times[0].size.height - 6.dp.toPx() - above)
        fun y(v: Double) = above + plot.height * (1 - ((v - scale.start) / (scale.endInclusive - scale.start)).toFloat())
        marks.forEachIndexed { i, mark ->
            drawLine(colors.line, Offset(0f, y(mark)), Offset(plot.width, y(mark)), 1.dp.toPx())
            drawText(names[i], topLeft = Offset(size.width - names[i].size.width, y(mark) - names[i].size.height / 2f))
        }
        times.forEachIndexed { i, time ->
            val x = plot.width * i / 3
            drawText(time, topLeft = Offset(if (i == 0) 0f else if (i == 3) x - time.size.width else x - time.size.width / 2f, size.height - time.size.height))
        }
        drawContext.transform.translate(0f, above)
        line(samples, scale, plot, colors)
        drawContext.transform.translate(0f, -above)
        if (shown != null) {
            val p = Offset(plot.width * (1 - ((now - shown.time) / Readings.SPAN).toFloat()).coerceIn(0f, 1f), y(shown.value))
            drawLine(colors.sub.copy(alpha = 0.5f), Offset(p.x, above), Offset(p.x, above + plot.height), 1.dp.toPx())
            drawCircle(colors.paper, 6.5.dp.toPx(), p); drawCircle(colors.green, 4.5.dp.toPx(), p)
        }
    }
}
private fun range(which: Readings.Value, samples: List<Readings.Sample>): String {
    val low = samples.minOfOrNull { it.value } ?: return "No readings"
    val high = samples.maxOf { it.value }
    return if (which.words(low) == which.words(high)) "Steady at ${which.words(high)}" else "${which.words(low)} to ${which.words(high)}"
}
/** Three to five round numbers inside the scale. */
internal fun ticks(scale: ClosedFloatingPointRange<Double>): List<Double> {
    val rough = (scale.endInclusive - scale.start) / 4
    val power = 10.0.pow(floor(log10(rough)))
    val step = power * (listOf(1.0, 2.0, 5.0, 10.0).firstOrNull { it * power >= rough * 0.999 } ?: 10.0)
    val first = ceil(scale.start / step - 1e-9).toInt()
    return generateSequence(first) { it + 1 }.map { it * step }.takeWhile { it <= scale.endInclusive + step * 1e-6 }.toList()
}

/** The line of the last minute with a soft area under it. Newest at the right edge; a gap in the readings stays one. */
internal fun DrawScope.line(samples: List<Readings.Sample>, scale: ClosedFloatingPointRange<Double>, box: Size, colors: QuackColors) {
    val now = samples.lastOrNull()?.time ?: return
    val high = scale.endInclusive - scale.start
    fun at(s: Readings.Sample) = Offset(box.width * (1 - ((now - s.time) / Readings.SPAN).toFloat()), box.height * (1 - ((s.value - scale.start) / high).toFloat()))
    val brush = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    // As wide as half the line more, or it would look thinner at the top and the bottom.
    val edge = 1.dp.toPx()
    clipRect(0f, -edge, box.width, box.height + edge) {
        for (run in samples.groupBy { it.run }.values) {
            val line = Path(); val points = run.map(::at)
            points.forEachIndexed { i, p -> if (i == 0) line.moveTo(p.x, p.y) else line.lineTo(p.x, p.y) }
            if (points.size == 1) { drawCircle(colors.green, edge, points[0]); continue }
            val area = Path().apply { addPath(line); lineTo(points.last().x, box.height); lineTo(points.first().x, box.height); close() }
            drawPath(area, colors.green.copy(alpha = 0.1f))
            drawPath(line, colors.green, style = brush)
        }
    }
}
