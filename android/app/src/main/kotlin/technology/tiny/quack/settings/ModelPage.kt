package technology.tiny.quack.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.LocalPath
import technology.tiny.quack.app.Page
import technology.tiny.quack.app.RowLine
import technology.tiny.quack.app.Section
import technology.tiny.quack.app.SectionScope
import technology.tiny.quack.kit.Finder
import technology.tiny.quack.kit.ModelDraft
import technology.tiny.quack.kit.Preferences
import technology.tiny.quack.kit.Settings
import technology.tiny.quack.kit.modelNames
import technology.tiny.quack.kit.words
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

/** What a person has typed on the model page. It stays while the list of models lies over it, and is never written anywhere. */
private class ModelForm(val agent: Settings.Agent) {
    var draft by mutableStateOf(ModelDraft(agent))
    var names by mutableStateOf<List<String>>(emptyList())
    var note by mutableStateOf("")
    var error by mutableStateOf("")
    var loading by mutableStateOf(false)
    var saving by mutableStateOf(false)
    /** The new key as it is typed. It goes to the dashboard and never comes back. */
    var key by mutableStateOf("")

    fun choose(provider: String) { draft = ModelDraft(agent, provider); key = ""; forget() }
    fun forget() { names = emptyList(); note = ""; error = "" }
    fun type(text: String) {
        val draft = draft ?: return
        key = text.trim()
        if (key.isNotEmpty()) draft.key = ModelDraft.Key.New(key) else if (draft.key is ModelDraft.Key.New) draft.key = ModelDraft.Key.Keep
        forget()
    }
}

/** Which model thinks for the agents. */
@Composable
fun ModelPage(agent: Settings.Agent) {
    val model = AppModel.shared
    val api = LocalFlock.current.api
    val path = LocalPath.current
    val form = retain { ModelForm(agent) }
    val draft = form.draft

    // What another model can do is asked after a short pause in typing.
    val lookup = draft?.lookup
    LaunchedEffect(lookup) {
        if (lookup == null) return@LaunchedEffect
        delay(300)
        val found = try { api.modelOptions(lookup) } catch (e: CancellationException) { throw e } catch (_: Exception) { return@LaunchedEffect }
        if (form.draft?.lookup == lookup) form.draft?.found = found
    }
    fun load() {
        val choice = draft?.choice ?: return
        form.forget(); form.loading = true
        model.scope.launch {
            try {
                form.names = api.modelNames(choice)
                form.note = if (form.names.isEmpty()) "Connected, but no models were listed. Type a model ID." else "Connected. ${form.names.size} models available."
            } catch (e: CancellationException) { throw e } catch (e: Exception) { form.error = e.words } finally { form.loading = false }
        }
    }
    fun save() {
        val settings = model.settings ?: return
        val sent = draft ?: return
        form.saving = true; form.error = ""
        model.scope.launch {
            try {
                model.settings = api.save(Preferences(settings, sent.choice))
                form.key = ""
                model.say("The agents now use ${if (sent.isLocal) "local commands" else sent.model}"); path.back()
            } catch (e: CancellationException) { throw e } catch (e: Exception) { form.error = e.words } finally { form.saving = false }
        }
    }

    Page("Model", actions = { if (!agent.locked) SaveButton(form.saving, draft != null && draft.problem == null && draft.differs(agent), ::save) }) { room ->
        Groups(room) {
            if (agent.locked) item { Section(footer = "The local preview always uses local commands.") { row("Provider", value = "Local commands") } }
            else if (draft != null) {
                item {
                    Section(footer = if (draft.isLocal) "Runs on the dashboard's computer without an account. Try a status check, a sound or a gesture." else "") {
                        choice("Provider", draft.saved, agent.options, { it.label }, enabled = !form.loading && !form.saving) { form.choose(it.id) }
                    }
                }
                if (!draft.isLocal) {
                    if (draft.url != null || draft.saved.key.isNotEmpty() || draft.region != null) item { Section("Account", footer = draft.connectionProblem?.let { "$it." }.orEmpty()) { account(form, draft) } }
                    item {
                        Section("Model", footer = form.note) {
                            if (form.names.isEmpty()) field("Model ID", draft.model, "Load the list or type a model ID") { draft.model = it }
                            else {
                                row("Model", value = draft.model.ifEmpty { "Choose" }, onClick = { path.push("models") { ModelList(form.names, draft.model) { draft.model = it } } })
                                action("Type a model ID") { form.names = emptyList() }
                            }
                            action(if (form.loading) "Connecting…" else if (form.names.isEmpty()) "Load models" else "Load again", enabled = !form.loading && draft.connectionProblem == null, onClick = ::load)
                        }
                        if (form.loading) CircularProgressIndicator(Modifier.padding(16.dp).size(24.dp), strokeWidth = 3.dp)
                    }
                    if (draft.generation != null) item { Section("How it thinks", footer = draft.limits) { thinking(draft) } }
                    if (draft.tiers.isNotEmpty()) item {
                        Section(footer = "Fast applies to chat, Telegram, Thinker and camera analysis. OpenAI can fall back to Standard. Voice calls use their own model.") {
                            option("Processing speed", draft.tier ?: draft.generation?.tier, draft.tiers) { draft.tier = it }
                        }
                    }
                    item { Text(draft.privacy, Modifier.padding(horizontal = 16.dp), style = androidx.compose.material3.MaterialTheme.typography.bodySmall, color = Theme.sub) }
                }
                if (form.error.isNotEmpty()) item { Section { item { Trouble(form.error) } } }
            }
        }
    }
}

