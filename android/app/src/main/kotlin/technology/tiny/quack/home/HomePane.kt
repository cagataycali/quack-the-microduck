package technology.tiny.quack.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.zIndex
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import technology.tiny.quack.camera.CameraCovers
import technology.tiny.quack.camera.coversCamera
import technology.tiny.quack.look.reduceMotion

/**
 * One of the two pictures of the hero. It keeps living while it grows or shrinks, so nothing reconnects or loads again.
 * Small, a tap swaps the two, and a finger carries it to another corner.
 *
 * @param grown 1 fills the room, 0 is small. Only layout and drawing read it, so a swap composes nothing again.
 */
@Composable
internal fun HomePane(big: Boolean, grown: () -> Float, small: DpSize, room: DpSize, top: Dp, label: String, tap: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val still = reduceMotion()
    val goal = HomePlace.corner.middle(small, room, top.value)
    /** Where the middle of the small picture is, in dp. A turned phone starts anew. */
    val at = remember(room, small, top) { Animatable(goal, Offset.VectorConverter) }
    var held by remember { mutableStateOf(false) }
    // After a finger it is on its way already.
    LaunchedEffect(at, goal) { if (!held && at.targetValue != goal) { if (still) at.snapTo(goal) else at.animateTo(goal) } }
    val lift = animateFloatAsState(if (held) 1f else 0f, label = "lift")
    Box(
        Modifier.zIndex(if (big) 0f else 2f).layout { measurable, _ ->
            val g = grown().coerceAtLeast(0f)
            val wide = lerp(small.width.value, room.width.value, g) * this.density
            val high = lerp(small.height.value, room.height.value, g) * this.density
            val one = measurable.measure(Constraints.fixed(wide.roundToInt().coerceAtLeast(1), high.roundToInt().coerceAtLeast(1)))
            layout(room.width.roundToPx(), room.height.roundToPx()) {
                val middle = at.value
                one.place((lerp(middle.x, room.width.value / 2, g) * density.density - wide / 2).roundToInt(), (lerp(middle.y, room.height.value / 2, g) * density.density - high / 2).roundToInt())
            }
        }.graphicsLayer {
            val less = (1 - grown()).coerceIn(0f, 1f)
            shape = RoundedCornerShape((20 * less).dp)
            clip = true
            shadowElevation = (8 + 10 * lift.value) * less * this.density
            if (!still) { scaleX = 1 + 0.05f * lift.value; scaleY = scaleX }
        }.then(if (big) Modifier else Modifier.coversCamera(CameraCovers.SMALL + " home")),
    ) {
        // The small picture cannot grow with the letters; TalkBack has its own words for it.
        CompositionLocalProvider(LocalDensity provides Density(density.density, if (big) density.fontScale else min(1f, density.fontScale))) { content() }
        if (!big) Spacer(
            // Lies over the picture, so that a finger moves the small picture and not what is in it.
            Modifier.fillMaxSize().border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(20.dp))
                .semantics { contentDescription = label; customActions = listOf(CustomAccessibilityAction("Move to the next corner") { HomePlace.corner = HomePlace.corner.next; true }) }
                .clickable(role = Role.Button, onClick = tap)
                .pointerInput(at) {
                    val speed = VelocityTracker()
                    fun land(thrown: Offset) {
                        held = false
                        val to = HomeCorner.nearest(at.value + thrown * 0.18f, small, room, top.value)
                        // It goes on as fast as the finger was.
                        scope.launch { to.middle(small, room, top.value).let { if (still) at.snapTo(it) else at.animateTo(it, spring(0.78f, 320f), thrown) } }
                        HomePlace.corner = to
                    }
                    detectDragGestures(
                        onDragStart = { held = true; speed.resetTracking() }, onDragCancel = { land(Offset.Zero) },
                        onDragEnd = { speed.calculateVelocity().let { land(Offset(it.x, it.y) / this.density) } },
                    ) { change, step ->
                        change.consume(); speed.addPointerInputChange(change)
                        scope.launch { at.snapTo(at.value + step / density.density) }
                    }
                },
        )
    }
}
