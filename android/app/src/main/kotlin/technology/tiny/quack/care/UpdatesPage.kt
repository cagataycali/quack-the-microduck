package technology.tiny.quack.care

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import java.time.Instant
import technology.tiny.quack.app.LocalPath
import technology.tiny.quack.app.Section
import technology.tiny.quack.app.SectionScope
import technology.tiny.quack.kit.CareAttempt
import technology.tiny.quack.kit.CareOffer
import technology.tiny.quack.kit.CareProgram
import technology.tiny.quack.kit.CareProgress
import technology.tiny.quack.kit.CareRelease
import technology.tiny.quack.kit.CareTopic
import technology.tiny.quack.kit.CareWords
import technology.tiny.quack.kit.Sense
import technology.tiny.quack.kit.change
import technology.tiny.quack.kit.json
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol
import technology.tiny.quack.talk.ago

/** The robot's own programs: look for a new version, install it, or go back. */
@Composable
fun UpdatesPage(care: Care) {
    val path = LocalPath.current
    val sure = rememberSure()
    Watching(care, "care updates", Sense.updates)
    CarePage(care, CareTopic.updates) {
        val trouble by remember(care) { derivedStateOf { care.duck.live.updates?.get("error")?.string.orEmpty() } }
        if (trouble.isNotEmpty()) Section { warning(trouble) }
        JobNote(care, CareTopic.updates)
        Reading(care, "update.status", every = 8) { json ->
            val programs = CareProgram.list(json)
            if (programs.isEmpty()) Section { note("It lists no programs that can be updated.") }
            for (program in programs) ProgramSection(care, program) { sure.value = it }
        }
        Reading(care, "update.log", every = 30) { json ->
            val past = CareAttempt.list(json)
            Section("Earlier updates") {
                if (past.isEmpty()) note("Nothing yet.")
                for (a in past) row(
                    "${a.from.ifEmpty { "new" }} → ${a.to.ifEmpty { "unknown" }}", listOf(a.result, CareWords.day(a.date), a.reason).filter { it.isNotEmpty() }.joinToString(" · "),
                    onClick = if (a.run == null) null else ({ path.push("update ${a.run}") { AttemptPage(care, a) } }),
                    leading = { Icon(symbol(if (a.worked) "checkmark.circle.fill" else "exclamationmark.triangle.fill"), null, tint = if (a.worked) Theme.green else Theme.amber) },
                )
            }
        }
    }
    SureSheet(sure)
}
/** Asks the dashboard for a stream of readings while a page is open. */
@Composable
internal fun Watching(care: Care, place: String, sense: Sense?) = DisposableEffect(care, place, sense) {
    care.desk.flock.watch(place, sense)
    onDispose { care.desk.flock.watch(place, null) }
}

/** How far a change is. Also stands on the first page while it goes on. */
@Composable
fun UpdateBar(care: Care, program: String, modifier: Modifier = Modifier) {
    val now by remember(care, program) { derivedStateOf { CareProgress.of(program, care.duck.live.updates) } }
    now?.let { ProgressLine(CareWords.spoken(it.phase), it.percent, it.detail, modifier) }
}

