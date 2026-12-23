package technology.tiny.quack.map

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import technology.tiny.quack.kit.MapArea
import technology.tiny.quack.kit.MapPoint

/**
 * One finger drags and throws, two pinch, a double tap comes closer, and a double tap that is held and pulled zooms with
 * one finger, as in other maps on Android. A mouse zooms with its wheel. A plain tap goes to `tap`.
 */
internal fun Modifier.mapFingers(state: MapState, reach: () -> MapArea, tap: (MapPoint) -> Unit): Modifier = this
    .pointerInput(state) {
        fun Offset.point() = MapPoint((x / density).toDouble(), (y / density).toDouble())
        awaitEachGesture {
            val down = awaitFirstDown()
            state.hold()
            val speed = VelocityTracker()
            when (drag(speed) { pan, zoom, around, fingers -> state.pull(pan / density, zoom.toDouble(), around.point(), fingers) }) {
                Finger.moved -> { val v = speed.calculateVelocity(); state.throwOn(v.x / density.toDouble(), v.y / density.toDouble(), reach()) }
                Finger.lifted -> {
                    val second = withTimeoutOrNull(viewConfiguration.doubleTapTimeoutMillis) { awaitFirstDown() }
                    if (second == null) tap(down.position.point())
                    else if (!pull { state.pull(Offset.Zero, exp(it / density * 0.009), second.position.point(), 1) }) state.zoom(2.0, second.position.point())
                }
                Finger.taken -> {}
            }
        }
    }
    .pointerInput(state) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent()
                if (event.type != PointerEventType.Scroll) continue
                val change = event.changes.first()
                state.hold()
                state.pull(Offset.Zero, 1.15.pow(-change.scrollDelta.y.toDouble()), MapPoint(change.position.x / density.toDouble(), change.position.y / density.toDouble()), 1)
                change.consume()
            }
        }
    }

private enum class Finger { moved, lifted, taken }

/** Follows one or more fingers until all are up. */
private suspend fun AwaitPointerEventScope.drag(speed: VelocityTracker, move: (Offset, Float, Offset, Int) -> Unit): Finger {
    var moved = false
    var way = Offset.Zero; var stretch = 1f; var fingers = 1
    while (true) {
        val event = awaitPointerEvent()
        if (!moved && event.changes.any { it.isConsumed }) return Finger.taken
        val now = event.changes.count { it.pressed }
        if (now == 0) return if (moved) Finger.moved else Finger.lifted
        // A finger that comes or goes is no movement, and what the others did before does not count for a throw.
        if (now != fingers) { fingers = now; speed.resetTracking() }
        event.changes.firstOrNull { it.pressed }?.let(speed::addPointerInputChange)
        val pan = event.calculatePan(); val zoom = event.calculateZoom()
        if (!moved) {
            way += pan; stretch *= zoom
            moved = way.getDistance() > viewConfiguration.touchSlop || abs(1 - stretch) * event.calculateCentroidSize(useCurrent = false) > viewConfiguration.touchSlop
            if (!moved) continue
        }
        move(pan, zoom, event.calculateCentroid(useCurrent = false).takeIf { it != Offset.Unspecified } ?: continue, fingers)
        event.changes.forEach { if (it.positionChanged()) it.consume() }
    }
}
/** The second tap of two, held and pulled up or down. False when it only tapped. */
private suspend fun AwaitPointerEventScope.pull(move: (Float) -> Unit): Boolean {
    var way = 0f; var moved = false
    while (true) {
        val event = awaitPointerEvent()
        val change = event.changes.firstOrNull { it.pressed } ?: return moved
        val step = change.position.y - change.previousPosition.y
        way += step
        if (!moved && abs(way) <= viewConfiguration.touchSlop) continue
        moved = true
        move(step)
        change.consume()
    }
}

private fun MapState.pull(pan: Offset, zoom: Double, around: MapPoint, fingers: Int) {
    // Two fingers change how close the followed duck is, and one finger leaves it.
    val following = framing == MapState.Framing.follow && (fingers > 1 || pan == Offset.Zero)
    if (!following) framing = MapState.Framing.free
    val next = if (zoom == 1.0) camera else camera.zoomed(zoom, if (following) view.centre else around, view)
    camera = if (following) next else next.moved(pan.x.toDouble(), pan.y.toDouble())
}
/** Goes on as fast as the finger was, slows down, and comes back when nothing of the map is left in the middle. */
private fun MapState.throwOn(vx: Double, vy: Double, reach: MapArea) {
    if (framing == MapState.Framing.follow) return
    val ms = 600
    val goal = camera.moved(vx * ms / 3000, vy * ms / 3000).kept(reach)
    if (goal != camera) fly(ms, MapState.thrown, to = { goal })
}
internal fun MapState.zoom(by: Double, around: MapPoint) {
    if (framing == MapState.Framing.whole) framing = MapState.Framing.free
    val from = camera
    // Around the followed duck, which goes on walking meanwhile.
    if (framing == MapState.Framing.follow) fly(350, path = { k -> camera.zoomed(from.scale * by.pow(k) / camera.scale, view.centre, view) })
    else fly(350, path = { k -> from.zoomed(by.pow(k), around, view) })
}
