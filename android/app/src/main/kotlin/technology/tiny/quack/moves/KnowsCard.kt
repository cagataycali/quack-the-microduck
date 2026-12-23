package technology.tiny.quack.moves

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.Screen
import technology.tiny.quack.flock.EnableSheet
import technology.tiny.quack.kit.DriveNotice
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.Move
import technology.tiny.quack.kit.MoveCheck
import technology.tiny.quack.kit.MoveLesson
import technology.tiny.quack.kit.facts
import technology.tiny.quack.kit.origin
import technology.tiny.quack.look.StatusDot
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

/**
 * The ducks that know a move: run it now, what stands in the way and the button that helps, or forget it.
 *
 * @param newest the version on the Hub, to tell an old one
 * @param fresh it was taught a moment ago
 */
@Composable
internal fun KnowsCard(title: String, versions: Map<String, Move>, seated: Boolean?, newest: String?, fresh: Boolean) {
    val flock = LocalFlock.current
    val ids by remember(flock, versions) { derivedStateOf { flock.calm.ducks.map { it.id }.filter { it in versions } } }
    var menu by remember { mutableStateOf(false) }
    var forgetting by remember { mutableStateOf(false) }
    val first = flock.about.firstOrNull { it.id == ids.firstOrNull() }?.name.orEmpty()
    MoveCard(if (fresh) "Try it now" else if (ids.size == 1) "$first knows it" else "${ids.size} ducks know it", trailing = {
        Box {
            IconButton({ menu = true }) { Icon(symbol("ellipsis"), "More", tint = Theme.sub) }
            DropdownMenu(menu, { menu = false }, shape = RoundedCornerShape(16.dp), containerColor = Theme.paper) {
                val red = MaterialTheme.colorScheme.error
                DropdownMenuItem({ Text("Forget it", color = red) }, { menu = false; forgetting = true }, leadingIcon = { Icon(symbol("trash"), null, tint = red) })
            }
        }
    }) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ids.forEachIndexed { at, id ->
                if (at > 0) HorizontalDivider(color = Theme.line)
                KnowsRow(title, id, versions.getValue(id), seated, newest)
            }
        }
        if (ids.size > 1) RunMoveButton(title, versions, seated) { state ->
            SoftButton(if (state.running) "Running…" else "Run on every duck that can", Modifier.fillMaxWidth(), enabled = state.enabled, onClick = state.press)
        }
    }
    if (forgetting) ForgetMove(title, versions) { forgetting = false }
}

@Composable
private fun KnowsRow(title: String, id: String, move: Move, seated: Boolean?, newest: String?) {
    val flock = LocalFlock.current
    val duck by remember(flock, id) { derivedStateOf { flock.calm.duck(id) } }
    val now = duck ?: return
    val check = MoveCheck(now, move, seated)
    val words: @Composable (Modifier) -> Unit = { place ->
        Column(place.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(2.dp)) {
            DuckLine(now, warn = now.mood.warn)
            Text(detail(now, move, check, newest), style = MaterialTheme.typography.bodyMedium, color = if (move.trusted) Theme.sub else Theme.amberText)
        }
    }
    val button: @Composable () -> Unit = {
        fun seat(name: String) = AppModel.shared.attempt { flock.send("seat", mapOf("name" to name), ids = listOf(id)) }
        when (check) {
            MoveCheck.Stand -> SoftButton("Stand up") { seat("stand") }
            MoveCheck.Sit -> SoftButton("Sit down") { seat("sit") }
            MoveCheck.Enable, is MoveCheck.Blocked -> DuckHelp(now, DriveNotice.all(listOf(now)).firstOrNull()?.way)
            else -> RunMoveButton(title, mapOf(id to move), seated) { state ->
                Button(state.press, Modifier.heightIn(min = 44.dp).semantics { contentDescription = state.says }, state.enabled, colors = ButtonDefaults.buttonColors(Theme.green, Theme.onGreen), contentPadding = PaddingValues(horizontal = 22.dp)) {
                    Text(if (state.running) "Running…" else "Run", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
    if (LocalDensity.current.fontScale > 1.5f) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { words(Modifier); button() }
    else Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) { words(Modifier.weight(1f)); button() }
}
private fun detail(duck: Duck, move: Move, check: MoveCheck, newest: String?): String = when {
    check is MoveCheck.Blocked -> check.why
    check == MoveCheck.Stand -> "It sits, and this move starts standing."
    check == MoveCheck.Sit -> "This move starts sitting."
    check == MoveCheck.Enable -> "Its controls are off."
    duck.live.control.effect == move.name -> "Running now"
    !move.trusted -> "Fell in its rehearsal"
    newest != null && newest != move.origin?.sha -> "Knows an earlier version"
    else -> move.facts
}

/** A duck's dot, its name and whether it is a real one. */
@Composable
internal fun DuckLine(duck: Duck, warn: Boolean, modifier: Modifier = Modifier) = Row(modifier, Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
    StatusDot(duck.live.online, warn = warn)
    Text(duck.name, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleSmall)
    Text(if (duck.isReal) "Real" else "Simulated", style = MaterialTheme.typography.bodySmall, color = Theme.sub)
}

/** The button that helps a duck which cannot do anything now, with the same steps as the notice on every other screen. */
@Composable
internal fun DuckHelp(duck: Duck, way: DriveNotice.Way?, modifier: Modifier = Modifier) {
    val model = AppModel.shared
    val flock = LocalFlock.current
    var checking by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val id = duck.id
    fun run(job: suspend () -> String) { busy = true; model.attempt { try { job() } finally { busy = false } } }
    if (way != null) {
        val name = when (way) {
            DriveNotice.Way.enable -> if (duck.isReal) "Enable" else "Resume"
            DriveNotice.Way.takeBack -> "Take back"
            DriveNotice.Way.takeOver -> "Take over"
            DriveNotice.Way.endGame -> "End game"
            DriveNotice.Way.getUp -> "Get up"
            DriveNotice.Way.start -> "Start"
            DriveNotice.Way.openCare -> "Open Care"
        }
        SoftButton(name, modifier, enabled = !busy) {
            when (way) {
                DriveNotice.Way.enable, DriveNotice.Way.takeBack, DriveNotice.Way.takeOver -> if (duck.isReal) checking = true else run { flock.enable(ids = listOf(id)) }
                DriveNotice.Way.endGame -> run { flock.send("play", mapOf("on" to false), ids = listOf(id), to = { true }) }
                DriveNotice.Way.getUp, DriveNotice.Way.start -> run { flock.api.getUp(id, flock.peer) }
                DriveNotice.Way.openCare -> { model.show(id); model.go(Screen.care) }
            }
        }
    }
    if (checking) EnableSheet(listOf(id)) { checking = false }
}
/** What helps a duck that cannot learn now. Learning needs no controls, so enabling them is not among it. */
internal fun MoveLesson.way(duck: Duck): DriveNotice.Way? = when (this) {
    is MoveLesson.Asleep -> DriveNotice.Way.openCare
    is MoveLesson.Down -> if (duck.fallen) DriveNotice.Way.getUp else DriveNotice.Way.start
    MoveLesson.Playing -> DriveNotice.Way.endGame
    else -> null
}
