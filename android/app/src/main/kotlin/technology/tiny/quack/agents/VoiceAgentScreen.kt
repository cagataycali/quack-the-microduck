package technology.tiny.quack.agents

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.sensitiveContent
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.LocalPath
import technology.tiny.quack.app.Question
import technology.tiny.quack.app.Screen
import technology.tiny.quack.app.Section
import technology.tiny.quack.call.VoiceSession
import technology.tiny.quack.kit.DuckAudio
import technology.tiny.quack.kit.VoiceInfo
import technology.tiny.quack.kit.VoiceOption
import technology.tiny.quack.kit.audioBridge
import technology.tiny.quack.kit.current
import technology.tiny.quack.kit.hears
import technology.tiny.quack.kit.pairAudio
import technology.tiny.quack.kit.titled
import technology.tiny.quack.kit.unpairAudio
import technology.tiny.quack.kit.words
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol
import technology.tiny.quack.talk.copy
import technology.tiny.quack.talk.copySecret

/** What the person has changed and not saved yet. In memory only, because of the key. */
private class VoiceDraft {
    /** Null while everything is as the dashboard has it. */
    var provider by mutableStateOf<String?>(null)
    var voice by mutableStateOf("")
    val model = TextFieldState()
    val key = TextFieldState()
    /** A new pairing key. The dashboard shows it once. */
    var pairing by mutableStateOf<Pair<String, String>?>(null)
    fun pick(o: VoiceOption) { provider = o.id; voice = o.voice; model.setTextAndPlaceCursorAtEnd(o.model); key.clearText() }
}

/** Which voice the ducks have, and calls through a real duck's own microphone and speaker. */
@Composable
internal fun VoiceAgentScreen(agents: AgentsModel) {
    val model = AppModel.shared
    val flock = LocalFlock.current
    val path = LocalPath.current
    val draft = retain { VoiceDraft() }
    // A duck whose call or pairing waits for a yes.
    var calling by remember { mutableStateOf<DuckAudio?>(null) }
    var parting by remember { mutableStateOf<DuckAudio?>(null) }
    val isDemo = flock.api.dashboard.isDemo

    AgentsPage("Voice", agents, problem = agents.problem.ifEmpty { agents.info?.voice?.error.orEmpty() }) { all ->
        val info = all.voice
        part("call") {
            Section(footer = if (isDemo) "The demo plays an example call. Nothing is sent or billed." else if (info.ready) "Sound goes to ${info.current?.label ?: "the provider"} while a call runs, and is billed until you end it." else "Add an API key below first.") {
                row("Call from this device", sign = "waveform", onClick = { path.push(Screen.call) })
            }
        }
        part("ducks") {
            Section("A duck’s own microphone", footer = if (info.devices.any { !it.connected }) "The duck needs the dashboard’s audio bridge. The dashboard’s guide “Speech to speech on the duck” shows how to install it." else "") {
                if (info.devices.isEmpty()) item { Text("A simulated duck has no microphone. Add a real duck to talk through it.", Modifier.padding(16.dp), Theme.sub, style = MaterialTheme.typography.bodyMedium) }
                for (duck in info.devices) item {
                    DuckRow(
                        duck, info, !agents.busy, draft.pairing?.takeIf { it.first == duck.slug }?.second,
                        call = { calling = duck },
                        end = {
                            // A call that somebody else started is not in this phone's session, but anyone may hang up.
                            if (model.voice.isOn && model.voice.through == VoiceSession.Through.Duck(duck.slug)) model.voice.stop() else agents.act { flock.api.stopDuckCall(duck.slug) }
                        },
                        pair = { agents.act { val key = flock.api.pairAudio(duck.slug); draft.pairing = duck.slug to key; flock.api.agents() } },
                        unpair = { parting = duck },
                    )
                }
            }
        }
        (info.options.firstOrNull { it.id == (draft.provider ?: info.provider) } ?: info.options.firstOrNull())?.let { option -> part("setup") { Setup(info, option, draft, agents) } }
    }
    calling?.let { duck ->
        Question(
            "Call through ${duck.name}?",
            "Anyone near ${duck.name} can talk to it and ask for anything you can, also to move. ${if (isDemo) "In the demo nothing is sent or billed." else "The call is billed until it ends."} It ends when you leave Quack or lock this device.",
            "Start the call", { calling = null },
            // The shared session, so the Stop bar and the call screen know about it.
        ) { model.voice.start(VoiceSession.Through.Duck(duck.slug)); path.push(Screen.call) }
    }
    parting?.let { duck ->
        Question("Unpair ${duck.name}?", "This ends any call, and its pairing key stops working.", "Unpair", { parting = null }, danger = true) { agents.act { flock.api.unpairAudio(duck.slug).also { draft.pairing = null } } }
    }
}

