package technology.tiny.quack.drive

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import technology.tiny.quack.settings.AppPreferences

/** What a stick feels like: a soft start, a firm edge, a light let go. */
class DriveFeel(private val buzz: (Buzz) -> Unit) {
    enum class Buzz { start, edge, end }
    private enum class Zone { off, rest, on, full }
    private var zone = Zone.off

    fun moved(reach: Double?) {
        val next = when {
            reach == null -> Zone.off
            // Once it is at the edge, a trembling thumb does not make it knock again and again.
            reach > (if (zone == Zone.full) 0.9 else 0.98) -> Zone.full
            reach > 0.15 -> Zone.on
            else -> Zone.rest
        }
        if (next == zone) return
        when {
            next == Zone.full -> buzz(Buzz.edge)
            next == Zone.on && zone != Zone.full -> buzz(Buzz.start)
            next == Zone.off && zone != Zone.rest -> buzz(Buzz.end)
        }
        zone = next
    }
}

fun View.buzz(kind: DriveFeel.Buzz) {
    if (!AppPreferences.haptics) return
    val new = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
    performHapticFeedback(
        when (kind) {
            DriveFeel.Buzz.start -> if (new) HapticFeedbackConstants.GESTURE_START else HapticFeedbackConstants.VIRTUAL_KEY
            DriveFeel.Buzz.edge -> if (new) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CONTEXT_CLICK
            DriveFeel.Buzz.end -> if (new) HapticFeedbackConstants.GESTURE_END else HapticFeedbackConstants.CLOCK_TICK
        },
    )
}
