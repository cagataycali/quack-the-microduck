package technology.tiny.quack.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Floating
import technology.tiny.quack.app.LimitedText
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.drive.DriveMenu
import technology.tiny.quack.drive.DriveMenuItem
import technology.tiny.quack.flock.ShellDot
import technology.tiny.quack.flock.bigText
import technology.tiny.quack.flock.enable
import technology.tiny.quack.flock.facts
import technology.tiny.quack.look.BatteryLabel
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol
import technology.tiny.quack.look.title
import technology.tiny.quack.twin.StageMeter

/**
 * How the duck is, what kind of duck it is and its colour, as chips on its picture. The first one switches motion.
 *
 * @param ask shows what a person must check before a real duck may move
 */
@Composable
internal fun HomeFacts(id: String, ask: () -> Unit) {
    val flock = LocalFlock.current
    val duck by remember(flock, id) { derivedStateOf { flock.facts(id) } }
    val still by remember(flock, id) { derivedStateOf { flock.calm.duck(id)?.canEnable == true } }
    val now = duck ?: return
    val battery = now.battery.takeIf { bigText }
    StageMeter.count("facts")
    LimitedText(1.6f) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            when {
                // A real duck may walk off a table.
                still -> Floating(shape = CircleShape, color = Theme.green, onClick = { if (now.isReal) ask() else AppModel.shared.enable(listOf(id)) }) {
                    Inside { Icon(symbol("power"), null, Modifier.size(18.dp), tint = Theme.onGreen); Words("Switch motion on", Theme.onGreen) }
                }
                now.canRelease -> Mood(id, now.name, now.mood, now.warn)
                else -> Fact("${now.name}: ${now.mood}") { Words(now.mood, if (now.warn) Theme.amberText else Theme.ink) }
            }
            Fact(if (now.isReal) "A real duck" else "A simulated duck") { Icon(symbol(if (now.isReal) "bird.fill" else "cube.transparent"), null, Modifier.size(16.dp)); Words(if (now.isReal) "Real duck" else "Simulated") }
            Fact { ShellDot(now.color, 12.dp); Words(now.color.title) }
            // With large letters the bar below has no room for it.
            if (battery != null) Fact { BatteryLabel(battery, style = MaterialTheme.typography.labelLarge) }
        }
    }
}

/** How a duck is that may move, with the way to end that. */
@Composable
private fun Mood(id: String, name: String, mood: String, warn: Boolean) = Box {
    val flock = LocalFlock.current
    var open by remember { mutableStateOf(false) }
    Floating(Modifier.semantics { contentDescription = "$name: $mood" }, CircleShape, onClick = { open = true }) {
        Inside { Words(mood, if (warn) Theme.amberText else Theme.ink); Icon(symbol("chevron.down"), null, Modifier.size(16.dp), tint = Theme.sub) }
    }
    DriveMenu(open, { open = false }) {
        DriveMenuItem("Switch motion off", "power") { open = false; AppModel.shared.attempt { flock.halt(listOf(id), release = true) } }
    }
}

@Composable
private fun Fact(says: String? = null, content: @Composable RowScope.() -> Unit) =
    Floating(Modifier.padding(vertical = 3.dp).then(if (says == null) Modifier else Modifier.semantics(mergeDescendants = true) { contentDescription = says }), CircleShape) { Inside(content) }
@Composable
private fun Inside(content: @Composable RowScope.() -> Unit) = Row(Modifier.heightIn(min = 36.dp).padding(horizontal = 12.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically, content)
@Composable
private fun Words(text: String, color: Color = Theme.ink) = Text(text, style = MaterialTheme.typography.labelLarge, color = color, maxLines = 1)
