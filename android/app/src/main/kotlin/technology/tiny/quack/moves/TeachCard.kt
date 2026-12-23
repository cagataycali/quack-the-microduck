package technology.tiny.quack.moves

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.Question
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.MoveLesson
import technology.tiny.quack.kit.MoveTrainer
import technology.tiny.quack.kit.Outcome
import technology.tiny.quack.kit.source
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol
import technology.tiny.quack.settings.Haptic

private fun names(ducks: List<Duck>): String = if (ducks.size > 3) "${ducks.size} ducks" else ducks.map { it.name }.listed()

/** Chooses ducks and teaches them the move, with every reason why one of them cannot learn now. */
@Composable
internal fun TeachCard(trainer: MoveTrainer) {
    val flock = LocalFlock.current
    // Null until the person touched it: then the ducks chosen elsewhere are meant.
    var picked by remember { mutableStateOf<Set<String>?>(null) }
    val ducks by remember(flock) { derivedStateOf { flock.calm.ducks } }
    val meant by remember(flock, trainer) { derivedStateOf { picked ?: flock.calm.targets.filter { trainer.known(it.about) == null }.map { it.id }.toSet() } }
    val chosen = ducks.filter { it.id in meant }
    val able = chosen.filter { MoveLesson(it) == MoveLesson.Ready }
    val fell = trainer.practice?.ok == false
    val phase = trainer.phase
    val real = if (phase is MoveTrainer.Phase.Asking) phase.ducks.mapNotNull(flock::duck).filter { it.isReal } else able.filter { it.isReal }

    Haptic(HapticFeedbackType.Confirm, trainer.results) { trainer.results.isNotEmpty() && trainer.results.all { it.ok } }
    Haptic(HapticFeedbackType.Reject, trainer.results) { trainer.results.any { !it.ok } }
    MoveCard("Teach it") {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (duck in ducks) PupilRow(duck, trainer, duck.id in meant) { on -> picked = if (on) meant + duck.id else meant - duck.id }
        }
        if (fell) MoveNote(
            if (real.isEmpty()) "It fell over. A simulated duck can learn it all the same; do not expect it to work on a real one."
            else "It fell over. Teaching it to a real duck needs one more yes.",
        )
        when {
            phase is MoveTrainer.Phase.Teaching -> {
                val pupils = phase.ducks.mapNotNull(flock.calm::duck)
                Waiting(
                    "Teaching ${names(pupils)}",
                    if (pupils.any { it.isReal }) "A real duck fetches the move and starts its walking again. That can take minutes. Keep it standing on the floor; you can leave this page." else "This takes a moment.",
                    phase.since,
                )
            }
            phase is MoveTrainer.Phase.Checking -> Waiting("Looking whether ${names(phase.ducks.mapNotNull(flock.calm::duck))} learned it", "The connection broke while it was learning.", phase.since)
            phase is MoveTrainer.Phase.Rehearsing && trainer.practice == null -> Text("The rehearsal comes first.", style = MaterialTheme.typography.bodyMedium, color = Theme.sub)
            else -> {
                trainer.trouble?.let { MoveNote(it) }
                if (trainer.results.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { for (one in trainer.results) ResultRow(one) }
                // Everybody has just learned it: nothing is left to press.
                if (chosen.isNotEmpty() || trainer.results.isEmpty()) {
                    val who = able.ifEmpty { chosen }
                    val action = if (who.isEmpty()) "Choose a duck" else if (fell && real.isNotEmpty()) "Teach ${names(who)} anyway…" else "Teach ${names(who)}"
                    Button(
                        { begin(trainer); trainer.teach(able.map { it.id }) }, Modifier.fillMaxWidth().heightIn(min = 48.dp), able.isNotEmpty() && !trainer.busy,
                        colors = ButtonDefaults.buttonColors(Theme.green, Theme.onGreen, Theme.base, Theme.sub),
                    ) { Text(action, fontWeight = FontWeight.SemiBold) }
                }
                hint(trainer, chosen, able)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Theme.sub) }
            }
        }
    }
    if (phase is MoveTrainer.Phase.Asking) Question(
        "${trainer.policy.label} fell over in the rehearsal", "A fall can break a real duck. It will ask again every time before it runs this move.",
        "Put it on ${names(real)} anyway", { trainer.cancel() }, danger = true,
    ) { begin(trainer); trainer.teachAnyway(phase.ducks) }
}
private fun hint(trainer: MoveTrainer, chosen: List<Duck>, able: List<Duck>): String? {
    val left = chosen.filter { MoveLesson(it) != MoveLesson.Ready }
    if (left.isNotEmpty() && able.isNotEmpty()) return "${names(left)} cannot learn now and is left out."
    if (able.isEmpty() || trainer.practice != null) return null
    return "It rehearses in the simulator first. If it falls there, a real duck does not learn it without asking you."
}
/** Teaching can outlast this page and even the app's time on the screen. */
private fun begin(trainer: MoveTrainer) {
    val model = AppModel.shared
    // Two lessons can go on at once, so each has its own.
    val lesson = "teaching " + trainer.policy.source
    model.awake += lesson
    trainer.onDone = {
        model.awake -= lesson
        val (good, bad) = trainer.results.partition { it.ok }.let { (a, b) -> a.map { it.name } to b.map { it.name } }
        if (good.isNotEmpty()) model.say("${good.listed()} learned ${trainer.policy.label}")
        else if (bad.isNotEmpty()) model.say("${bad.listed()} did not learn ${trainer.policy.label}", bad = true)
    }
}