@Composable
private fun DuckRow(duck: DuckAudio, info: VoiceInfo, free: Boolean, key: String?, call: () -> Unit, end: () -> Unit, pair: () -> Unit, unpair: () -> Unit) {
    val model = AppModel.shared
    val flock = LocalFlock.current
    Column(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(12.dp)) {
        Row(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Icon(symbol(if (duck.connected || duck.hears) "mic.fill" else "mic.slash"), null, tint = if (duck.hears) Theme.stop else if (duck.connected) Theme.green else Theme.sub)
            Column(Modifier.weight(1f)) {
                Text(duck.name, style = MaterialTheme.typography.titleMedium)
                Text(duck.words, color = Theme.sub, style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (duck.error.isNotEmpty()) Trouble(duck.error, Modifier)
        if (key != null && !duck.connected) KeyCard(key, duck)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (duck.active) Button(end, enabled = free) { Text("End call") }
            else if (duck.connected) Button(call, enabled = free && info.ready && flock.peer.isNotEmpty() && !model.voice.isOn) { Text("Talk through ${duck.name}") }
            if (duck.paired || key != null) OutlinedButton(unpair, enabled = free) { Text("Unpair", color = if (free) MaterialTheme.colorScheme.error else Theme.sub) }
            else OutlinedButton(pair, enabled = free) { Text("Pair") }
        }
    }
}
/** The key of a new pairing, and what to do with it on the duck's own computer. */
@Composable
private fun KeyCard(key: String, duck: DuckAudio) {
    val context = LocalContext.current
    val command = LocalFlock.current.api.audioBridge(duck.slug)
    val code = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
    Surface(Modifier.fillMaxWidth(), RoundedCornerShape(16.dp), Theme.cream, Theme.ink) {
        Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 4.dp), Arrangement.spacedBy(8.dp)) {
            Text("Its key, shown only now", style = MaterialTheme.typography.titleSmall)
            SelectionContainer(Modifier.sensitiveContent()) { Text(key, style = code) }
            Text("On ${duck.name}’s own computer, run this and paste the key when it asks:", color = Theme.sub, style = MaterialTheme.typography.bodySmall)
            SelectionContainer { Text(command, style = code) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton({ context.copySecret(key) }) { Text("Copy key") }
                TextButton({ context.copy(command) }) { Text("Copy command") }
            }
        }
    }
}

@Composable
private fun Setup(info: VoiceInfo, option: VoiceOption, draft: VoiceDraft, agents: AgentsModel) {
    val app = AppModel.shared
    val api = LocalFlock.current.api
    val mine = draft.provider != null
    val free = !agents.busy
    // Until the person changes something, the fields follow the dashboard.
    LaunchedEffect(option, mine) { if (!mine) draft.model.setTextAndPlaceCursorAtEnd(option.model) }
    fun save() {
        val model = draft.model.text.toString()
        val voice = if (mine) draft.voice else option.voice
        val new = draft.key.text.trim().toString()
        app.scope.launch {
            if (agents.change { api.set(voice = option.id, model = model, sound = voice, apiKey = new.ifEmpty { null }) }) { draft.provider = null; draft.key.clearText(); app.say("Voice saved") }
        }
    }
    Section("Setup", footer = if (option.key) "The key goes to your dashboard and never comes back to this device." else "Uses the AWS credentials on the dashboard’s computer. A Bedrock API key does not work for voice.") {
        choice("Provider", option, info.options, { it.label }, enabled = free) { draft.pick(it) }
        choice("Voice", if (mine) draft.voice else option.voice, option.voices, { it.titled }, enabled = free) { if (!mine) draft.provider = option.id; draft.voice = it }
        item {
            TextField(
                draft.model, Modifier.fillMaxWidth(), enabled = free, label = { Text("Model") }, lineLimits = TextFieldLineLimits.SingleLine, colors = clear(),
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
            )
        }
        if (option.key) item { SecretField(draft.key, if (option.hasKey) "Key saved. Paste a new one to replace it" else "${option.label} API key") }
        action("Save", "checkmark", enabled = free && (mine || draft.key.text.isNotEmpty() || draft.model.text.toString() != option.model), onClick = ::save)
    }
}
