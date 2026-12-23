package technology.tiny.quack.map

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Floating
import technology.tiny.quack.app.LimitedText
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

/** One of two or three, side by side. */
@Composable
internal fun <T> Segments(all: List<T>, now: T, name: (T) -> String, modifier: Modifier = Modifier, choose: (T) -> Unit) = LimitedText {
    SingleChoiceSegmentedButtonRow(modifier) {
        all.forEachIndexed { i, one ->
            SegmentedButton(
                one == now, { choose(one) }, SegmentedButtonDefaults.itemShape(i, all.size), icon = {},
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = Theme.green, activeContentColor = Theme.onGreen, activeBorderColor = Theme.green,
                    inactiveContainerColor = Theme.pane, inactiveContentColor = Theme.ink, inactiveBorderColor = Theme.line,
                ),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            ) { Text(name(one), style = MaterialTheme.typography.labelLarge, maxLines = 1, autoSize = TextAutoSize.StepBased(10.sp, MaterialTheme.typography.labelLarge.fontSize)) }
        }
    }
}

/** The map or the distances. As narrow as its words, because it shares its line with the duck's name. */
@Composable
internal fun Sights(now: Sight, choose: (Sight) -> Unit) = Floating(shape = CircleShape) {
    Row(Modifier.height(48.dp).padding(4.dp).selectableGroup()) {
        for (one in Sight.entries) {
            val on = one == now
            Box(
                Modifier.fillMaxHeight().clip(CircleShape).background(if (on) Theme.green else Color.Transparent).selectable(on, role = Role.Tab) { choose(one) }.padding(horizontal = 14.dp),
                Alignment.Center,
            ) { Text(one.title, style = MaterialTheme.typography.labelLarge, color = if (on) Theme.onGreen else Theme.ink, maxLines = 1) }
        }
    }
}

/** The small picture beside the map, and forgetting the map. */
@Composable
internal fun MapMore(id: String, state: MapState) {
    var open by remember { mutableStateOf(false) }
    val flock = LocalFlock.current
    Box(Modifier.padding(start = 8.dp, end = 10.dp)) {
        Floating(shape = CircleShape) { IconButton({ open = true }) { Icon(symbol("ellipsis"), "More") } }
        DropdownMenu(open, { open = false }, shape = RoundedCornerShape(16.dp), containerColor = Theme.paper) {
            Text("Small picture", Modifier.padding(horizontal = 12.dp, vertical = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall, color = Theme.green)
            for (one in Corner.entries) DropdownMenuItem(
                { Text(one.title) }, { open = false; corner = one }, leadingIcon = { Icon(symbol(one.sign), null) },
                trailingIcon = if (one == corner) ({ Icon(symbol("checkmark"), "Chosen", tint = Theme.green) }) else null,
            )
            HorizontalDivider(Modifier.padding(vertical = 4.dp), color = Theme.line)
            val red = MaterialTheme.colorScheme.error
            DropdownMenuItem({ Text("Forget the map…", color = red) }, { open = false; flock.calm.duck(id)?.let { forget(it.name, id, state) } }, leadingIcon = { Icon(symbol("trash"), null, tint = red) })
        }
    }
}
private fun forget(name: String, id: String, state: MapState) {
    val model = AppModel.shared
    state.question = MapQuestion("Forget the map?", "$name starts a new one where it stands. Named places and what it saw are forgotten too.", "Forget the map", danger = true) {
        state.picked = null
        model.attempt {
            model.flock?.api?.firmware(id, "map.wipe")
            state.framing = MapState.Framing.whole
            "The map starts again"
        }
    }
}
