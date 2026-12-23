package technology.tiny.quack.home

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.flock.ShellDot
import technology.tiny.quack.flock.bigText
import technology.tiny.quack.flock.facts
import technology.tiny.quack.look.BatteryLabel
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol
import technology.tiny.quack.look.title
import technology.tiny.quack.twin.StageMeter

/** How the duck is, in one word, and what kind of duck it is. */
@Composable
internal fun HomeHeadline(id: String, modifier: Modifier = Modifier) {
    val flock = LocalFlock.current
    val duck by remember(flock, id) { derivedStateOf { flock.facts(id) } }
    val now = duck ?: return
    StageMeter.count("headline")
    val says = "${now.name}: ${now.mood}. ${if (now.isReal) "A real duck" else "A simulated duck"}, ${now.color.title}." + (now.battery?.let { " Battery $it percent." } ?: "")
    Column(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = says; heading() }, Arrangement.spacedBy(10.dp)) {
        Crossfade(now.mood, label = "mood") { mood ->
            Text(mood, style = MaterialTheme.typography.headlineLarge, color = if (!now.warn) Theme.ink else if (now.online) Theme.amberText else Theme.sub)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Fact(if (now.isReal) Theme.amber.copy(alpha = 0.22f) else Theme.mint) {
                Icon(symbol(if (now.isReal) "bird.fill" else "cube.transparent"), null, Modifier.size(18.dp))
                Text(if (now.isReal) "Real duck" else "Simulated", style = MaterialTheme.typography.labelLarge)
            }
            Fact { ShellDot(now.color, 14.dp); Text(now.color.title, style = MaterialTheme.typography.labelLarge) }
            // With large letters the bar below has no room for it.
            if (bigText && now.battery != null) Fact { BatteryLabel(now.battery, style = MaterialTheme.typography.labelLarge) }
        }
    }
}

@Composable
private fun Fact(color: Color = Theme.paper, content: @Composable RowScope.() -> Unit) = Surface(shape = CircleShape, color = color, contentColor = Theme.ink) {
    Row(Modifier.heightIn(min = 34.dp).padding(horizontal = 13.dp, vertical = 6.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically, content)
}
