package technology.tiny.quack.care

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import technology.tiny.quack.app.Chip
import technology.tiny.quack.app.Section
import technology.tiny.quack.app.SectionScope
import technology.tiny.quack.kit.CarePolicies
import technology.tiny.quack.kit.CareTopic
import technology.tiny.quack.kit.CareWords
import technology.tiny.quack.kit.JSON
import technology.tiny.quack.kit.Policy
import technology.tiny.quack.kit.json
import technology.tiny.quack.kit.words
import technology.tiny.quack.look.Theme

/** The networks on Hugging Face that fit one slot. */
@Stable
private class SlotSearch(private val care: Care, private val slot: String) {
    var found by mutableStateOf<List<Policy>?>(null); private set
    var more by mutableStateOf(false); private set
    var trouble by mutableStateOf<String?>(null); private set
    var searching by mutableStateOf(false); private set
    private var job: Job? = null

    /** A new search ends the one before, so an old answer never lies over a new one. */
    fun search(text: String, from: Int = 0) {
        job?.cancel()
        searching = true; trouble = null
        job = care.desk.flock.scope.launch {
            try {
                val page = care.desk.flock.api.searchMoves(text.trim(), slot, mode = care.calm.live.locomotion ?: "walk", skip = from)
                found = (if (from > 0) found.orEmpty() else emptyList()) + page.moves; more = page.more
            } catch (e: CancellationException) { throw e } catch (e: Exception) { trouble = e.words }
            searching = false
        }
    }
}

/** One slot: what is in it, and another network for it from Hugging Face. */
@Composable
internal fun SlotPage(care: Care, slot: CarePolicies.Slot) {
    val sure = rememberSure()
    var text by rememberSaveable { mutableStateOf("") }
    val hub = retain { SlotSearch(care, slot.id) }
    LaunchedEffect(Unit) { if (hub.found == null) hub.search(text) }
    val now = care.last("robot.policies")?.let { json -> CarePolicies.read(json).slots.firstOrNull { it.id == slot.id } } ?: slot
    val busy = care.isBusy(CareTopic.policies)

    fun ask(title: String, button: String, doing: String, params: JSON, done: String, danger: Boolean = false) {
        sure.value = Sure(title, "${care.name} moves to its home pose and then stands up again.", button, "brain", "There is room around it", danger) {
            care.run(doing, on = CareTopic.policies) { care.ask("robot.loadPolicy", params); care.look("robot.policies"); done }
        }
    }
    CarePage(care, CareTopic.policies, slot.name, pulls = false) {
        Section {
            fact("In use", if (now.isOn) now.file else "Switched off")
            if (now.isOn && now.origin.isNotEmpty()) fact("From", CareWords.spoken(now.origin))
            if (now.error.isNotEmpty()) warning(now.error)
            if (now.overridden) action("Put back the original", "arrow.uturn.left", enabled = !busy) { ask("Put back the original?", "Put it back", "Putting it back", json("slot" to slot.id), "${slot.name} is the original again") }
            if (slot.id != "walk" && now.isOn) action("Switch off", "power", danger = true, enabled = !busy) {
                ask("Switch off ${slot.name.lowercase()}?", "Switch off", "Switching off", json("slot" to slot.id, "disable" to true), "${slot.name} is off", danger = true)
            }
        }
        JobNote(care, CareTopic.policies)
        SearchField(text, "Search Hugging Face", search = { hub.search(text) }) { text = it; if (it.isEmpty()) hub.search("") }
        Section("Replace with") {
            val found = hub.found
            hub.trouble?.let { warning(it); action("Try again") { hub.search(text) } }
            if (found == null && hub.trouble == null) waiting("Searching Hugging Face…")
            if (found?.isEmpty() == true) note("No published network fits this slot" + if (text.isBlank()) "." else " and that search.")
            for (policy in found.orEmpty()) network(policy, !busy) { sure.value = care.using(policy, slot) }
            if (hub.more) action(if (hub.searching) "Searching…" else "Show more", enabled = !hub.searching) { hub.search(text, from = found?.size ?: 0) }
        }
    }
    SureSheet(sure)
}

private fun SectionScope.network(policy: Policy, able: Boolean, use: () -> Unit) = item {
    val context = LocalContext.current
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 10.dp), Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(policy.label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            if (policy.official) Chip("Official", color = Theme.mint)
        }
        if (policy.about.isNotEmpty()) Text(policy.about, style = MaterialTheme.typography.bodyMedium, color = Theme.sub, maxLines = 4, overflow = TextOverflow.Ellipsis)
        if (policy.problem.isNotEmpty()) SmallWarning(policy.problem)
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            if (policy.url.startsWith("https://")) TextButton({ context.browse(policy.url) }, Modifier.weight(1f, fill = false)) { Text(policy.author) }
            else Text(policy.author, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            RowButton("Use it", able, use)
        }
    }
}
private fun Care.using(policy: Policy, slot: CarePolicies.Slot) = Sure(
    "Use ${policy.label}?", "$name uses it by ${policy.author} for ${slot.name.lowercase()}, also after a restart. It was not rehearsed here. The duck moves to its home pose now.", "Use it",
    "brain", "I hold it, or the floor is clear",
) { run("Installing ${policy.label}", on = CareTopic.policies) { val said = desk.flock.api.use(policy, slot.id, id); look("robot.policies"); said } }
