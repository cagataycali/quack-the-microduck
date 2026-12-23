package technology.tiny.quack.drive

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlinx.coroutines.flow.collectLatest
import technology.tiny.quack.kit.DriveCombo
import technology.tiny.quack.kit.titled
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.reduceMotion
import technology.tiny.quack.look.symbol

enum class DriveStickKind(val title: String, val symbol: String) {
    walk("Walk", "arrow.up.and.down.and.arrow.left.and.right"), turn("Turn", "arrow.left.and.right"), look("Look", "eye.fill");

    /** Up, right, down, left. */
    val marks: List<String?> get() = if (this == turn) listOf(null, "arrow.turn.up.right", null, "arrow.turn.up.left") else listOf("chevron.up", "chevron.right", "chevron.down", "chevron.left")
    /** Steps for people who cannot hold and drag, in the dashboard's words. They end by themselves. */
    val steps: List<String> get() = when (this) {
        walk -> DriveCombo.basics[0].steps.take(4)
        turn -> DriveCombo.basics[0].steps.takeLast(2)
        look -> DriveCombo.basics[1].steps
    }
}
private val ways = listOf(DrivePoint(0.0, 1.0), DrivePoint(1.0, 0.0), DrivePoint(0.0, -1.0), DrivePoint(-1.0, 0.0))

/**
 * A thumb stick. The small dot shows what the duck really does: `real` is that, −1…1 to the right and up, or null.
 * It is read while drawing, so the 15 readings a second build nothing again.
 */
@Composable
fun DriveStickView(kind: DriveStickKind, size: Dp, enabled: Boolean, real: () -> DrivePoint?, moved: (DrivePoint?) -> Unit, step: (String) -> Unit, modifier: Modifier = Modifier) {
    val knob = size * 0.42f
    val reach = (size - knob) / 2 - 3.dp
    val view = LocalView.current
    val still = reduceMotion()
    val feel = remember(view) { DriveFeel(view::buzz) }
    var thumb by remember { mutableStateOf<DrivePoint?>(null) }
    val held by remember { derivedStateOf { thumb != null } }
    /** Where the knob is while nobody holds it: on its way back to the middle. */
    val home = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    // The knob stays on the pad, and a turning stick on its line.
    fun place(): Offset = thumb?.let { (if (kind == DriveStickKind.turn) it.copy(y = 0.0) else it).within.let { at -> Offset(at.x.toFloat(), at.y.toFloat()) } } ?: home.value
    val told by rememberUpdatedState(moved)
    var last by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(held) { if (held) home.snapTo(Offset.Zero) else { home.snapTo(if (still) Offset.Zero else last); home.animateTo(Offset.Zero, spring(0.6f, 600f)) } }

    Box(
        modifier.size(size).graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .background(Theme.pane, CircleShape).border(1.dp, Theme.ink.copy(alpha = 0.12f), CircleShape)
            // Near the edge of the screen a thumb that pushes sideways must not go back to the screen before.
            .systemGestureExclusion()
            .drivePad(enabled) { point ->
                if (point == null) last = place()
                thumb = point
                feel.moved(point?.let { if (kind == DriveStickKind.turn) abs(it.x) else it.length })
                told(point)
            }
            .clearAndSetSemantics {
                testTag = kind.title
                contentDescription = kind.title
                stateDescription = "Hold and drag, or choose a short step from the actions."
                if (enabled) customActions = kind.steps.map { CustomAccessibilityAction(it.titled) { step(it); true } } else disabled()
            },
        Alignment.Center,
    ) {
        kind.marks.forEachIndexed { i, mark -> if (mark != null) DriveMark(mark, ways[i], size, ::place) }
        Box(
            Modifier.graphicsLayer { val at = place(); translationX = at.x * reach.toPx(); translationY = -at.y * reach.toPx() }
                .size(knob).shadow(5.dp, CircleShape).background(if (held) Theme.green else Theme.paper, CircleShape),
            Alignment.Center,
        ) { Icon(symbol(kind.symbol), null, Modifier.size(knob * 0.42f), if (held) Theme.onGreen else Theme.ink) }
        DriveDot(real, reach)
    }
}

/** One of the four signs at the rim. It lights up when the thumb goes there and makes room when it arrives. */
@Composable
private fun DriveMark(name: String, way: DrivePoint, size: Dp, place: () -> Offset) {
    val toward by remember(way) { derivedStateOf { place().let { at -> (at.x * way.x + at.y * way.y).let { if (it > 0.85) 2 else if (it > 0.3) 1 else 0 } } } }
    if (toward == 2) return
    Icon(symbol(name), null, Modifier.offset(size * 0.4f * way.x.toFloat(), size * -0.4f * way.y.toFloat()).size(size * 0.13f), if (toward == 1) Theme.green else Theme.faint)
}

@Composable
private fun DriveDot(real: () -> DrivePoint?, reach: Dp) {
    val now by rememberUpdatedState(real)
    val spot = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    val seen by remember { derivedStateOf { (now()?.length ?: 0.0) > 0.04 } }
    LaunchedEffect(Unit) {
        snapshotFlow { now() }.collectLatest { spot.animateTo(Offset(it?.x?.toFloat() ?: 0f, it?.y?.toFloat() ?: 0f), tween(100, easing = LinearEasing)) }
    }
    if (seen) Box(
        Modifier.graphicsLayer { translationX = spot.value.x * reach.toPx(); translationY = -spot.value.y * reach.toPx() }
            .size(16.dp).background(Color.White, CircleShape).border(2.dp, Color.White, CircleShape),
        Alignment.Center,
    ) { Box(Modifier.size(12.dp).background(Theme.amber, CircleShape)) }
}
