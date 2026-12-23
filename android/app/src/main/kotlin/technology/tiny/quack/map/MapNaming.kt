package technology.tiny.quack.map

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.Sheet
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.MapLength
import technology.tiny.quack.kit.MapTrip
import technology.tiny.quack.kit.Part
import technology.tiny.quack.kit.Place
import technology.tiny.quack.kit.SharedKind
import technology.tiny.quack.kit.permit
import technology.tiny.quack.kit.spot
import technology.tiny.quack.kit.words
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.monospacedDigit
import technology.tiny.quack.look.symbol

/** Names a place, or takes its name away. Only agents can do either, so this writes to the agent and shows what it did. */
@Composable
fun NamingSheet(id: String, job: NamingJob, state: MapState, onDismiss: () -> Unit) {
    val model = AppModel.shared
    val flock = LocalFlock.current
    val scope = rememberCoroutineScope()
    val keys = LocalFocusManager.current
    val removing = job is NamingJob.Remove
    /** The preview's own command reader cannot name places, so asking it would do nothing. */
    val noModel = model.settings?.agent?.current?.id == "local"
    var name by rememberSaveable { mutableStateOf("") }
    var answer by remember { mutableStateOf("") }
    var failure by remember { mutableStateOf<String?>(null) }
    var asking by remember { mutableStateOf(false) }
    val clean = MapTrip.clean(name)
    // The map itself says whether it worked, not the agent's words.
    val done by remember(job) { derivedStateOf { (asking || answer.isNotEmpty()) && job.isDone(flock, id, name) } }

    fun ask() {
        if (asking || noModel || !removing && clean.isEmpty()) return
        val duck = flock.about.firstOrNull { it.id == id }?.name ?: "The duck"
        val words = when (job) { is NamingJob.Name -> MapTrip.name(job.spot, name, duck); is NamingJob.Remove -> MapTrip.forget(job.place, duck) }
        keys.clearFocus(); answer = ""; failure = null; asking = true
        scope.launch {
            try {
                model.sharing { flock.api.permit(SharedKind.messages) }
                var parts = emptyList<Part>()
                flock.api.ask(words, flock.peer).collect { part ->
                    parts = Part.add(part, parts)
                    answer = parts.filterIsInstance<Part.Text>().joinToString("\n") { it.text }
                }
                delay(1500)
                if (!done) failure = "The map did not change. The agent’s answer says why."
            } catch (e: CancellationException) { throw e } catch (e: Exception) { failure = e.words } finally { asking = false }
        }
    }

    Sheet(onDismiss, if (removing) "Remove the name" else "Name this place") { close ->
        LaunchedEffect(done) {
            if (!done) return@LaunchedEffect
            val place = if (removing) null else flock.places(id).firstOrNull { it.name.equals(clean, ignoreCase = true) }
            state.picked = place?.let(Picked::Place)
            model.say(if (place != null) "Named ${place.name}" else "The name is gone")
            close(onDismiss)
        }
        Column(Modifier.imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp), Arrangement.spacedBy(16.dp)) {
            when (job) {
                is NamingJob.Name -> {
                    val focus = remember { FocusRequester() }
                    OutlinedTextField(
                        name, { name = it.take(40) }, Modifier.fillMaxWidth().focusRequester(focus), textStyle = MaterialTheme.typography.titleLarge,
                        label = { Text("Name") }, placeholder = { Text("Kitchen door", style = MaterialTheme.typography.titleLarge) }, singleLine = true,
                        supportingText = { Text("Afterwards anyone can say “go to ${clean.ifEmpty { "kitchen door" }}”.") },
                        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { ask() }),
                    )
                    LaunchedEffect(Unit) { if (!noModel) focus.requestFocus() }
                    Fact("Spot", MapLength.coordinates(job.spot) + " m")
                }
                is NamingJob.Remove -> {
                    Fact(job.place.name, MapLength.coordinates(job.place.spot) + " m")
                    Text("Only the name goes away. The map stays.", style = MaterialTheme.typography.bodyMedium, color = Theme.sub)
                }
            }
            Button(::ask, Modifier.fillMaxWidth().heightIn(min = 52.dp), !asking && !noModel && (removing || clean.isNotEmpty())) {
                if (asking) CircularProgressIndicator(Modifier.size(20.dp), LocalContentColor.current, 2.5.dp) else Icon(symbol("sparkles"), null, Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(if (removing) "Ask the agent to remove it" else "Ask the agent to name it", style = MaterialTheme.typography.labelLarge)
            }
            if (answer.isNotEmpty()) Text(answer, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
            failure?.let { Trouble(it) }
            Text(
                if (noModel) "This dashboard has no agent model yet. Choose one under Flock → Settings."
                else "The dashboard lets only its agent name places, so this sends it a message. You find it in Talk, and it uses your model.",
                style = MaterialTheme.typography.bodySmall, color = Theme.sub,
            )
        }
    }
}
private fun Flock.places(id: String): List<Place> = duck(id)?.live?.map?.places ?: emptyList()
private fun NamingJob.isDone(flock: Flock, id: String, name: String): Boolean = when (this) {
    is NamingJob.Name -> flock.places(id).any { it.name.equals(MapTrip.clean(name), ignoreCase = true) && it.spot.distance(spot) < 0.05 }
    is NamingJob.Remove -> flock.duck(id)?.live?.map != null && flock.places(id).none { it.name == place.name }
}

/** Why something did not work, beside what it is about. */
@Composable
internal fun Trouble(text: String) = Row(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
    Icon(symbol("exclamationmark.triangle.fill"), null, Modifier.size(20.dp), tint = Theme.amber)
    Text(text, style = MaterialTheme.typography.bodyMedium, color = Theme.amberText)
}
