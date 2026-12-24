package technology.tiny.quack.flock

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.Question
import technology.tiny.quack.app.Screen
import technology.tiny.quack.drive.ControlsNotice
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.Move
import technology.tiny.quack.kit.listed
import technology.tiny.quack.kit.titled
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol
import technology.tiny.quack.twin.StageMeter

/** What the row shows. Comparable, so that it is composed again only when one of these changes. */
@Immutable
private data class Together(
    val ducks: List<DuckFacts>, val blocked: Boolean, val canSit: Boolean, val canStand: Boolean, val expressions: List<String>, val moves: List<Pair<String, String>>,
) {
    val meant: List<DuckFacts> get() = ducks.filter { it.meant }

    companion object {
        fun of(flock: Flock): Together {
            val able = flock.calm.targets.filter { it.ready }
            return Together(
                flock.facts, able.isEmpty(), able.any { it.live.seat == false }, able.any { it.live.seat == true },
                able.flatMap { it.about.expressions }.distinct(), able.flatMap { it.about.moves }.distinctBy { it.name }.map { it.name to it.label },
            )
        }
    }
}

/** Commands for all chosen ducks at once. Everything in it comes from the ducks and the dashboard. */
@Composable
fun FlockGroup(ask: (FlockRequest) -> Unit) {
    val model = AppModel.shared
    val flock = LocalFlock.current
    val state by remember(flock) { derivedStateOf { Together.of(flock) } }
    val sounds = model.settings?.sounds.orEmpty()
    val posture = model.settings?.withPosture.orEmpty()
    var sitting by remember { mutableStateOf<String?>(null) }
    var risky by remember { mutableStateOf<Move?>(null) }
    var choosing by remember { mutableStateOf(false) }
    val meant = state.meant
    val names = meant.map { it.name }.listed()
    StageMeter.count("group")

    fun express(name: String) = model.send("express", mapOf("name" to name)) { it.free && name in it.about.expressions }
    fun run(name: String) = model.send("move", mapOf("name" to name)) { duck -> duck.ready && duck.about.moves.any { it.name == name } }
    fun play(name: String) {
        // A simulated duck may fall as often as it likes.
        val doubt = flock.targets.filter { it.isReal && it.ready }.firstNotNullOfOrNull { duck -> duck.about.moves.firstOrNull { it.name == name && !it.trusted } }
        if (doubt != null) risky = doubt else run(name)
    }
    fun choose(which: (DuckFacts) -> Boolean) { choosing = false; model.mean(state.ducks.filter(which).map { it.id }.toSet()) }

    Surface(Modifier.fillMaxWidth(), RoundedCornerShape(Theme.radius), Theme.paper, Theme.ink, border = BorderStroke(1.dp, Theme.line)) {
        Column(Modifier.padding(vertical = 14.dp), Arrangement.spacedBy(12.dp)) {
            Row(Modifier.padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                    Text("Together", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (meant.isEmpty()) "Tick the ducks you want to control." else if (meant.size == state.ducks.size) "Commands go to all ${meant.size} ducks." else "Commands go to $names.",
                        style = MaterialTheme.typography.bodyMedium, color = Theme.sub,
                    )
                }
                Box {
                    TextButton({ choosing = true }) { Text("Choose") }
                    DropdownMenu(choosing, { choosing = false }, shape = RoundedCornerShape(Theme.radius), containerColor = Theme.paper) {
                        Pick("Every duck", "checkmark.circle") { choose { true } }
                        if (state.ducks.any { it.isReal } && state.ducks.any { !it.isReal }) {
                            Pick("Real ducks", "bird") { choose { it.isReal } }
                            Pick("Simulated ducks", "cube") { choose { !it.isReal } }
                        }
                        Pick("Ducks that are online", "wifi") { choose { it.online } }
                        Pick("None", "circle") { choose { false } }
                        val held = meant.filter { it.canRelease }
                        if (held.isNotEmpty()) {
                            HorizontalDivider(color = Theme.line)
                            Pick("Switch motion off for ${held.map { it.name }.listed()}", "power") { choosing = false; ask(FlockRequest.Release(held.map { it.id })) }
                        }
                    }
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
                val off = meant.filter { it.canTake }
                val able = !state.blocked
                Act("Stop", "stop.fill", if (names.isEmpty()) "Stop" else "Stop $names", Theme.stop, meant.isNotEmpty()) { ask(FlockRequest.Stop(meant.map { it.id })) }
                // With nobody able to move, the notice below has this button.
                if (off.isNotEmpty() && able) Act(if (off.size == 1) "Switch motion on" else "Switch motion on for ${off.size}", "power", "Switch motion on for ${off.map { it.name }.listed()}") { ask(FlockRequest.Enable(off.map { it.id })) }
                Act("Drive", "gamecontroller.fill", enabled = able) { model.go(Screen.drive) }
                if (state.canSit) Act("Sit", "arrow.down.to.line", enabled = able) { model.send("seat", mapOf("name" to "sit")) { it.ready && it.live.seat == false } }
                if (state.canStand) Act("Stand", "arrow.up.to.line", enabled = able) { model.send("seat", mapOf("name" to "stand")) { it.ready && it.live.seat == true } }
                Several("Expression", "face.smiling", able, state.expressions.map { it to it.titled }) { if (it in posture) sitting = it else express(it) }
                Several("Move", "figure.dance", able, state.moves, ::play)
                Several("Sound", "speaker.wave.2.fill", able, sounds.map { it to it.titled }) { model.send("sound", mapOf("name" to it)) }
            }
            if (state.blocked && meant.isNotEmpty()) ControlsNotice(Modifier.padding(horizontal = 16.dp))
        }
    }
    sitting?.let { name -> Question("“${name.titled}” also makes them sit down", "Check the space around $names first.", "Play it", { sitting = null }) { express(name) } }
    risky?.let { move -> Question("${move.label} fell over in its rehearsal", "Keep a hand near $names.", "Run it anyway", { risky = null }, danger = true) { run(move.name) } }
}

/** A command with a choice behind it. */
@Composable
private fun Several(title: String, sign: String, enabled: Boolean, all: List<Pair<String, String>>, run: (String) -> Unit) {
    if (all.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    Box {
        Act(title, sign, enabled = enabled) { open = true }
        DropdownMenu(open, { open = false }, shape = RoundedCornerShape(Theme.radius), containerColor = Theme.paper) {
            for ((name, label) in all) DropdownMenuItem({ Text(label, style = MaterialTheme.typography.bodyLarge) }, { open = false; run(name) })
        }
    }
}
@Composable
private fun Pick(title: String, sign: String, choose: () -> Unit) = DropdownMenuItem({ Text(title, style = MaterialTheme.typography.bodyLarge) }, choose, leadingIcon = { Icon(symbol(sign), null, tint = Theme.sub) })
