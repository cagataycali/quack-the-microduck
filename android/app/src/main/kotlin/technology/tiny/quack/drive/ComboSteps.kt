package technology.tiny.quack.drive

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.monospacedDigit
import technology.tiny.quack.look.symbol

/** The steps of the combo being put together. Drag the handle to reorder; TalkBack has actions for it. */
@Composable
internal fun ComboSteps(deck: DriveDeck) {
    val steps = deck.combo.steps
    val list = rememberLazyListState()
    // Two steps can be the same words. Which of them it is keeps them apart while they glide.
    val keys = remember(steps) { val seen = HashMap<String, Int>(); steps.map { step -> val n = seen.merge(step, 1, Int::plus); "$step $n" } }
    var held by remember { mutableStateOf<String?>(null) }
    var shift by remember { mutableFloatStateOf(0f) }

    fun drag(by: Float) {
        shift += by
        val from = held?.let(keys::indexOf) ?: return
        val shown = list.layoutInfo.visibleItemsInfo
        val own = shown.firstOrNull { it.index == from } ?: return
        val other = shown.firstOrNull { if (shift > 0) it.index == from + 1 && shift > it.size / 2f else it.index == from - 1 && -shift > it.size / 2f } ?: return
        // The list holds on to its first row, and would scroll along when that one moves.
        if (minOf(from, other.index) == list.firstVisibleItemIndex) list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        shift -= (other.offset - own.offset).toFloat()
        deck.combo = deck.combo.move(from, other.index)
    }
    LazyColumn(state = list) {
        itemsIndexed(steps, { i, _ -> keys[i] }) { i, step ->
            val lifted = held == keys[i]
            val rise by animateDpAsState(if (lifted) 6.dp else 0.dp, label = "rise")
            Row(
                (if (lifted) Modifier.zIndex(1f).graphicsLayer { translationY = shift } else Modifier.animateItem())
                    .fillMaxWidth().heightIn(min = 48.dp).shadow(rise, RoundedCornerShape(12.dp)).background(if (lifted) Theme.paper else Theme.pane.copy(alpha = 0f), RoundedCornerShape(12.dp))
                    .semantics(mergeDescendants = true) {
                        customActions = listOfNotNull(
                            CustomAccessibilityAction("Remove") { deck.combo = deck.combo.remove(i); true },
                            if (i > 0) CustomAccessibilityAction("Move up") { deck.combo = deck.combo.move(i, i - 1); true } else null,
                            if (i < steps.size - 1) CustomAccessibilityAction("Move down") { deck.combo = deck.combo.move(i, i + 1); true } else null,
                        )
                    },
                Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
            ) {
                Text("${i + 1}", Modifier.padding(start = 6.dp).widthIn(min = 18.dp), style = MaterialTheme.typography.labelMedium.monospacedDigit(), color = Theme.faint)
                Text(deck.stepName(step), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                IconButton({ deck.combo = deck.combo.remove(i) }) { Icon(symbol("xmark"), "Remove ${deck.stepName(step)}", Modifier.size(18.dp), tint = Theme.faint) }
                Box(
                    Modifier.size(48.dp).draggable(
                        rememberDraggableState(::drag), Orientation.Vertical, startDragImmediately = true,
                        onDragStarted = { shift = 0f; held = keys.getOrNull(i) }, onDragStopped = { held = null; shift = 0f },
                    ).semantics { contentDescription = "Drag to reorder" }, Alignment.Center,
                ) { Icon(symbol("line.3.horizontal"), null, tint = Theme.faint) }
            }
        }
    }
}
