package technology.tiny.quack.drive

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.util.Locale
import technology.tiny.quack.app.Floating
import technology.tiny.quack.flock.bigText
import technology.tiny.quack.kit.DrivePin
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol
import technology.tiny.quack.settings.Haptic

/** Something that holds the person up, and the one button that helps. */
@Composable
fun DriveHint(text: String, sign: String, modifier: Modifier = Modifier, detail: String = "", action: @Composable () -> Unit = {}) {
    Floating(modifier.fillMaxWidth()) {
        val big = bigText
        Column(Modifier.padding(start = 16.dp, end = 10.dp, top = 8.dp, bottom = 8.dp)) {
            Row(Modifier.heightIn(min = 44.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Icon(symbol(sign), null, tint = Theme.amberText)
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                    Text(text, style = MaterialTheme.typography.labelLarge)
                    if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodySmall, color = Theme.faint)
                }
                if (!big) action()
            }
            // Beside a big button the words would have a letter in each line.
            if (big) action()
        }
    }
}

/** Nothing here, and what to do about it. */
@Composable
fun DriveEmpty(sign: String, text: String, action: @Composable () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(vertical = 24.dp, horizontal = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        Icon(symbol(sign), null, Modifier.size(32.dp), tint = Theme.faint)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Theme.faint, textAlign = TextAlign.Center)
        action()
    }
}

/**
 * Something to press that gives way under the finger. Held, it opens a small menu, for example to pin it to the screen.
 * The menu also works while the thing itself cannot be played now.
 */
@Composable
fun DrivePress(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, playing: Boolean = false, shape: Shape = RoundedCornerShape(16.dp), color: Color = Theme.ink.copy(alpha = 0.08f),
    label: String? = null, hint: String? = null, menu: (@Composable (close: () -> Unit) -> Unit)? = null, content: @Composable BoxScope.() -> Unit,
) {
    val touch = remember { MutableInteractionSource() }
    val down by touch.collectIsPressedAsState()
    val scale by animateFloatAsState(if (down && enabled) 0.95f else 1f, label = "press")
    val fill by animateColorAsState(if (playing) Theme.green.copy(alpha = 0.26f) else color, label = "fill")
    var open by remember { mutableStateOf(false) }
    Haptic(HapticFeedbackType.VirtualKey, down) { down && enabled }
    Box(
        modifier.graphicsLayer { scaleX = scale; scaleY = scale; alpha = if (enabled || playing) 1f else 0.45f }.clip(shape).background(fill)
            .combinedClickable(
                touch, ripple(), enabled = enabled || menu != null, role = Role.Button, onClickLabel = hint,
                onLongClickLabel = if (menu == null) null else "More", onLongClick = if (menu == null) null else ({ open = true }), onClick = { if (enabled) onClick() },
            )
            .semantics(mergeDescendants = true) { if (label != null) contentDescription = label; if (!enabled) disabled() },
    ) {
        content()
        if (menu != null) DriveMenu(open, { open = false }) { menu { open = false } }
    }
}

/** The app's menus, all of one kind. */
@Composable
fun DriveMenu(open: Boolean, close: () -> Unit, content: @Composable () -> Unit) =
    DropdownMenu(open, close, shape = RoundedCornerShape(16.dp), containerColor = Theme.paper) { content() }
@Composable
fun DriveMenuItem(text: String, sign: String? = null, chosen: Boolean = false, danger: Boolean = false, enabled: Boolean = true, leads: Boolean = false, onClick: () -> Unit) = DropdownMenuItem(
    { Text(text, color = if (danger) MaterialTheme.colorScheme.error else Color.Unspecified) }, onClick, enabled = enabled,
    leadingIcon = sign?.let { { Icon(symbol(it), null, tint = if (danger) MaterialTheme.colorScheme.error else Theme.sub) } },
    trailingIcon = if (chosen) ({ Icon(symbol("checkmark"), "Chosen", tint = Theme.green) }) else if (leads) ({ Icon(symbol("chevron.right"), null, tint = Theme.sub) }) else null,
)
@Composable
fun DrivePinItem(deck: DriveDeck, pin: DrivePin, close: () -> Unit) {
    val on = deck.isPinned(pin)
    DriveMenuItem(if (on) "Remove from favourites" else "Add to favourites", if (on) "star.slash" else "star") { deck.toggle(pin); close() }
}

/** How fast a full stick is. */
@Composable
internal fun DrivePace(deck: DriveDeck, across: Boolean) {
    Floating(shape = CircleShape) {
        val paces = if (across) DriveDeck.Pace.entries else DriveDeck.Pace.entries.reversed()
        val inside: @Composable () -> Unit = { for (pace in paces) PaceButton(deck, pace) }
        val group = Modifier.selectableGroup().semantics { contentDescription = "Speed" }
        if (across) Row(group) { inside() } else Column(group) { inside() }
    }
    Haptic(HapticFeedbackType.SegmentTick, deck.pace)
}
@Composable
private fun PaceButton(deck: DriveDeck, pace: DriveDeck.Pace) {
    val on = deck.pace == pace
    val fill by animateColorAsState(if (on) Theme.green else Color.Transparent, label = "pace")
    Box(
        Modifier.size(48.dp).clip(CircleShape).selectable(on, role = Role.RadioButton) { deck.pace = pace }
            .semantics { contentDescription = "${pace.title}, ${String.format(Locale.getDefault(), "%.2f", deck.speed(pace))} metres a second" },
        Alignment.Center,
    ) { Box(Modifier.size(40.dp).background(fill, CircleShape), Alignment.Center) { Icon(symbol(pace.symbol), null, Modifier.size(22.dp), tint = if (on) Theme.onGreen else Theme.ink) } }
}
