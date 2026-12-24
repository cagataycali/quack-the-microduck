package technology.tiny.quack.camera

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.RoundButton
import technology.tiny.quack.app.Sheet
import technology.tiny.quack.app.StopButton
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.Found
import technology.tiny.quack.kit.words
import technology.tiny.quack.map.Trouble
import technology.tiny.quack.settings.AppPreferences

/** Opens what to look for by name. Green while the duck looks for something special. */
@Composable
internal fun CameraFindButton(duck: Duck, modifier: Modifier = Modifier, open: () -> Unit) =
    RoundButton("magnifyingglass", "Look for something", modifier, on = !duck.found?.words.isNullOrEmpty(), onClick = open)

/** What to look for by name, where the dashboard can do that. */
@Composable
internal fun CameraFind(id: String, onDismiss: () -> Unit) {
    val flock = LocalFlock.current
    val looks by remember(flock, id) { derivedStateOf { flock.duck(id)?.found?.let { it.words.joinToString(", ") to it.finding } } }
    Sheet(onDismiss, "Look for") {
        Column(Modifier.weight(1f, fill = false).imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(20.dp)) {
            looks?.let { (kept, finding) -> LookFor(id, kept, finding) }
            // The sheet covers the Stop bar, and a duck may be walking.
            StopButton(Modifier.padding(bottom = 12.dp))
        }
    }
}

@Composable
private fun LookFor(id: String, kept: String, finding: String) {
    val flock = LocalFlock.current
    val keys = LocalFocusManager.current
    val scope = AppModel.shared.scope
    /** Null while nobody has changed what the dashboard looks for. */
    var typed by rememberSaveable { mutableStateOf<String?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    val changed = typed.let { it != null && it.trim() != kept }

    fun look(text: String) {
        keys.clearFocus(); failure = null
        // What it finds is worth nothing unseen.
        if (Found.words(text).isNotEmpty()) AppPreferences.cameraObjects = true
        scope.launch { try { flock.api.lookFor(Found.words(text), id); typed = null } catch (e: CancellationException) { throw e } catch (e: Exception) { failure = e.words } }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            typed ?: kept, { typed = it.take(Found.LONGEST) }, Modifier.fillMaxWidth().semantics { contentDescription = "Look for" }, placeholder = { Text("Everything, or type: sock") },
            supportingText = { Text("Put a comma between two things.") }, maxLines = 3, shape = RoundedCornerShape(16.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { look(typed ?: kept) }),
        )
        Row(Modifier.fillMaxWidth().padding(start = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Text(finding, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
            if (changed) Button({ look(typed ?: "") }) { Text("Look") } else if (kept.isNotEmpty()) TextButton({ look("") }) { Text("Clear") }
        }
        failure?.let { Trouble(it) }
    }
}
