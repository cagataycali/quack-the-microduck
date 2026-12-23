package technology.tiny.quack.flock

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.Screen
import technology.tiny.quack.kit.Shell
import technology.tiny.quack.look.StatusDot
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.color
import technology.tiny.quack.look.symbol
import technology.tiny.quack.settings.Haptic

/**
 * Chooses one duck or the whole flock. Goes in the bar at the top.
 *
 * @param floats it lies over a picture, so it brings a ground of its own
 */
@Composable
fun DuckPicker(modifier: Modifier = Modifier, floats: Boolean = false) {
    val flock = LocalFlock.current
    val model = AppModel.shared
    val ducks by remember(flock) { derivedStateOf { flock.facts } }
    val focus by remember(flock) { derivedStateOf { flock.calm.focus?.id } }
    var open by remember { mutableStateOf(false) }
    val shown = ducks.firstOrNull { it.id == focus }
    val meant = ducks.count { it.meant }
    val title = when {
        shown != null -> shown.name
        ducks.isEmpty() -> "Ducks"
        meant == ducks.size -> "All ducks"
        else -> "$meant of ${ducks.size} ducks"
    }
    Surface(
        { open = true },
        modifier.semantics {
            contentDescription = if (shown != null) "${shown.name}, ${shown.line}" else title
            onClick("Choose which duck you see and control") { open = true; true }
        },
        shape = CircleShape, color = if (floats) Theme.pane else Color.Transparent, contentColor = Theme.ink,
        border = if (floats) BorderStroke(0.5.dp, Theme.ink.copy(alpha = 0.1f)) else null,
    ) {
        Row(Modifier.heightIn(min = 48.dp).padding(start = 16.dp, end = 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            StatusDot(shown?.online ?: ducks.any { it.online }, warn = shown?.warn ?: false)
            Text(title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(symbol("chevron.down"), null, tint = Theme.sub)
        }
        DropdownMenu(open, { open = false }, Modifier.widthIn(min = 240.dp), shape = RoundedCornerShape(Theme.radius), containerColor = Theme.paper) {
            fun choose(id: String?) { open = false; model.show(id) }
            if (ducks.size > 1) {
                One("All ducks", if (meant < ducks.size && focus == null) "$meant of ${ducks.size} take part" else "", focus == null, { choose(null) }) {
                    Icon(symbol("square.grid.2x2.fill"), null, tint = Theme.green)
                }
            }
            for (duck in ducks) One(duck.name, duck.line, focus == duck.id, { choose(duck.id) }) { ShellDot(duck.color, 22.dp) }
            if (ducks.size > 1 && focus == null) {
                HorizontalDivider(Modifier.padding(vertical = 4.dp), color = Theme.line)
                Text("Who takes part", Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall, color = Theme.sub)
                // It stays open: people tick several.
                for (duck in ducks) DropdownMenuItem(
                    { Text(duck.name, style = MaterialTheme.typography.bodyLarge) }, { model.toggle(duck.id) },
                    Modifier.semantics { role = Role.Checkbox; toggleableState = ToggleableState(duck.meant) }, leadingIcon = { Checkbox(duck.meant, null) },
                )
            }
            if (model.tab != Screen.flock) {
                HorizontalDivider(Modifier.padding(vertical = 4.dp), color = Theme.line)
                DropdownMenuItem({ Text("Manage ducks", style = MaterialTheme.typography.bodyLarge) }, { open = false; model.go(Screen.flock) }, leadingIcon = { Icon(symbol("slider.horizontal.3"), null, tint = Theme.sub) })
            }
        }
    }
    Haptic(HapticFeedbackType.SegmentTick, focus)
}

@Composable
private fun One(title: String, line: String, chosen: Boolean, choose: () -> Unit, sign: @Composable () -> Unit) = DropdownMenuItem(
    {
        Column(Modifier.padding(vertical = 6.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (line.isNotEmpty()) Text(line, style = MaterialTheme.typography.bodySmall, color = Theme.sub)
        }
    },
    choose, Modifier.semantics { selected = chosen }, leadingIcon = sign, trailingIcon = if (chosen) ({ Icon(symbol("checkmark"), null, tint = Theme.green) }) else null,
)

/** What a menu or a list says about a duck in one line. */
val DuckFacts.line: String
    get() = listOfNotNull(if (online && !warn && doing.isNotEmpty()) doing else mood, battery?.let { "$it%" }, if (isReal) null else "Simulated").joinToString(" · ")

/** The duck's own colour, with an edge so that cream shows on white and graphite on black. */
@Composable
fun ShellDot(color: Shell, size: Dp) = Spacer(Modifier.size(size).background(color.color, CircleShape).border(0.5.dp, Theme.ink.copy(alpha = 0.3f), CircleShape))