private fun SectionScope.account(form: ModelForm, draft: ModelDraft) {
    draft.url?.let { url -> field("Base URL", url, "https://example.com/v1", KeyboardType.Uri) { draft.url = it; form.forget() } }
    if (draft.saved.key.isNotEmpty()) {
        val hint = when {
            draft.key == ModelDraft.Key.Remove -> "Removed when you save"
            draft.hasSavedKey -> "Saved. Paste a new key to replace it"
            draft.saved.key == "optional" -> "API key (optional)"
            else -> "API key"
        }
        field("API key", form.key, hint, KeyboardType.Password, secret = true, change = form::type)
        if (draft.key == ModelDraft.Key.Remove) action("Keep the saved key") { draft.key = ModelDraft.Key.Keep }
        else if (draft.hasSavedKey && draft.key == ModelDraft.Key.Keep) action("Remove the saved key", danger = true) { draft.key = ModelDraft.Key.Remove; form.forget() }
    }
    draft.region?.let { region -> field("AWS region", region, "us-east-1") { draft.region = it; form.forget() } }
}
private fun SectionScope.thinking(draft: ModelDraft) {
    val now = draft.generation ?: return
    option("Reasoning effort", draft.effort ?: now.effort, draft.efforts) { draft.effort = it }
    if (draft.verbosities.isNotEmpty()) option("Reply detail", draft.verbosity ?: now.verbosity, draft.verbosities) { draft.verbosity = it }
}
private fun SectionScope.option(title: String, now: String?, all: List<ModelDraft.Option>, choose: (String) -> Unit) =
    choice(title, all.firstOrNull { it.id == now }, all, { it?.label.orEmpty() }) { it?.let { one -> choose(one.id) } }

/** A line to type in. What is secret shows as dots and is kept out of the keyboard's memory. */
private fun SectionScope.field(title: String, text: String, hint: String, kind: KeyboardType = KeyboardType.Ascii, secret: Boolean = false, change: (String) -> Unit) = item {
    OutlinedTextField(
        text, change, Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 12.dp), label = { Text(title) }, placeholder = { Text(hint) }, singleLine = true,
        supportingText = if (secret && text.isEmpty()) ({ Text(hint) }) else null,
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, kind),
    )
}

@Composable
private fun ModelList(names: List<String>, now: String, choose: (String) -> Unit) {
    val path = LocalPath.current
    var query by retain { mutableStateOf("") }
    val found = names.distinct().filter { query.isBlank() || Finder.score(query, it) != null }
    Page("Models", top = { SearchField(query) { query = it } }) { room ->
        val all = if (now.isNotEmpty() && now !in names && query.isBlank()) listOf(now) + found else found
        Groups(room, gap = 2.dp) {
            if (all.isEmpty()) item { Section(footer = "No model fits “$query”.") {} }
            // Some providers list hundreds, and only the rows in sight exist.
            itemsIndexed(all, key = { _, name -> name }) { i, name ->
                Surface({ choose(name); path.back() }, Modifier.fillMaxWidth(), shape = rowShape(i == 0, i == all.lastIndex), color = Theme.paper, contentColor = Theme.ink) {
                    RowLine(name, if (name in names) "" else "Not listed by the provider", modifier = Modifier.semantics { selected = name == now }) { if (name == now) Icon(symbol("checkmark"), "Chosen", tint = Theme.green) }
                }
            }
        }
    }
}
@Composable
private fun SearchField(query: String, change: (String) -> Unit) = OutlinedTextField(
    query, change, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), placeholder = { Text("Search") }, singleLine = true, shape = androidx.compose.foundation.shape.CircleShape,
    leadingIcon = { Icon(symbol("magnifyingglass"), null) }, trailingIcon = if (query.isEmpty()) null else ({ androidx.compose.material3.IconButton({ change("") }) { Icon(symbol("xmark"), "Clear") } }),
)
