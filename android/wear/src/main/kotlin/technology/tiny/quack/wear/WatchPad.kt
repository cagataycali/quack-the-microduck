package technology.tiny.quack.wear

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt
import technology.tiny.quack.kit.Drive
import technology.tiny.quack.kit.Shell
import technology.tiny.quack.look.PixelDuck
import technology.tiny.quack.look.Theme

/**
 * The round pad, drawn from plain values. `finger` is its place from the middle, in pixels. Both are read while drawing
 * and placing only, because they change with every move of the finger.
 */
@Composable
fun WatchPad(input: () -> Drive.Input, finger: () -> Offset?, shell: Shell?, modifier: Modifier = Modifier) {
    val mint = Theme.mint; val paper = Theme.paper; val line = Theme.line; val green = Theme.green; val sub = Theme.sub; val amber = Theme.amber; val base = Theme.base
    BoxWithConstraints(
        modifier.drawBehind {
            val now = input()
            val half = size.minDimension / 2
            drawCircle(Brush.radialGradient(listOf(mint, paper), center, half))
            drawCircle(line, half - 0.75.dp.toPx(), style = Stroke(1.5.dp.toPx()))
            drawCircle(green.copy(alpha = 0.18f), half * 0.56f, style = Stroke(1.dp.toPx()))
            val lit = listOf(now.x > 0.1, now.y < -0.1, now.x < -0.1, now.y > 0.1)
            for (side in 0..3) rotate(side * 90f) { chevron(if (lit[side]) green else sub.copy(alpha = 0.7f)) }
            // Which way it turns, along the edge. Left is positive.
            if (now.turn != 0.0) {
                val inset = 5.dp.toPx()
                val sweep = (360 * (0.05 + 0.13 * abs(now.turn))).toFloat() * if (now.turn > 0) -1 else 1
                drawArc(amber, -90f, sweep, false, Offset(inset, inset), Size(size.width - 2 * inset, size.height - 2 * inset), style = Stroke(5.dp.toPx(), cap = StrokeCap.Round))
            }
        },
        Alignment.Center,
    ) {
        val knob = maxWidth * 0.36f
        val room = with(LocalDensity.current) { ((maxWidth - knob) / 2 - 5.dp).toPx() }
        val place = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
        val at by rememberUpdatedState(finger)
        LaunchedEffect(room) {
            snapshotFlow { at() }.collect { finger ->
                if (finger == null) place.animateTo(Offset.Zero, spring(dampingRatio = 0.7f, stiffness = 900f))
                else place.snapTo(finger.getDistance().let { if (it > room) finger / it * room else finger })
            }
        }
        Box(
            Modifier.offset { IntOffset(place.value.x.roundToInt(), place.value.y.roundToInt()) }.shadow(5.dp, CircleShape).size(knob)
                .drawBehind { drawCircle(if (at() == null) base else green) }.border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape),
            Alignment.Center,
        ) { PixelDuck(Modifier.width(knob * 0.66f), shell = shell ?: Shell.cream) }
    }
}
private fun DrawScope.chevron(color: Color) {
    val wide = size.minDimension * 0.07f
    val top = size.minDimension * 0.085f
    val path = Path().apply { moveTo(center.x - wide, top + wide * 0.55f); lineTo(center.x, top); lineTo(center.x + wide, top + wide * 0.55f) }
    drawPath(path, color, style = Stroke(size.minDimension * 0.025f, cap = StrokeCap.Round, join = StrokeJoin.Round))
}
