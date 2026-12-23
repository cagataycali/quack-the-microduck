package technology.tiny.quack

import android.graphics.PointF
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.platform.app.InstrumentationRegistry

/** One finger's way: where it is and when, in seconds from the start of the gesture. */
class Way(val stops: List<Pair<PointF, Double>>) {
    val from get() = stops.first().second
    val until get() = stops.last().second
    fun at(time: Double): PointF {
        val next = stops.indexOfFirst { it.second >= time }
        if (next <= 0) return if (next == 0) stops.first().first else stops.last().first
        val (a, b) = stops[next - 1] to stops[next]
        val part = if (b.second > a.second) ((time - a.second) / (b.second - a.second)).toFloat() else 1f
        return PointF(a.first.x + (b.first.x - a.first.x) * part, a.first.y + (b.first.y - a.first.y) * part)
    }
    fun then(to: PointF, at: Double) = Way(stops + (to to at))

    companion object {
        fun hold(at: PointF, from: Double = 0.0, seconds: Double) = Way(listOf(at to from, at to from + seconds))
        fun tap(at: PointF, time: Double) = hold(at, time, 0.08)
        /** Touches at one place, slides to another in a quarter of a second and stays there. */
        fun push(from: PointF, to: PointF, start: Double = 0.0, seconds: Double) = Way(listOf(from to start, from to start + 0.05, to to start + 0.3, to to start + seconds))
    }
}

/** Real touches of several fingers at once, given to the system as if they came from the glass, so that every window gets what is meant for it. */
object Fingers {
    private val phone get() = InstrumentationRegistry.getInstrumentation().uiAutomation

    /** Plays the ways and returns when the last finger has lifted. */
    fun play(vararg ways: Way) {
        val began = SystemClock.uptimeMillis()
        fun now() = (SystemClock.uptimeMillis() - began) / 1000.0
        val down = sortedMapOf<Int, PointF>()
        var first = 0L
        fun send(action: Int, finger: Int) {
            val time = SystemClock.uptimeMillis()
            if (action == MotionEvent.ACTION_DOWN && down.size == 1) first = time
            val at = down.keys.indexOf(finger)
            val real = when {
                action == MotionEvent.ACTION_DOWN && down.size > 1 -> MotionEvent.ACTION_POINTER_DOWN or (at shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
                action == MotionEvent.ACTION_UP && down.size > 1 -> MotionEvent.ACTION_POINTER_UP or (at shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
                else -> action
            }
            val names = down.keys.map { MotionEvent.PointerProperties().apply { id = it; toolType = MotionEvent.TOOL_TYPE_FINGER } }.toTypedArray()
            val places = down.values.map { MotionEvent.PointerCoords().apply { x = it.x; y = it.y; pressure = 1f; size = 1f } }.toTypedArray()
            val event = MotionEvent.obtain(first, time, real, names.size, names, places, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
            phone.injectInputEvent(event, false)
            event.recycle()
        }
        while (true) {
            val time = now()
            for ((i, way) in ways.withIndex()) {
                if (i !in down && time >= way.from && time < way.until) { down[i] = way.at(time); send(MotionEvent.ACTION_DOWN, i) }
                else if (i in down && time >= way.until) { down[i] = way.at(time); send(MotionEvent.ACTION_UP, i); down.remove(i) }
            }
            if (down.isNotEmpty()) { for (i in down.keys.toList()) down[i] = ways[i].at(time); send(MotionEvent.ACTION_MOVE, down.firstKey()) }
            if (time >= ways.maxOf { it.until } && down.isEmpty()) return
            Thread.sleep(12)
        }
    }
}
