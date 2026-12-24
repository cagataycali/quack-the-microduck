package technology.tiny.quack.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.LocalPath
import technology.tiny.quack.app.Page
import technology.tiny.quack.app.RowLine
import technology.tiny.quack.app.Screen
import technology.tiny.quack.app.Section
import technology.tiny.quack.app.TabPath
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.Preferences
import technology.tiny.quack.kit.Settings
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

/** The parts of Settings about the agents: their model, how they speak and what they may do. */
internal fun LazyListScope.agents(model: AppModel, flock: Flock, path: TabPath) {
    val settings = model.settings
    if (settings == null) {
        item {
            val away = flock.connection == Flock.Connection.lost || flock.connection == Flock.Connection.signedOut
            Section("Agent") {
                item {
                    val words = when (flock.connection) {
                        Flock.Connection.signedOut -> "This phone is no longer paired."
                        Flock.Connection.lost -> "The dashboard's settings are out of reach."
                        else -> "Loading the dashboard's settings…"
                    }
                    RowLine(words, color = Theme.sub, leading = { if (away) Icon(symbol("wifi.slash"), null, tint = Theme.sub) else CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) })
                }
                if (away) scanCode()
            }
        }
        return
    }
    item {
        val agent = settings.agent
        Section("Agent") {
            row("Model", value = name(settings), enabled = agent != null, onClick = { if (agent != null) path.push("model") { ModelPage(agent) } })
            row("Personality", settings.personality.ifEmpty { "Not set" }.lineSequence().first().take(90), enabled = !settings.isLocal, onClick = { path.push("personality") { PersonalityPage() } })
            row("Voice, Thinker, Telegram and memory", onClick = { path.push(Screen.agents) })
        }
    }
    item {
        fun change(wanted: Settings) = model.change(wanted)
        Section(
            "What agents may do",
            footer = "This is for real ducks, and only while their motion is on. Walking and moves needs gestures." +
                if (settings.isLocal) " The camera needs a model provider." else " With the camera on, frames go to the model provider by themselves.",
        ) {
            switch("Gestures and sounds", settings.agentGestures) { change(settings.copy(agentGestures = it)) }
            switch("Walking and moves", settings.agentMoves, enabled = settings.agentGestures) { change(settings.copy(agentMoves = it)) }
            switch("Look through the camera", settings.agentCamera, enabled = !settings.isLocal) { change(settings.copy(agentCamera = it)) }
            settings.agentTags?.let { on ->
                switch("Answer NFC tags", on, "Do what a tag says as soon as somebody holds it to the duck’s head, also when nobody has the app open", enabled = !settings.isLocal) { change(settings.copy(agentTags = it)) }
            }
        }
    }
}
private val Settings.isLocal: Boolean get() = agent?.let { it.locked || it.provider == "local" } ?: true
private fun name(settings: Settings): String {
    val now = settings.agent?.current ?: return "Not available"
    return if (now.model.isEmpty() || now.id == "local") now.label else now.model
}
/** Switches at once and goes back when the dashboard refuses. */
private fun AppModel.change(wanted: Settings) {
    val before = settings ?: return
    val api = flock?.api ?: return
    settings = wanted
    attempt(quiet = true) {
        try { settings = api.save(Preferences(wanted)) } catch (e: Exception) { settings = before; throw e }
        ""
    }
}

/** How the ducks speak. */
@Composable
fun PersonalityPage() {
    val model = AppModel.shared
    val flock = LocalFlock.current
    val path = LocalPath.current
    var text by retain { mutableStateOf(model.settings?.personality.orEmpty()) }
    var busy by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    fun save() {
        val wanted = model.settings?.copy(personality = text) ?: return
        busy = true
        model.attempt {
            try { model.settings = flock.api.save(Preferences(wanted)) } finally { busy = false }
            path.back()
            "Saved"
        }
    }
    LaunchedEffect(Unit) { if (text.isEmpty()) focus.requestFocus() }
    Page("Personality", actions = { SaveButton(busy, text != model.settings?.personality && model.settings != null, ::save) }) { room ->
        Groups(room) {
            item {
                OutlinedTextField(
                    text, { text = it }, Modifier.fillMaxWidth().focusRequester(focus), placeholder = { Text("How should your ducks speak?") }, minLines = 5, maxLines = 14,
                    shape = MaterialTheme.shapes.large, keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences), label = { Text("Personality") },
                )
                Text(
                    "Every agent reads this: chat, voice, Telegram and the Thinker. For example: “Short and cheerful. Call me captain.”",
                    Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall, color = Theme.sub,
                )
            }
        }
    }
}

/** The one button in the bar of a page that saves. */
@Composable
internal fun SaveButton(busy: Boolean, enabled: Boolean, save: () -> Unit) {
    if (busy) CircularProgressIndicator(Modifier.padding(end = 20.dp).size(24.dp), strokeWidth = 3.dp)
    else TextButton(save, Modifier.padding(end = 4.dp), enabled) { Text("Save", style = MaterialTheme.typography.titleMedium) }
}
