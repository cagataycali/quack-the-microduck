package technology.tiny.quack.map

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Buttons side by side, or below each other when the text is large. The room that is left goes to all of them alike. */
@Composable
internal fun FittingRow(modifier: Modifier = Modifier, spacing: Dp = 10.dp, content: @Composable () -> Unit) = Layout(content, modifier) { views, room ->
    val gap = spacing.roundToPx()
    val wide = views.map { it.maxIntrinsicWidth(Constraints.Infinity) }
    val need = wide.sum() + gap * (views.size - 1)
    if (need <= room.maxWidth) {
        val extra = (room.maxWidth - need) / views.size.coerceAtLeast(1)
        val ready = views.mapIndexed { i, view -> view.measure(Constraints.fixedWidth(wide[i] + extra)) }
        val height = ready.maxOfOrNull { it.height } ?: 0
        layout(room.maxWidth, height) { var x = 0; for (view in ready) { view.placeRelative(x, (height - view.height) / 2); x += view.width + gap } }
    } else {
        val ready = views.map { it.measure(Constraints.fixedWidth(room.maxWidth)) }
        layout(room.maxWidth, ready.sumOf { it.height } + gap * (views.size - 1)) { var y = 0; for (view in ready) { view.placeRelative(0, y); y += view.height + gap } }
    }
}

/** Two texts on one line, the second at its end; below each other when they do not fit. */
@Composable
internal fun FittingPair(modifier: Modifier = Modifier, first: @Composable () -> Unit, second: @Composable () -> Unit) = Layout({ first(); second() }, modifier) { views, room ->
    val width = room.maxWidth
    val gap = 12.dp.roundToPx()
    val fits = views.sumOf { it.maxIntrinsicWidth(Constraints.Infinity) } + gap <= width
    val (a, b) = views.map { it.measure(Constraints(maxWidth = width)) }
    if (fits) {
        val line = { p: androidx.compose.ui.layout.Placeable -> p[FirstBaseline].takeIf { it != AlignmentLine.Unspecified } ?: 0 }
        val low = maxOf(line(a), line(b))
        layout(width, maxOf(a.height + low - line(a), b.height + low - line(b))) { a.placeRelative(0, low - line(a)); b.placeRelative(width - b.width, low - line(b)) }
    } else layout(width, a.height + 2.dp.roundToPx() + b.height) { a.placeRelative(0, 0); b.placeRelative(0, a.height + 2.dp.roundToPx()) }
}
