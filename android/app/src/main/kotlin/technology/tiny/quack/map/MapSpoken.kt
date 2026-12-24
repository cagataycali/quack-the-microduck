package technology.tiny.quack.map

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import technology.tiny.quack.kit.MapLength
import technology.tiny.quack.kit.MapSpot
import technology.tiny.quack.kit.spot

/**
 * The marks of the map for TalkBack and other helpers: buttons nobody sees, each where its mark is, and at the edge when
 * the mark is outside. So a finger that explores finds them in place, and a swipe reads them as a list.
 */
@Composable
internal fun MapSpoken(name: String, scene: MapScene, state: MapState, walker: MapWalker) {
    if (!hasHelper()) return
    val here by remember(walker) { derivedStateOf { walker.stand?.pose?.spot?.let { MapSpot(it.x.shortened, it.y.shortened) } } }
    fun away(spot: MapSpot) = here?.let { ", ${MapLength.words(it.distance(spot))} away" } ?: ""
    val duck = here.takeIf { scene.ghost == null }
    val spots = listOfNotNull(duck) + scene.places.map { it.spot } + scene.groups.map { it.newest.spot }
    Layout({
        if (duck != null) Mark("$name at ${MapLength.coordinates(duck)} metres") { state.picked = Picked.Duck }
        for (place in scene.places) Mark("Place: ${place.name}${away(place.spot)}") { state.picked = Picked.Place(place) }
        for (group in scene.groups) Mark("Seen: ${group.title}${away(group.newest.spot)}") { state.picked = Picked.Sighting(group) }
    }) { marks, room ->
        val ready = marks.map { it.measure(room.copy(minWidth = 0, minHeight = 0)) }
        layout(room.maxWidth, room.maxHeight) {
            val view = state.view
            ready.forEachIndexed { i, mark ->
                val at = state.camera.point(spots[i], view)
                val x = at.x.coerceIn(view.leading, maxOf(view.leading, view.size.width - view.trailing))
                val y = at.y.coerceIn(view.top, maxOf(view.top, view.size.height - view.bottom))
                mark.place((x * density).roundToInt() - mark.width / 2, (y * density).roundToInt() - mark.height / 2)
            }
        }
    }
}
@Composable
private fun Mark(text: String, choose: () -> Unit) = Box(Modifier.size(48.dp).semantics { contentDescription = text; role = Role.Button; onClick { choose(); true } })
private val Double.shortened: Double get() = (this * 100).roundToInt() / 100.0

/** Somebody listens or switches instead of looking and touching. */
@Composable
internal fun hasHelper(): Boolean {
    val context = LocalContext.current
    val manager = remember(context) { context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager }
    return produceState(manager.isEnabled, manager) {
        val follow = AccessibilityManager.AccessibilityStateChangeListener { value = it }
        manager.addAccessibilityStateChangeListener(follow)
        value = manager.isEnabled
        awaitDispose { manager.removeAccessibilityStateChangeListener(follow) }
    }.value
}
