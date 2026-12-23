package technology.tiny.quack.wear

import androidx.compose.foundation.focusable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalContext
import androidx.wear.compose.foundation.requestFocusOnHierarchyActive
import android.view.ViewConfiguration
import androidx.compose.runtime.remember

/** About how many steps of the system's own counting make one turn of a crown. */
private const val PER_TURN = 12.0

/**
 * The crown or the bezel without a scroll bar. `moved` gets turns, against the clock positive: a duck turns left with it,
 * as the finger does on a bezel.
 */
fun Modifier.crown(moved: (Double) -> Unit): Modifier = composed {
    val now by rememberUpdatedState(moved)
    val context = LocalContext.current
    val step = remember(context) { ViewConfiguration.get(context).getScaledVerticalScrollFactor().toDouble().coerceAtLeast(1.0) }
    onRotaryScrollEvent { now(-it.verticalScrollPixels / step / PER_TURN); true }.requestFocusOnHierarchyActive().focusable()
}
