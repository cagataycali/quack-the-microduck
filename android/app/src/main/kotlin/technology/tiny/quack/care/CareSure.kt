package technology.tiny.quack.care

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.Sheet
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol
import technology.tiny.quack.settings.AppPreferences

/** A question before something that cannot be taken back or that moves the duck: what will happen, in words. */
class Sure(
    val title: String, val text: String, val button: String,
    val sign: String = "exclamationmark.triangle.fill",
    /** Something the person has to do first, such as holding the duck. The button waits until they say they did. */
    val first: String? = null,
    val danger: Boolean = true,
    val act: () -> Unit,
)

/** The question of a page. It stays while the phone turns or another tab is looked at. */
@Composable
fun rememberSure(): MutableState<Sure?> = retain { mutableStateOf(null) }

/** Shows the question while there is one. */
@Composable
fun SureSheet(asked: MutableState<Sure?>) {
    val sure = asked.value ?: return
    var ready by remember(sure) { mutableStateOf(sure.first == null) }
    // It is still seen for a moment while it goes down: a second tap must not do it twice.
    var done by remember(sure) { mutableStateOf(false) }
    val hand = LocalHapticFeedback.current
    LaunchedEffect(sure) { if (AppPreferences.haptics) hand.performHapticFeedback(HapticFeedbackType.LongPress) }
    Sheet({ asked.value = null }) { close ->
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 20.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
            Icon(symbol(sure.sign), null, Modifier.size(44.dp), tint = if (sure.danger) Theme.stop else Theme.green)
            Text(sure.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Text(sure.text, style = MaterialTheme.typography.bodyLarge, color = Theme.sub, textAlign = TextAlign.Center)
            if (sure.first != null) Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(Theme.radius)).background(Theme.base).toggleable(ready, role = Role.Switch) { ready = it }.padding(16.dp),
                Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
            ) {
                Text(sure.first, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                Switch(ready, null)
            }
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
                Button(
                    { if (!done) { done = true; close { asked.value = null }; sure.act() } }, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = ready,
                    colors = if (sure.danger) ButtonDefaults.buttonColors(Theme.stop, Color.White) else ButtonDefaults.buttonColors(),
                ) { Text(sure.button, style = MaterialTheme.typography.titleMedium) }
                TextButton({ close { asked.value = null } }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Cancel", style = MaterialTheme.typography.titleMedium) }
            }
        }
    }
}
