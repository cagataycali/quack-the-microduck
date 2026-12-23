package technology.tiny.quack.map

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.Card
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.monospacedDigit
import technology.tiny.quack.look.symbol

/** A card that says the main thing while folded. */
@Composable
fun FoldingCard(title: String, sign: String, summary: String, open: Boolean, turn: () -> Unit, content: @Composable () -> Unit) = Card(Modifier.fillMaxWidth(), padding = PaddingValues()) {
    Row(Modifier.folds(open, turn).heightIn(min = 64.dp).padding(16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Box(Modifier.width(28.dp), Alignment.Center) { Icon(symbol(sign), null, Modifier.size(24.dp), tint = Theme.green) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            AnimatedVisibility(!open) { Text(summary, style = MaterialTheme.typography.bodyMedium, color = Theme.sub, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
        Arrow(open)
    }
    AnimatedVisibility(open) { Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 18.dp), Arrangement.spacedBy(12.dp)) { content() } }
}
/** The same inside a card, for a part of it. */
@Composable
internal fun FoldingPart(title: String, content: @Composable () -> Unit) {
    var open by rememberSaveable(title) { mutableStateOf(false) }
    Column {
        Row(Modifier.folds(open) { open = !open }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Arrow(open)
        }
        AnimatedVisibility(open) { Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.spacedBy(10.dp)) { content() } }
    }
}
private fun Modifier.folds(open: Boolean, turn: () -> Unit) = clickable(role = Role.Button, onClick = turn).semantics { stateDescription = if (open) "Unfolded" else "Folded" }
@Composable
private fun Arrow(open: Boolean) {
    val turned by animateFloatAsState(if (open) 180f else 0f, label = "arrow")
    Icon(symbol("chevron.down"), null, Modifier.rotate(turned), tint = Theme.sub)
}

/** One fact on a line; below each other when the text is large. */
@Composable
fun Fact(label: String, value: String, warn: Boolean = false) = FittingPair(
    Modifier.semantics(mergeDescendants = true) {},
    { Text(label, style = MaterialTheme.typography.bodyMedium, color = Theme.sub) },
    {
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            if (warn) Icon(symbol("exclamationmark.triangle.fill"), null, Modifier.size(16.dp), tint = Theme.amber)
            Text(value, style = MaterialTheme.typography.bodyMedium.monospacedDigit(), fontWeight = FontWeight.Medium, color = if (warn) Theme.amberText else Theme.ink)
        }
    },
)
