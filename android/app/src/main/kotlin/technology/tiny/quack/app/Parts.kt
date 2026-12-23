package technology.tiny.quack.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

// The parts that many screens are made of. Rows of settings and facts are in Rows.kt.

/** A card on the page. */
@Composable
fun Card(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, padding: PaddingValues = PaddingValues(16.dp), content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(Theme.radius)
    val inside: @Composable () -> Unit = { Column(Modifier.padding(padding), content = content) }
    if (onClick == null) Surface(modifier, shape, Theme.paper, Theme.ink, content = inside) else Surface(onClick, modifier, shape = shape, color = Theme.paper, contentColor = Theme.ink, content = inside)
}

/** What floats over a camera picture, the 3D duck or a map: a tray, a chip, a round button. Liquid Glass on iPhone. */
@Composable
fun Floating(modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(Theme.radius), color: Color = Theme.pane, onClick: (() -> Unit)? = null, enabled: Boolean = true, content: @Composable () -> Unit) {
    val edge = BorderStroke(0.5.dp, Theme.ink.copy(alpha = 0.1f))
    if (onClick == null) Surface(modifier, shape, color, Theme.ink, border = edge, content = content)
    else Surface(onClick, modifier.alpha(if (enabled) 1f else 0.5f), enabled, shape, color, Theme.ink, border = edge, content = content)
}

/** A round button that floats over a picture. `on` fills it with green. */
@Composable
fun RoundButton(sign: String, label: String, modifier: Modifier = Modifier, on: Boolean = false, enabled: Boolean = true, size: Dp = 48.dp, onClick: () -> Unit) {
    Floating(modifier.size(size).semantics { contentDescription = label; if (on) selected = true }, CircleShape, if (on) Theme.green else Theme.pane, onClick, enabled) {
        Box(Modifier.fillMaxSize(), Alignment.Center) { Icon(symbol(sign), null, Modifier.size(size * 0.46f), tint = if (on) Theme.onGreen else Theme.ink) }
    }
}

/** A heading over a part of a page, with room for a button beside it. */
@Composable
fun Heading(text: String, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}) {
    Row(modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        trailing()
    }
}

/**
 * Nothing to show here, why, and what to do about it. What `ContentUnavailableView` is on iPhone.
 * It fills what it gets and scrolls when the words are big.
 */
@Composable
fun Unavailable(title: String, sign: String, modifier: Modifier = Modifier, text: String = "", room: PaddingValues = PaddingValues(), picture: (@Composable () -> Unit)? = null, actions: @Composable ColumnScope.() -> Unit = {}) {
    Box(modifier.fillMaxSize().padding(room), Alignment.Center) {
        Column(Modifier.widthIn(max = 440.dp).verticalScroll(rememberScrollState()).padding(32.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
            if (picture != null) picture() else Icon(symbol(sign), null, Modifier.size(48.dp), tint = Theme.sub)
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            if (text.isNotEmpty()) Text(text, style = MaterialTheme.typography.bodyLarge, color = Theme.sub, textAlign = TextAlign.Center)
            actions()
        }
    }
}

/** Something is on its way, in words. */
@Composable
fun Loading(text: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize(), Arrangement.spacedBy(14.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        CircularProgressIndicator()
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Theme.sub)
    }
}

/**
 * A short question before something that cannot be taken back, or that moves a real duck.
 *
 *     asking?.let { duck -> Question("Remove ${duck.name}?", "…", "Remove", danger = true, { asking = null }) { … } }
 */
@Composable
fun Question(title: String, text: String, yes: String, onDismiss: () -> Unit, danger: Boolean = false, no: String = "Cancel", act: () -> Unit) {
    AlertDialog(
        onDismiss, containerColor = Theme.paper, titleContentColor = Theme.ink, textContentColor = Theme.sub,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) }, text = if (text.isEmpty()) null else ({ Text(text, style = MaterialTheme.typography.bodyLarge) }),
        confirmButton = { Button({ onDismiss(); act() }, colors = if (danger) ButtonDefaults.buttonColors(Theme.stop, Color.White) else ButtonDefaults.buttonColors()) { Text(yes) } },
        dismissButton = { TextButton(onDismiss) { Text(no) } },
    )
}

/** A small filled fact, such as "Real" or "2 of 3 online". */
@Composable
fun Chip(text: String, modifier: Modifier = Modifier, sign: String? = null, color: Color = Theme.base, ink: Color = Theme.ink, onClick: (() -> Unit)? = null) {
    val inside: @Composable () -> Unit = {
        Row(Modifier.heightIn(min = if (onClick == null) 26.dp else 40.dp).padding(horizontal = if (onClick == null) 10.dp else 14.dp, vertical = 4.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            if (sign != null) Icon(symbol(sign), null, Modifier.size(16.dp))
            Text(text, style = if (onClick == null) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge)
        }
    }
    if (onClick == null) Surface(modifier, CircleShape, color, ink, content = inside) else Surface(onClick, modifier, shape = CircleShape, color = color, contentColor = ink, content = inside)
}
