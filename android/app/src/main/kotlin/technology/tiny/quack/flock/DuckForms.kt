package technology.tiny.quack.flock

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Args
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.Question
import technology.tiny.quack.app.Section
import technology.tiny.quack.kit.DuckBook
import technology.tiny.quack.kit.DuckForm
import technology.tiny.quack.kit.DuckRecord
import technology.tiny.quack.kit.Mode
import technology.tiny.quack.kit.SetupCode
import technology.tiny.quack.kit.Shell
import technology.tiny.quack.kit.addDuck
import technology.tiny.quack.kit.change
import technology.tiny.quack.kit.problem
import technology.tiny.quack.kit.suggested
import technology.tiny.quack.kit.words
import technology.tiny.quack.look.DuckBadge
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.color
import technology.tiny.quack.look.title
import technology.tiny.quack.settings.Haptic

/**
 * The form of one duck: name, colour and, for a real one, how the dashboard reaches it. The inside of a [technology.tiny.quack.app.Sheet].
 *
 * @param id the duck that is changed, or null for a new real one
 */
@Composable
internal fun ColumnScope.DuckForms(id: String?, book: DuckBook, close: () -> Unit) {
    val model = AppModel.shared
    val flock = LocalFlock.current
    val hand = LocalFocusManager.current
    val old = book.ducks.firstOrNull { it.id == id }
    val before = old?.let { DuckForm(it) }
    // Not saved for later on purpose: it holds the setup code, which must not lie around.
    var form by remember { mutableStateOf(before ?: DuckForm.suggested(book.ducks).copy(name = "", mode = Mode.robot)) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var removing by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(id == null && Args.bool("setupScan")) }
    var added by remember { mutableStateOf<String?>(null) }
    added?.let { NewDuck(it, form.name, form.host.isNotEmpty(), close); return }
    val problem = form.problem(book, id)

    /** In the app's own scope: closing the sheet must not leave it half done. */
    fun run(job: suspend () -> Unit) {
        hand.clearFocus(); busy = true; error = ""
        model.scope.launch { try { job() } catch (e: CancellationException) { throw e } catch (e: Exception) { error = e.words } finally { busy = false } }
    }
    fun save() = run {
        val sent = form.copy(setup = if (form.mode == Mode.robot) SetupCode.find(form.setup).orEmpty() else "")
        if (id != null) { flock.api.change(id, sent); model.say("Saved ${form.name}"); close() }
        else { val new = flock.api.addDuck(sent); form = form.copy(setup = ""); added = new }
    }

    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), Arrangement.spacedBy(20.dp)) {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
            DuckBadge(form.color, 92.dp)
            ShellPicker(form.color) { form = form.copy(color = it) }
        }
        Field("Name", form.name, "What you call it", "People and agents call it by this name.", KeyboardOptions(KeyboardCapitalization.Words, imeAction = ImeAction.Done)) { form = form.copy(name = it.take(32)) }
        when {
            old != null && old.locked -> Locked(old)
            model.settings?.preview == true -> Section(color = Theme.base) { row("Simulated", value = "Local preview") }
            else -> {
                if (id != null) Section(color = Theme.base) { choice("Kind", form.mode, listOf(Mode.robot, Mode.sim), { if (it == Mode.robot) "Real MicroDuck" else "Simulated" }) { form = form.copy(mode = it) } }
                if (form.mode == Mode.robot) {
                    Field(
                        "Address on your network", form.host, "duck-2.local or its IP address", if (book.bluetooth) "Leave it empty to set the duck up over Bluetooth. Then open Wi-Fi in Care." else "",
                        KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                    ) { form = form.copy(host = it.trim()) }
                    Field(
                        "Setup code", form.setup, if (old?.hasSetup == true) "Saved. Paste a new code to replace it" else "md1:…",
                        "The code stays on the dashboard and is never shown again." + problem?.let { "\n$it.".replace("..", ".") }.orEmpty(),
                        KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Done), secret = true,
                    ) { form = form.copy(setup = it) }
                    Section(color = Theme.base) { action("Scan the code on its card", "qrcode.viewfinder") { hand.clearFocus(); scanning = true } }
                    Section(color = Theme.base, footer = "Switch it off for a duck you only watch. Even when on, it moves only after you enable its controls.") {
                        switch("Allow movement", form.allowMotion) { form = form.copy(allowMotion = it) }
                    }
                }
            }
        }
        if (old != null && !old.locked) {
            val last = book.ducks.size < 2
            Section(color = Theme.base, footer = if (last) "Add another duck before you remove this one." else "") { action("Remove ${old.name}", "trash", danger = true, enabled = !busy && !last) { removing = true } }
        }
        if (error.isNotEmpty()) Trouble(error)
    }
    Button(::save, Modifier.fillMaxWidth().imePadding().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 16.dp).heightIn(min = 56.dp), !busy && problem == null && form != before) {
        if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp) else Text(if (id == null) "Add" else "Save", style = MaterialTheme.typography.titleMedium)
    }
    if (scanning) SetupScanner({ scanning = false }) { code -> form = form.copy(setup = code); scanning = false; model.say("Setup code filled in") }
    if (removing && old != null) Question("Remove ${old.name}?", "Its recordings and learned moves go too. This cannot be undone.", "Remove", { removing = false }, danger = true) {
        run {
            flock.api.remove(old.id)
            if (flock.open == old.id) model.show(null)
            model.say("${old.name} left the flock"); close()
        }
    }
}

@Composable
private fun Field(title: String, text: String, hint: String, footer: String, keys: KeyboardOptions, secret: Boolean = false, type: (String) -> Unit) = OutlinedTextField(
    text, type, Modifier.fillMaxWidth(), label = { Text(title) }, placeholder = { Text(hint) }, supportingText = if (footer.isEmpty()) null else ({ Text(footer) }), singleLine = true,
    keyboardOptions = keys, visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None, shape = RoundedCornerShape(16.dp),
)

@Composable
private fun Locked(duck: DuckRecord) = Section("Connection", color = Theme.base, footer = "This duck's connection is set in the server's environment, so it can only be changed or removed there.") {
    row("Kind", value = if (duck.mode == Mode.robot) "Real MicroDuck" else "Simulated")
    if (duck.host.isNotEmpty()) row("Address", value = duck.host)
    if (duck.robotID.isNotEmpty()) row("Robot", value = duck.robotID)
    row("Movement", value = if (duck.allowMotion) "Allowed" else "Only watching")
}

/** The four shells a duck can wear. */
@Composable
private fun ShellPicker(color: Shell, choose: (Shell) -> Unit) {
    FlowRow(Modifier.selectableGroup().semantics { contentDescription = "Shell colour" }, Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
        for (shell in Shell.entries) {
            val on = shell == color
            Column(Modifier.clip(RoundedCornerShape(16.dp)).selectable(on, role = Role.RadioButton) { choose(shell) }.widthIn(min = 72.dp).padding(6.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
                Box(Modifier.border(2.5.dp, if (on) Theme.green else Color.Transparent, CircleShape).padding(5.dp).size(40.dp).background(shell.color, CircleShape).border(1.dp, Theme.line, CircleShape))
                Text(shell.title, style = MaterialTheme.typography.labelMedium, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, color = if (on) Theme.ink else Theme.sub)
            }
        }
    }
    Haptic(HapticFeedbackType.SegmentTick, color)
}
