package technology.tiny.quack.drive

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.kit.Control
import technology.tiny.quack.kit.DriveCombo
import technology.tiny.quack.kit.DrivePin
import technology.tiny.quack.kit.titled
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.monospacedDigit
import technology.tiny.quack.look.symbol

/** Chains what the duck can do into one performance: add, reorder, repeat, keep. */
@Composable
internal fun ComboTray(deck: DriveDeck) {
    val running = LocalFlock.current.calm.targets.firstNotNullOfOrNull { it.control.combo }
    var naming by rememberSaveable { mutableStateOf(false) }
    var writing by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(start = 14.dp, end = 14.dp, bottom = 10.dp), Arrangement.spacedBy(10.dp)) {
        if (running != null) return@Column Progress(running)
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            AddStep(deck) { writing = true }
            Spacer(Modifier.weight(1f))
            if (deck.combo.steps.isNotEmpty()) {
                MoreOfCombo(deck) { naming = true }
                Button({ deck.run(deck.combo.all) }, enabled = LocalFlock.current.calm.targets.any(canRun)) { Icon(symbol("play.fill"), null, Modifier.padding(end = 6.dp).size(18.dp)); Text("Play") }
            }
        }
        if (deck.combo.steps.isEmpty()) Kept(deck) else ComboSteps(deck)
    }
    if (naming) Ask("Name this combo", "It stays on this phone. You can add it to your favourites.", deck.combo.name, "Name", "Save", { naming = false }) { name ->
        deck.combo = deck.combo.copy(name = name)
        deck.shelf.save(deck.combo)
        deck.model.say("Saved")
    }
    if (writing) Ask("Write a step", "In plain words, such as “walk forward 2”, “wait 1” or the name of a place on its map.", "", "turn left 45 degrees", "Add", { writing = false }, plain = true) { deck.combo = deck.combo.add(it) }
}

@Composable
private fun AddStep(deck: DriveDeck, write: () -> Unit) {
    val groups = listOf("Moves" to deck.moves.map { it.name }, "Faces" to deck.faces, "Sounds" to deck.sounds) + DriveCombo.basics.map { it.title to it.steps }
    var open by remember { mutableStateOf(false) }
    var group by remember { mutableStateOf<String?>(null) }
    Box {
        FilledTonalButton({ group = null; open = true }) { Icon(symbol("plus"), null, Modifier.padding(end = 6.dp).size(18.dp)); Text("Add step") }
        DriveMenu(open, { open = false }) {
            val inside = groups.firstOrNull { it.first == group }
            if (inside == null) {
                for ((name, steps) in groups) DriveMenuItem(name, enabled = steps.isNotEmpty(), leads = true) { group = name }
                DriveMenuItem("Write a step", "keyboard") { open = false; write() }
            } else {
                DriveMenuItem(inside.first, "chevron.left") { group = null }
                // It stays open: a performance has more than one step.
                for (step in inside.second) DriveMenuItem(deck.stepName(step)) { deck.combo = deck.combo.add(step) }
            }
        }
    }
}
@Composable
private fun MoreOfCombo(deck: DriveDeck, name: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val times = deck.combo.times
    Box {
        FilledTonalButton({ open = true }) { Icon(symbol(if (times > 1) "repeat" else "ellipsis"), null, Modifier.padding(end = 6.dp).size(18.dp)); Text(if (times > 1) "×$times" else "More") }
        DriveMenu(open, { open = false }) {
            DriveMenuItem("Save", "square.and.arrow.down") { open = false; name() }
            DriveMenuItem("Clear", "trash", danger = true) { open = false; deck.combo = DriveCombo() }
            for (n in 1..deck.combo.mostTimes) DriveMenuItem(if (n == 1) "Once" else "$n times", chosen = n == times) { deck.combo = deck.combo.copy(times = n); open = false }
        }
    }
}

/** The combos that were kept, or what this is for. */
@Composable
private fun Kept(deck: DriveDeck) {
    val combos = deck.shelf.combos
    if (combos.isEmpty()) return DriveEmpty(DriveTray.combo.symbol, "Chain moves, faces, sounds and steps into one performance.")
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(combos, { it.id }) { combo ->
            val pin = DrivePin(DrivePin.Kind.combo, combo.name, combo.all)
            Row(Modifier.animateItem().fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                DrivePress({ deck.combo = combo }, Modifier.weight(1f), hint = "Opens it for changes", menu = { close ->
                    DrivePinItem(deck, pin, close)
                    DriveMenuItem("Delete", "trash", danger = true) { deck.shelf.remove(combo); close() }
                }) {
                    Column(Modifier.heightIn(min = 52.dp).padding(horizontal = 14.dp, vertical = 6.dp), Arrangement.Center) {
                        Text(combo.name, style = MaterialTheme.typography.labelLarge)
                        Text(combo.steps.joinToString(", ", transform = deck::stepName) + if (combo.times > 1) " ×${combo.times}" else "", style = MaterialTheme.typography.bodySmall, color = Theme.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                val can = deck.canPlay(pin)
                IconButton({ deck.run(combo.all) }, enabled = can) { Icon(symbol("play.fill"), "Play ${combo.name}", tint = if (can) Theme.green else Theme.faint) }
            }
        }
    }
}

/** Where a running combo is. */
@Composable
private fun Progress(combo: Control.Combo) {
    val list = rememberLazyListState()
    LaunchedEffect(combo.at) { list.animateScrollToItem(maxOf(0, combo.at - 1)) }
    val share by animateFloatAsState(combo.at.toFloat() / maxOf(1, combo.steps.size), label = "combo")
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        LazyColumn(Modifier.weight(1f), list) {
            itemsIndexed(combo.steps) { i, step ->
                Row(Modifier.heightIn(min = 36.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    val done = i < combo.at
                    val now = i == combo.at
                    Icon(symbol(if (done) "checkmark.circle.fill" else if (now) "play.circle.fill" else "circle"), if (done) "Done" else if (now) "Now" else null, Modifier.size(20.dp), tint = if (done || now) Theme.green else Theme.faint)
                    Text(step.titled, style = MaterialTheme.typography.bodyMedium, fontWeight = if (now) FontWeight.Bold else null, color = if (done) Theme.faint else Theme.ink)
                }
            }
        }
        LinearProgressIndicator({ share }, Modifier.fillMaxWidth(), color = Theme.green, trackColor = Theme.ink.copy(alpha = 0.12f))
    }
}

/** Asks for a few words. */
@Composable
private fun Ask(title: String, about: String, start: String, hint: String, yes: String, onDismiss: () -> Unit, plain: Boolean = false, done: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(start) }
    val field = remember { FocusRequester() }
    val finish = { if (text.isNotBlank()) { onDismiss(); done(text.trim()) } }
    LaunchedEffect(Unit) { field.requestFocus() }
    AlertDialog(
        onDismiss, containerColor = Theme.paper, title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(about, style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    text, { text = it }, Modifier.fillMaxWidth().focusRequester(field), placeholder = { Text(hint, color = Theme.faint) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(if (plain) KeyboardCapitalization.None else KeyboardCapitalization.Sentences, autoCorrectEnabled = !plain, imeAction = ImeAction.Done), keyboardActions = KeyboardActions { finish() },
                )
            }
        },
        confirmButton = { Button(finish, enabled = text.isNotBlank()) { Text(yes) } }, dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}
