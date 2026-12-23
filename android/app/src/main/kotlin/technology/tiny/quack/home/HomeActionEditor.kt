package technology.tiny.quack.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Sheet
import technology.tiny.quack.kit.About
import technology.tiny.quack.kit.DrivePin
import technology.tiny.quack.kit.DrivePin.Kind
import technology.tiny.quack.kit.label
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol
import technology.tiny.quack.settings.Haptic

/** The favourites in their order, and below them everything the duck can do, to choose from. */
@Composable
internal fun HomeActionEditor(duck: About, shown: List<DrivePin>, onDismiss: () -> Unit) {
    val model = AppModel.shared
    val shelf = model.shelf
    val groups = listOf(
        "Expressions" to duck.expressions.map { DrivePin(Kind.face, it) }, "Sounds" to model.settings?.sounds.orEmpty().map { DrivePin(Kind.sound, it) },
        "Moves" to duck.moves.map { DrivePin(Kind.move, it.name) }, "Your combinations" to shelf.combos.map { DrivePin(Kind.combo, it.name, it.all) },
    )
    Sheet(onDismiss, "Favourites") { close ->
        LazyColumn(Modifier.weight(1f, fill = false)) {
            if (shown.isNotEmpty()) item("order") { Order(shown, { it.label(duck) }, { shelf.toggle(it, shown) }) { shelf.arrange(it) } }
            for ((title, pins) in groups) if (pins.isNotEmpty()) {
                item(title) { Text(title, Modifier.padding(start = 24.dp, top = 20.dp, bottom = 6.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall, color = Theme.green) }
                items(pins, { it.id }) { pin ->
                    val on = shelf.isPinned(pin, shown)
                    Row(
                        Modifier.fillMaxWidth().clickable(role = Role.Checkbox) { shelf.toggle(pin, shown) }.semantics { selected = on }.heightIn(min = 52.dp).padding(horizontal = 24.dp, vertical = 8.dp),
                        Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
                    ) {
                        Icon(symbol(pin.sign), null, tint = pin.tint)
                        Text(pin.label(duck), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        Icon(symbol(if (on) "checkmark.circle.fill" else "circle"), null, tint = if (on) Theme.green else Theme.sub.copy(alpha = 0.5f))
                    }
                }
            }
        }
        Button({ close(onDismiss) }, Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp).heightIn(min = 52.dp)) { Text("Done", style = MaterialTheme.typography.titleSmall) }
    }
}

/** Rows that a finger on the handle carries to another place. The others make room while it moves. */
@Composable
private fun Order(pins: List<DrivePin>, name: (DrivePin) -> String, remove: (DrivePin) -> Unit, arrange: (List<DrivePin>) -> Unit) {
    var tall by remember { mutableIntStateOf(1) }
    var carried by remember { mutableStateOf<String?>(null) }
    var way by remember { mutableFloatStateOf(0f) }
    val from = pins.indexOfFirst { it.id == carried }
    val to = if (from < 0) -1 else (from + (way / tall).roundToInt()).coerceIn(pins.indices)
    fun moved(a: Int, b: Int) = pins.toMutableList().apply { add(b, removeAt(a)) }
    val now by rememberUpdatedState { if (from >= 0 && to != from) arrange(moved(from, to)); carried = null; way = 0f }

    Column(Modifier.padding(horizontal = 16.dp).background(Theme.base, RoundedCornerShape(Theme.radius)).padding(vertical = 4.dp)) {
        pins.forEachIndexed { i, pin ->
            key(pin.id) {
                val mine = i == from
                val shift = if (from < 0 || mine) 0 else if (i in (from + 1)..to) -1 else if (i in to..<from) 1 else 0
                // Once it lies in its new place there is nothing left to move back from.
                val room by animateFloatAsState(shift.toFloat(), if (from < 0) snap() else spring(stiffness = 700f), label = "room")
                Row(
                    Modifier.zIndex(if (mine) 1f else 0f).onSizeChanged { tall = it.height.coerceAtLeast(1) }.graphicsLayer { translationY = if (mine) way else room * tall }
                        .then(if (mine) Modifier.shadow(6.dp, RoundedCornerShape(14.dp)).background(Theme.paper, RoundedCornerShape(14.dp)) else Modifier)
                        .semantics(mergeDescendants = true) {
                            customActions = listOfNotNull(
                                if (i > 0) CustomAccessibilityAction("Move up") { arrange(moved(i, i - 1)); true } else null,
                                if (i < pins.lastIndex) CustomAccessibilityAction("Move down") { arrange(moved(i, i + 1)); true } else null,
                                CustomAccessibilityAction("Remove from favourites") { remove(pin); true },
                            )
                        }.fillMaxWidth().padding(start = 16.dp),
                    Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
                ) {
                    Icon(symbol(pin.sign), null, tint = pin.tint)
                    Text(name(pin), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Box(
                        Modifier.size(52.dp).pointerInput(pin.id) {
                            detectVerticalDragGestures({ carried = pin.id; way = 0f }, { now() }, { carried = null; way = 0f }) { change, step -> change.consume(); way += step }
                        },
                        Alignment.Center,
                    ) { Icon(symbol("line.3.horizontal"), null, tint = Theme.sub) }
                }
            }
        }
    }
    Haptic(HapticFeedbackType.SegmentFrequentTick, to) { carried != null }
}