/** A lesson that goes on while its page is closed. */
@Composable
internal fun LessonNotice(trainer: MoveTrainer, open: () -> Unit) {
    val since = when (val phase = trainer.phase) { is MoveTrainer.Phase.Teaching -> phase.since; is MoveTrainer.Phase.Checking -> phase.since; else -> return }
    Surface(open, Modifier.fillMaxWidth(), shape = RoundedCornerShape(Theme.radius), color = Theme.mint, contentColor = Theme.ink) {
        Waiting("Teaching ${trainer.policy.label}", "It goes on while you look around.", since, Modifier.padding(16.dp))
    }
}

@Composable
private fun PupilRow(duck: Duck, trainer: MoveTrainer, on: Boolean, change: (Boolean) -> Unit) {
    val lesson = MoveLesson(duck)
    val knows = trainer.known(duck.about) != null
    val free = !trainer.busy
    Column {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).toggleable(on, enabled = free, role = Role.Checkbox, onValueChange = change).alpha(if (free) 1f else 0.5f).heightIn(min = 52.dp).padding(vertical = 6.dp),
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            Checkbox(on, null, enabled = free, colors = CheckboxDefaults.colors(Theme.green, Theme.sub, Theme.onGreen))
            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                DuckLine(duck, warn = lesson != MoveLesson.Ready)
                val line = lesson.reason ?: if (knows) "Knows it already" else if (trainer.outdated(duck.about)) "Knows an earlier version" else null
                if (line != null) Text(line, style = MaterialTheme.typography.bodyMedium, color = if (lesson == MoveLesson.Ready) Theme.sub else Theme.amberText)
            }
        }
        if (on) DuckHelp(duck, lesson.way(duck), Modifier.padding(start = 36.dp, bottom = 6.dp))
    }
}

@Composable
private fun ResultRow(outcome: Outcome) = Row(Modifier.semantics(mergeDescendants = true) { stateDescription = if (outcome.ok) "Learned" else "Not learned" }, Arrangement.spacedBy(12.dp)) {
    Icon(symbol(if (outcome.ok) "checkmark.circle.fill" else "exclamationmark.triangle.fill"), null, Modifier.size(22.dp), tint = if (outcome.ok) Theme.green else Theme.amberText)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(outcome.name, style = MaterialTheme.typography.titleSmall)
        Text(if (outcome.ok) "Learned it" else outcome.text, style = MaterialTheme.typography.bodyMedium, color = Theme.sub)
    }
}
