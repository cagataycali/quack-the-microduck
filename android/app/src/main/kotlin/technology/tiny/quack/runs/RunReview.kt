package technology.tiny.quack.runs

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Card
import technology.tiny.quack.app.Heading
import technology.tiny.quack.kit.Run
import technology.tiny.quack.kit.RunShelf
import technology.tiny.quack.kit.words
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol
import technology.tiny.quack.moves.SoftButton
import technology.tiny.quack.settings.Haptic

/**
 * How it went, in one tap, and what to remember about it. This is what makes a run useful for training.
 *
 * @param next opens the next run of the list, to rate many in a row
 */
@Composable
internal fun RunReview(shelf: RunShelf, run: Run, saved: (Run) -> Unit, next: (() -> Unit)?) {
    val model = AppModel.shared
    val focus = LocalFocusManager.current
    var task by rememberSaveable(run.id) { mutableStateOf(run.task) }
    var note by rememberSaveable(run.id) { mutableStateOf(run.note) }
    var outcome by rememberSaveable(run.id) { mutableStateOf(run.outcome) }
    var saving by remember(run.id) { mutableStateOf(false) }
    val changed = task != run.task || note != run.note || outcome != run.outcome

    fun save(thenNext: Boolean) {
        focus.clearFocus(); saving = true
        // What was written is saved also when the page closes in the meantime.
        model.scope.launch {
            try {
                val new = shelf.api.review(run.id, task.trim(), outcome, note)
                // The next run is taken from the list before this one may leave its filter.
                shelf.put(new)
                if (thenNext && next != null) next() else { saved(new); task = new.task; note = new.note }
                model.say("Saved")
            } catch (e: CancellationException) { throw e } catch (e: Exception) { model.say(e.words, bad = true) } finally { saving = false }
        }
    }
    Haptic(HapticFeedbackType.SegmentTick, outcome)
    Card(Modifier.fillMaxWidth().animateContentSize()) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Heading("How did it go?")
            val choices = RunRating.entries.drop(1)
            if (LocalDensity.current.fontScale > 1.5f) Column(Modifier.selectableGroup(), Arrangement.spacedBy(8.dp)) { for (one in choices) Choice(one, outcome == one.name, Modifier.fillMaxWidth()) { outcome = it } }
            else Row(Modifier.selectableGroup(), Arrangement.spacedBy(8.dp)) { for (one in choices) Choice(one, outcome == one.name, Modifier.weight(1f)) { outcome = it } }
            Field("What it should do", task, "The task") { task = it }
            Field("Note", note, "What happened? What should change?") { note = it }
            val ready = !saving && !(changed && task.isBlank())
            if (changed || next != null) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (changed) SoftButton("Save", Modifier.weight(1f), enabled = ready) { save(thenNext = false) }
                if (next != null) {
                    if (changed) Button({ save(thenNext = true) }, Modifier.weight(1.4f).heightIn(min = 44.dp), ready, colors = ButtonDefaults.buttonColors(Theme.green, Theme.onGreen)) { Text("Save and next", fontWeight = FontWeight.SemiBold) }
                    else SoftButton("Next run", Modifier.weight(1f), enabled = ready, onClick = next)
                }
            }
        }
    }
}

@Composable
private fun Choice(rating: RunRating, on: Boolean, modifier: Modifier, choose: (String) -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Surface(modifier.clip(shape).selectable(on, role = Role.RadioButton) { choose(if (on) RunRating.unrated.name else rating.name) }, shape, if (on) rating.color.copy(alpha = 0.16f) else Theme.base, Theme.ink, border = if (on) BorderStroke(1.5.dp, rating.color) else null) {
        Column(Modifier.heightIn(min = 64.dp).padding(horizontal = 6.dp, vertical = 10.dp), Arrangement.spacedBy(5.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            Icon(symbol(rating.sign), null, Modifier.size(24.dp), tint = if (on) rating.color else Theme.sub)
            Text(rating.title, style = MaterialTheme.typography.labelLarge, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
        }
    }
}

@Composable
internal fun fieldColors() = TextFieldDefaults.colors(
    focusedContainerColor = Theme.base, unfocusedContainerColor = Theme.base, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
    focusedLabelColor = Theme.green, unfocusedLabelColor = Theme.sub, focusedPlaceholderColor = Theme.sub, unfocusedPlaceholderColor = Theme.sub, cursorColor = Theme.green,
)
@Composable
private fun Field(title: String, text: String, prompt: String, change: (String) -> Unit) = TextField(
    text, change, Modifier.fillMaxWidth(), label = { Text(title) }, placeholder = { Text(prompt) }, minLines = 1, maxLines = 6, shape = RoundedCornerShape(14.dp),
    keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences), colors = fieldColors(),
)
