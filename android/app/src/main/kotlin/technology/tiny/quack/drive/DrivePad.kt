package technology.tiny.quack.drive

import android.view.View
import android.view.ViewTreeObserver
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.hypot
import kotlin.math.min
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A place on a stick or a push in some direction, in shares of the radius from the middle: right and up are positive. */
data class DrivePoint(val x: Double, val y: Double) {
    val length: Double get() = hypot(x, y)
    /** The nearest place that is still on the stick. */
    val within: DrivePoint get() = maxOf(1.0, length).let { DrivePoint(x / it, y / it) }
    companion object { val zero = DrivePoint(0.0, 0.0) }
}

/**
 * Follows one finger on a round pad and tells where it is. Says null the moment the finger is gone for any reason: lifted,
 * taken by the system, the pad switched off or removed, a window over this one, the app no longer in front.
 *
 * Compose's own gestures do not promise that, because they run in a coroutine that may be over by then, and a duck must
 * never walk on without a finger. Two pads follow two fingers at the same time.
 */
fun Modifier.drivePad(enabled: Boolean, moved: (DrivePoint?) -> Unit): Modifier = this then PadElement(enabled, moved)

private data class PadElement(val enabled: Boolean, val moved: (DrivePoint?) -> Unit) : ModifierNodeElement<PadNode>() {
    override fun create() = PadNode(enabled, moved)
    override fun update(node: PadNode) = node.update(enabled, moved)
    override fun InspectorInfo.inspectableProperties() { name = "drivePad"; properties["enabled"] = enabled }
}

private class PadNode(private var enabled: Boolean, private var moved: (DrivePoint?) -> Unit) :
    Modifier.Node(), PointerInputModifierNode, CompositionLocalConsumerModifierNode {
    private var finger: PointerId? = null
    private var watch: Watch? = null

    fun update(enabled: Boolean, moved: (DrivePoint?) -> Unit) {
        this.enabled = enabled; this.moved = moved
        if (!enabled) lose()
    }
    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
        // First in line, so that nothing around the pad takes the finger for a scroll or a swipe.
        if (pass != PointerEventPass.Initial) return
        for (touch in pointerEvent.changes) {
            if (finger == null && enabled && touch.changedToDownIgnoreConsumed()) take(touch.id)
            if (touch.id != finger) continue
            touch.consume()
            if (touch.pressed) tell(touch.position, bounds) else lose()
        }
        if (finger != null && pointerEvent.changes.none { it.id == finger }) lose()
    }
    override fun onCancelPointerInput() = lose()
    override fun onDetach() = lose()
    override fun onReset() = lose()

    private fun take(id: PointerId) {
        finger = id
        val new = Watch(currentValueOf(LocalView), currentValueOf(LocalLifecycleOwner).lifecycle)
        // It may have seen at once that this window is not in front.
        if (finger == id) watch = new else new.end()
    }
    private fun tell(at: Offset, size: IntSize) {
        val radius = maxOf(1f, min(size.width, size.height) / 2f)
        moved(DrivePoint(((at.x - size.width / 2f) / radius).toDouble(), ((size.height / 2f - at.y) / radius).toDouble()))
    }
    private fun lose() {
        if (finger == null) return
        finger = null
        watch?.end(); watch = null
        moved(null)
    }

    /** Looks at what is around the pad while a finger is on it. */
    private inner class Watch(private val view: View, private val lifecycle: Lifecycle) {
        // Beside another app this window can be touched before it has the focus. Only losing it counts.
        private var focused = view.hasWindowFocus()
        private val focus = ViewTreeObserver.OnWindowFocusChangeListener { now -> if (now) focused = true else lose() }
        private val phase = LifecycleEventObserver { _, _ -> if (!isFront) lose() }
        // The last line of defence: a finger the system forgot to report is not a finger.
        private val beat: Job = coroutineScope.launch { while (true) { delay(50); if (!isHere) lose() } }
        private val isFront get() = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        private val isHere: Boolean get() {
            val now = view.hasWindowFocus()
            if (focused && !now) return false
            focused = now
            return isFront && view.isAttachedToWindow && view.windowVisibility == View.VISIBLE
        }
        init { view.viewTreeObserver.addOnWindowFocusChangeListener(focus); lifecycle.addObserver(phase) }
        fun end() {
            beat.cancel()
            if (view.viewTreeObserver.isAlive) view.viewTreeObserver.removeOnWindowFocusChangeListener(focus)
            lifecycle.removeObserver(phase)
        }
    }
}
