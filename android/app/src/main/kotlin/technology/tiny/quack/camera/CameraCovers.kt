package technology.tiny.quack.camera

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned

/** What lies over the large camera picture, in pixels of the window. The numbers in the picture keep clear of it. */
internal object CameraCovers {
    private val all = mutableStateMapOf<String, Rect>()
    /** Buttons at the tags keep clear of the rest, so they must not hear of each other here. */
    private val atTags = mutableStateMapOf<String, Rect>()
    val controls: List<Rect> get() = all.values.filter { !it.isEmpty }
    val places: List<Rect> get() = controls + atTags.values
    /** How the names of the small pictures begin, which share the upper edge with the buttons. */
    const val SMALL = "small"
    fun set(name: String, place: Rect?, atTag: Boolean) {
        val map = if (atTag) atTags else all
        if (place == null) map -= name else if (map[name] != place) map[name] = place
    }

    /** Where a small picture begins to the right of `x`, between these two heights. */
    fun right(x: Float, top: Float, bottom: Float): Float? = all.filterKeys { it.startsWith(SMALL) }.values.filter { it.left > x && it.top < bottom && it.bottom > top }.minOfOrNull { it.left }
}
/** For everything that lies over the large camera picture. Each has a `name` of its own. */
@Composable
internal fun Modifier.coversCamera(name: String, atTag: Boolean = false): Modifier {
    DisposableEffect(name) { onDispose { CameraCovers.set(name, null, atTag) } }
    return onGloballyPositioned { CameraCovers.set(name, it.boundsInWindow(), atTag) }
}
