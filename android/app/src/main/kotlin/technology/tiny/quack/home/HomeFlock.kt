package technology.tiny.quack.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Chip
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.drive.ControlsNotice
import technology.tiny.quack.flock.ShellDot
import technology.tiny.quack.flock.bigText
import technology.tiny.quack.kit.Shell
import technology.tiny.quack.kit.doings
import technology.tiny.quack.look.BatteryLabel
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol
import technology.tiny.quack.twin.ArenaView
import technology.tiny.quack.twin.StageMeter

/** All ducks at once, on one floor. A tap opens one. */
@Composable
internal fun HomeFlock() = HomePage(null, { top, modifier -> HomeArena(top, modifier) }) { inset ->
    val flock = LocalFlock.current
    ControlsNotice(inset)
    Column(inset.background(Theme.paper, RoundedCornerShape(Theme.radius)).clip(RoundedCornerShape(Theme.radius))) {
        flock.about.forEachIndexed { i, duck ->
            key(duck.id) {
                if (i > 0) HorizontalDivider(Modifier.padding(start = 60.dp), color = Theme.line)
                HomeBird(duck.id)
            }
        }
    }
    HomeDemo(inset)
}

@Composable
private fun HomeArena(top: Dp, modifier: Modifier) = Box(modifier) {
    StageMeter.count("arena")
    val flock = LocalFlock.current
    ArenaView(flock.ducks, flock.calm.targets.map { it.id }.toSet(), Modifier.fillMaxSize(), headroom = top) { AppModel.shared.show(it) }
    HomeFade(Modifier.align(Alignment.BottomCenter))
    HomeLink(Modifier.align(Alignment.TopCenter).padding(top = top + 8.dp))
}

/** One duck in the list. Small and comparable, so that a row is composed again only when its words change. */
@Immutable
private data class Bird(val name: String, val color: Shell, val real: Boolean, val mood: String, val warn: Boolean, val battery: Int?, val doing: String, val meant: Boolean)

/** How a duck is, whether it takes part, and the way to it. */
@Composable
private fun HomeBird(id: String) {
    val flock = LocalFlock.current
    val model = AppModel.shared
    val bird by remember(flock, id) {
        derivedStateOf {
            flock.duck(id)?.let { duck ->
                val doing = duck.doings(flock.calls, flock.working).firstOrNull()
                Bird(
                    duck.name, duck.about.color, duck.isReal, duck.mood.text, duck.mood.warn, if (duck.live.online) duck.battery else null,
                    doing?.let { if (it.detail.isEmpty()) it.title else "${it.title} · ${it.detail}" }.orEmpty(), id !in flock.left,
                )
            }
        }
    }
    val now = bird ?: return
    val big = bigText
    Row(Modifier.fillMaxWidth().padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconToggleButton(now.meant, { flock.toggle(id) }, Modifier.semantics {
            contentDescription = if (now.meant) "${now.name} takes part" else "${now.name} is left out"
            onClick("Commands for all ducks go to those who take part") { flock.toggle(id); true }
        }) { Icon(symbol(if (now.meant) "checkmark.circle.fill" else "circle"), null, tint = if (now.meant) Theme.green else Theme.sub.copy(alpha = 0.6f)) }
        Row(
            Modifier.weight(1f).clickable(onClickLabel = "Opens this duck", role = Role.Button) { model.show(id) }.heightIn(min = 68.dp).padding(start = 8.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
            Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(now.name, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium, color = Theme.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    ShellDot(now.color, 12.dp)
                    if (now.real) Chip("Real", color = Theme.amber.copy(alpha = 0.22f))
                }
                Text(now.doing.ifEmpty { now.mood }, style = MaterialTheme.typography.bodyMedium, color = if (now.warn) Theme.amberText else Theme.sub, maxLines = if (big) 3 else 1, overflow = TextOverflow.Ellipsis)
                if (big) BatteryLabel(now.battery, style = MaterialTheme.typography.bodySmall)
            }
            if (!big) BatteryLabel(now.battery, style = MaterialTheme.typography.bodySmall)
            Icon(symbol("chevron.right"), null, Modifier.size(20.dp), tint = Theme.sub.copy(alpha = 0.7f))
        }
    }
}
