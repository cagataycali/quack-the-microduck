package technology.tiny.quack.agents

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.text.Normalizer
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.Section
import technology.tiny.quack.kit.Note
import technology.tiny.quack.kit.instant
import technology.tiny.quack.kit.shortTime
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol
import technology.tiny.quack.talk.Choice
import technology.tiny.quack.talk.copy

/** The notes every agent reads. Said with "remember that…" anywhere, or written here. */
@Composable
internal fun MemoryScreen(agents: AgentsModel) {
    val api = LocalFlock.current.api
    val focus = LocalFocusManager.current
    val draft = rememberTextFieldState()
    val search = rememberTextFieldState()
    val isBlank by remember { derivedStateOf { draft.text.isBlank() } }
    fun add() {
        val new = draft.text.toString()
        AppModel.shared.scope.launch { if (agents.change { api.remember(new) }) { draft.clearText(); focus.clearFocus() } }
    }
    AgentsPage("Memory", agents) { info ->
        val full = info.notes.size >= info.maxNotes
        val wanted = search.text.toString().trim()
        val notes = info.notes.asReversed().filter { wanted.isEmpty() || it.text.plain.contains(wanted.plain) }
        part("new") {
            Section(footer = if (full) "Memory is full. Delete a note first." else "Chat, voice, Telegram and the Thinker share these. You can also say “remember that…” to any of them.") {
                item {
                    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                        Field(draft, "Something to remember", Modifier.weight(1f), lines = 5)
                        Button(::add, enabled = !agents.busy && !full && !isBlank) { Text("Add") }
                    }
                }
            }
        }
        if (info.notes.isEmpty()) part("none") { Nothing("Nothing remembered yet", "brain.head.profile") } else {
            part("search") { Section { item { Field(search, "Search notes", Modifier.fillMaxWidth(), sign = "magnifyingglass", clears = true) } } }
            if (notes.isEmpty()) part("nothing") { Nothing("Nothing found for “$wanted”", "magnifyingglass") }
            else part("notes") { Section(if (wanted.isEmpty()) "${info.notes.size} of ${info.maxNotes}" else "${notes.size} found") { for (note in notes) item { NoteRow(note, !agents.busy) { agents.act { api.forget(note = note.id) } } } } }
        }
    }
}
/** Small letters without accents, the way people search. */
private val String.plain: String get() = Normalizer.normalize(lowercase(), Normalizer.Form.NFD).filter { it.category != CharCategory.NON_SPACING_MARK }

@Composable
private fun NoteRow(note: Note, free: Boolean, forget: () -> Unit) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
            SelectionContainer { Text(note.text, style = MaterialTheme.typography.bodyLarge) }
            Text(whenSaid(instant(note.ts)), color = Theme.sub, style = MaterialTheme.typography.labelMedium)
        }
        IconButton({ open = true }) {
            Icon(symbol("ellipsis"), "Copy or forget", tint = Theme.sub)
            DropdownMenu(open, { open = false }, shape = RoundedCornerShape(16.dp), containerColor = Theme.paper) {
                Choice("Copy", "doc.on.doc") { open = false; context.copy(note.text) }
                Choice("Forget", "trash", danger = true) { open = false; if (free) forget() }
            }
        }
    }
}
private fun whenSaid(at: Instant): String = at.atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMMM")) + ", " + shortTime(at)

/** A field on a row of its own, without a line of its own. */
@Composable
internal fun Field(state: TextFieldState, prompt: String, modifier: Modifier, lines: Int = 1, sign: String? = null, clears: Boolean = false) = TextField(
    state, modifier, placeholder = { Text(prompt, color = Theme.sub) }, leadingIcon = sign?.let { { Icon(symbol(it), null, tint = Theme.sub) } },
    trailingIcon = if (clears && state.text.isNotEmpty()) ({ IconButton({ state.clearText() }) { Icon(symbol("xmark"), "Clear", tint = Theme.sub) } }) else null,
    lineLimits = if (lines == 1) TextFieldLineLimits.SingleLine else TextFieldLineLimits.MultiLine(1, lines),
    keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = if (lines == 1) ImeAction.Search else ImeAction.Default), colors = clear(),
)
@Composable
internal fun clear() = TextFieldDefaults.colors(
    focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, disabledContainerColor = Color.Transparent,
    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent,
)

@Composable
private fun Nothing(text: String, sign: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 40.dp, horizontal = 24.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
        Icon(symbol(sign), null, Modifier.size(44.dp), tint = Theme.sub)
        Text(text, Modifier.semantics { heading() }, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
    }
}
