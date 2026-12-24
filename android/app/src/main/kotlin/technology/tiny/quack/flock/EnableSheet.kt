package technology.tiny.quack.flock

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.Section
import technology.tiny.quack.app.Sheet
import technology.tiny.quack.app.StopButton
import technology.tiny.quack.look.BatteryLabel
import technology.tiny.quack.look.DuckBadge
import technology.tiny.quack.look.Theme

/** A real duck needs a person's yes before it may move: where it stands, and its battery. */
@Composable
fun EnableSheet(ids: List<String>, onDismiss: () -> Unit) {
    val flock = LocalFlock.current
    val ducks by remember(flock, ids) { derivedStateOf { flock.facts.filter { it.id in ids } } }
    val real = ducks.filter { it.isReal }
    var keep by rememberSaveable { mutableStateOf(true) }
    // With an older dashboard motion ends with this connection, unless the person wants it to stay.
    val asksToKeep = ids.any { flock.calm.duck(it)?.live?.control?.shared == false }
    Sheet(onDismiss, "Switch motion on for ${if (ducks.size == 1) ducks[0].name else "${ducks.size} ducks"}?") { close ->
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(20.dp)) {
            Section(
                color = Theme.base,
                footer = "Check that ${if (real.size > 1) "each duck" else real.firstOrNull()?.name ?: "the duck"} is on a clear, level floor and in sight. Keep people and pets away." +
                    if (real.size > 1) " They all move at the same time, so leave room between them." else "",
            ) {
                for (duck in ducks) item {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                        DuckBadge(duck.color, 44.dp)
                        Column(Modifier.weight(1f)) {
                            Text(duck.name, style = MaterialTheme.typography.titleMedium)
                            if (duck.controlsTone == Tone.warn && duck.controls != null) Text(duck.controls, style = MaterialTheme.typography.bodySmall, color = Theme.amberText)
                            if (duck.versionsDiffer) Text("The robot and the dashboard speak different versions. Check Care first.", style = MaterialTheme.typography.bodySmall, color = Theme.amberText)
                        }
                        BatteryLabel(duck.battery, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            Section(
                color = Theme.base,
                footer = (if (asksToKeep && !keep) "Stop, a closed app, a fall or a lost link switches motion off again."
                    else "Motion is one switch for everybody who is signed in, and for agents. It stays on until somebody switches it off.") +
                    " Stop ends walking. It cannot cut the motors' power or interrupt a move that already runs.",
            ) { if (asksToKeep) switch("Keep motion on until I switch it off", keep) { keep = it } }
        }
        // The sheet covers the Stop bar, and another duck may be walking.
        Row(Modifier.padding(horizontal = 16.dp).padding(top = 16.dp, bottom = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            StopButton()
            Button({ close { AppModel.shared.enable(ids, keep); onDismiss() } }, Modifier.weight(1f).heightIn(min = 56.dp)) { Text("Switch motion on", style = MaterialTheme.typography.titleMedium) }
        }
    }
}

/** Switches motion on. With an older dashboard it first takes over politely where another of the owner's screens holds the duck. */
fun AppModel.enable(ids: List<String>, keep: Boolean? = null) {
    val flock = flock ?: return
    attempt {
        val ducks = ids.mapNotNull(flock::duck)
        for (duck in ducks) if (duck.live.control.busy && !duck.live.control.guest) flock.api.stop(listOf(duck.id), release = true)
        if (ducks.any { it.live.control.busy }) flock.nextState()
        flock.enable(keep, ids)
    }
}