@Composable
private fun ProgramSection(care: Care, program: CareProgram, sure: (Sure) -> Unit) {
    val part = remember(program.id) { json("component" to program.id) }
    val offer = care.last("update.check", part)?.let(CareOffer::read)
    val releases = care.last("update.listInstalled", part)?.let(CareRelease::list).orEmpty()
    val busy = care.isBusy(CareTopic.updates) || program.isBusy
    val open = rememberSaveable(program.id) { mutableStateOf(false) }
    LaunchedEffect(open.value) { if (open.value) care.look("update.listInstalled", part) }

    fun ask(title: String, button: String, doing: String, call: String, version: String?) = sure(Sure(
        title, "${care.name} may go limp, and it is away for a while when its programs restart. Leave it switched on until this ends. You can leave this page.", button,
        "arrow.down.circle.fill", first = "It rests, or I hold it", danger = false,
    ) {
        care.run(doing, on = CareTopic.updates) {
            val said = care.desk.change(care.id, program.id, call, version)
            // What it offered is what it runs now, so ask anew.
            care.look("update.check", part)
            said
        }
    })
    val footer = listOfNotNull(
        // The robot's clock may be ahead of the phone's.
        program.checked?.let { "Looked for updates ${ago(minOf(it, Instant.now()))}." },
        care.near.takeIf { it.isNotEmpty() && (offer?.state == CareOffer.State.ready || releases.isNotEmpty()) },
    ).joinToString("\n")
    Section(program.name, footer = footer) {
        fact("Installed", program.installed ?: "Not installed")
        program.pinned?.let { fact("Held at", it) }
        if (busy) item { UpdateBar(care, program.id, Modifier.padding(rowRoom)) }
        if (program.healthy == false) warning(program.reason.ifEmpty { "It is not healthy." })
        when (offer?.state) {
            null -> {}
            CareOffer.State.newest -> note("This is the newest version", "checkmark.circle.fill", Tone.good)
            CareOffer.State.unfit -> warning("${offer.version} does not fit this robot. ${offer.reason}")
            CareOffer.State.ready -> offered(
                offer, !busy && care.isNear, { ask("Update to ${offer.version}?", "Update", "Updating to ${offer.version}", "update.apply", offer.version) },
            ) { care.run("Checking ${offer.version}", on = CareTopic.updates) { care.desk.change(care.id, program.id, "update.apply", offer.version, onlyCheck = true) } }
        }
        action("Check for updates", "arrow.clockwise", enabled = !busy) {
            care.run("Checking", on = CareTopic.updates) { if (CareOffer.read(care.ask("update.check", part)).state == CareOffer.State.newest) "${program.name} is the newest" else "" }
        }
        fold("Versions on the robot", open) {
            if (releases.isEmpty()) Text(if (busy) "Asking…" else "None are listed.", style = MaterialTheme.typography.bodyLarge, color = Theme.sub)
            for (release in releases) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                    Text(release.id, style = MaterialTheme.typography.bodyLarge)
                    val said = listOfNotNull(if (release.active) "In use" else null, if (release.fallback) "Fallback" else null).joinToString(" · ")
                    if (said.isNotEmpty()) Text(said, style = MaterialTheme.typography.bodyMedium, color = Theme.sub)
                }
                if (!release.active) RowButton("Use", !busy && care.isNear) { ask("Use ${release.id}?", "Use it", "Changing to ${release.id}", "update.select", release.id) }
            }
            if (releases.size > 1) TextButton({ ask("Go back one version?", "Go back", "Going back", "update.rollback", null) }, enabled = !busy && care.isNear) { Text("Go back one version") }
        }
    }
}
private fun SectionScope.offered(offer: CareOffer, able: Boolean, update: () -> Unit, check: () -> Unit) = item {
    Column(Modifier.padding(16.dp), Arrangement.spacedBy(10.dp)) {
        Text("${offer.version} is ready${if (offer.needed) " and needed" else ""}", style = MaterialTheme.typography.titleMedium)
        if (offer.notes.isNotEmpty()) Text(offer.notes, style = MaterialTheme.typography.bodyMedium, color = Theme.sub)
        Button(update, Modifier.fillMaxWidth().heightIn(min = 48.dp), able) { Text("Update", style = MaterialTheme.typography.titleMedium) }
        TextButton(check, Modifier.fillMaxWidth(), able) { Text("Only check that it fits") }
    }
}

/** Everything that happened in one update, line by line. */
@Composable
private fun AttemptPage(care: Care, attempt: CareAttempt) = CarePage(care, CareTopic.updates, "Update") {
    Section {
        fact("From", attempt.from.ifEmpty { "New" }); fact("To", attempt.to.ifEmpty { "Unknown" })
        fact("Ended", attempt.result); fact("When", CareWords.day(attempt.date, long = true))
        if (attempt.reason.isNotEmpty()) note(attempt.reason)
    }
    if (attempt.run != null) Reading(care, "update.show", remember { json("run" to attempt.run) }) { json ->
        val steps = remember(json) { CareAttempt.transcript(json) }
        Section("Step by step") { item { SelectionContainer { Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) { for (step in steps) Text(step, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) } } } }
    }
}
