package technology.tiny.quack.twin

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import kotlin.math.abs

/**
 * One finger turns it, two bring it closer. Inside a page that scrolls, a finger that goes up or down scrolls the page:
 * nobody has to say whether there is one, because the page takes such a finger itself, and then this lets go of it.
 */
internal fun Modifier.turning(surface: () -> StageSurface?): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val first = awaitFirstDown(requireUnconsumed = false)
        val stage = surface() ?: return@awaitEachGesture
        val speed = VelocityTracker().apply { addPointerInputChange(first) }
        var way = Offset.Zero
        var mine = false
        var finger = first.id
        try {
            while (true) {
                val event = awaitPointerEvent()
                val down = event.changes.filter { it.pressed }
                if (down.isEmpty()) break
                if (down.size > 1) {
                    if (!mine) { mine = true; stage.grab() }
                    stage.pinch(event.calculateZoom())
                    event.changes.forEach { it.consume() }
                    speed.resetTracking()
                    continue
                }
                val change = down[0]
                // After a pinch the other finger may stay: it goes on from where it is.
                if (change.id != finger) { finger = change.id; speed.resetTracking() }
                speed.addPointerInputChange(change)
                val step = change.positionChange()
                if (!mine) {
                    if (change.isConsumed) return@awaitEachGesture
                    way += step
                    if (abs(way.x) > viewConfiguration.touchSlop && abs(way.x) > abs(way.y)) mine = true
                    else if (abs(way.y) > viewConfiguration.touchSlop * 1.2f) {
                        // The page has its turn after this. Whether it took the finger shows only then.
                        if (awaitPointerEvent(PointerEventPass.Final).changes.any { it.isConsumed }) return@awaitEachGesture
                        mine = true
                    }
                    if (mine) stage.grab()
                }
                if (mine) { stage.turn(step.x / density, step.y / density); change.consume() }
            }
        } finally {
            if (mine) stage.release(speed.calculateVelocity().x / density)
        }
    }
}
