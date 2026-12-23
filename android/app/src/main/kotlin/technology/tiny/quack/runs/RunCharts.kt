package technology.tiny.quack.runs

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.Card
import technology.tiny.quack.app.Heading
import technology.tiny.quack.kit.CareWords
import technology.tiny.quack.kit.Replay
import technology.tiny.quack.kit.RunChart
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.hex
import technology.tiny.quack.look.monospacedDigit

/** The run in numbers, one chart per measurement, all with the same playhead. Drag over one to move it. */
@Composable
internal fun RunCharts(player: RunPlayer) {
    if (player.detail.charts.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Heading("Measured", Modifier.padding(horizontal = 4.dp))
        for (chart in player.detail.charts) RunChartCard(chart, player)
    }
}

@Composable
private fun RunChartCard(chart: RunChart, player: RunPlayer) {
    // Two colours that stay apart for colour-blind eyes, on paper and in the dark.
    val colors = if (Theme.isDark) listOf(hex(0x27B871), hex(0xD98A12)) else listOf(hex(0x008249), hex(0xE89306))
    Card(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(chart.title, style = MaterialTheme.typography.titleSmall)
            Values(chart, player, colors)
            Lines(chart, player, colors)
        }
    }
}

/** The names, and what each line is at the playhead. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Values(chart: RunChart, player: RunPlayer, colors: List<Color>) {
    // Rounded first: the words change less often than the playhead moves.
    val now by remember(chart, player) {
        derivedStateOf { chart.lines.map { line -> chart.value(line, player.t)?.let { CareWords.number(Math.round(it * 100) / 100.0) } ?: "—" } }
    }
    FlowRow(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(16.dp)) {
        chart.lines.forEachIndexed { i, line ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (chart.lines.size > 1) Box(Modifier.size(14.dp, 4.dp).background(colors[i % 2], CircleShape))
                Text(line.name, style = MaterialTheme.typography.bodySmall, color = Theme.sub)
                Text("${now[i]}${if (chart.unit.startsWith("°")) "" else " "}${chart.unit}", style = MaterialTheme.typography.bodySmall.monospacedDigit(), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** The lines are made into paths once and only drawn after that. The playhead lies over them on a layer of its own. */
@Composable
private fun Lines(chart: RunChart, player: RunPlayer, colors: List<Color>) {
    val words = rememberTextMeasurer()
    val small = MaterialTheme.typography.labelSmall.monospacedDigit().copy(color = Theme.sub)
    val grid = Theme.line; val ink = Theme.ink; val paper = Theme.paper
    val end = maxOf(player.end, 0.1)
    val scale = remember(chart) { chart.scale }
    val plot = remember { mutableStateOf(Rect.Zero) }
    fun RunChart.Scale.y(value: Double, p: Rect) = p.bottom - part(value).toFloat() * p.height
    fun choose(x: Float) { val p = plot.value; if (p.width > 0) { player.pause(); player.seek(((x - p.left) / p.width).coerceIn(0f, 1f) * end) } }
    Box(
        Modifier.fillMaxWidth().height(140.dp).semantics { contentDescription = chart.title }
            .pointerInput(chart) { detectTapGestures { choose(it.x) } }
            .pointerInput(chart) { detectHorizontalDragGestures(onDragStart = { choose(it.x) }) { change, _ -> change.consume(); choose(change.position.x) } }
            .drawWithCache {
                val left = scale.ticks.map { words.measure(CareWords.number(it), small) }
                val under = RunChart.Scale.ticks(0.0, end, 5).filter { it <= end }.map { it to words.measure(Replay.clock(it), small) }
                val p = Rect(
                    (left.maxOfOrNull { it.size.width } ?: 0) + 8.dp.toPx(), 8.dp.toPx(),
                    size.width - 6.dp.toPx(), size.height - (under.maxOfOrNull { it.second.size.height } ?: 0) - 6.dp.toPx(),
                )
                plot.value = p
                val paths = chart.lines.map { line ->
                    Path().apply {
                        line.points.forEachIndexed { i, one -> val x = p.left + (one.t / end).toFloat() * p.width; val y = scale.y(one.value, p); if (i == 0) moveTo(x, y) else lineTo(x, y) }
                    }
                }
                val stroke = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                onDrawBehind {
                    scale.ticks.forEachIndexed { i, value ->
                        val y = scale.y(value, p)
                        drawLine(grid, Offset(p.left, y), Offset(p.right, y), 1.dp.toPx())
                        drawText(left[i], topLeft = Offset(p.left - 8.dp.toPx() - left[i].size.width, y - left[i].size.height / 2f))
                    }
                    for ((at, text) in under) {
                        val x = p.left + (at / end).toFloat() * p.width - text.size.width / 2f
                        drawText(text, topLeft = Offset(x.coerceIn(0f, maxOf(0f, size.width - text.size.width)), p.bottom + 6.dp.toPx()))
                    }
                    paths.forEachIndexed { i, path -> drawPath(path, colors[i % 2], style = stroke) }
                }
            }
            .drawBehind {
                val p = plot.value
                val x = p.left + (player.t / end).toFloat().coerceIn(0f, 1f) * p.width
                drawRoundRect(ink.copy(alpha = 0.7f), Offset(x - 0.75.dp.toPx(), p.top), Size(1.5.dp.toPx(), p.height))
                chart.lines.forEachIndexed { i, line ->
                    val at = Offset(x, scale.y(chart.value(line, player.t) ?: return@forEachIndexed, p))
                    drawCircle(paper, 6.dp.toPx(), at); drawCircle(colors[i % 2], 4.dp.toPx(), at)
                }
            },
    )
}
