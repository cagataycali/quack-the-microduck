package technology.tiny.quack.flock

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.kit.Shell
import technology.tiny.quack.look.BatteryLabel
import technology.tiny.quack.look.DuckBadge
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol
import technology.tiny.quack.onboarding.NextButton
import technology.tiny.quack.onboarding.OtherButton
import technology.tiny.quack.settings.Haptic

/** After adding a real duck: waits until it answers and says what to check meanwhile. */
@Composable
internal fun ColumnScope.NewDuck(id: String, name: String, hasAddress: Boolean, close: () -> Unit) {
    val flock = LocalFlock.current
    val duck by remember(flock, id) { derivedStateOf { flock.facts(id) } }
    var changing by remember { mutableStateOf(false) }
    if (changing) { ChangeConnection(id, close); return }
    val online = duck?.online == true
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
        Box {
            DuckBadge(duck?.color ?: Shell.cream, 112.dp)
            Crossfade(online, Modifier.align(Alignment.BottomEnd).background(Theme.paper, CircleShape).padding(5.dp), label = "online") { here ->
                if (here) Icon(symbol("checkmark.circle.fill"), null, Modifier.size(30.dp), tint = Theme.green) else CircularProgressIndicator(Modifier.size(26.dp).padding(2.dp), strokeWidth = 2.5.dp)
            }
        }
        Text(
            if (online) "$name is connected" else "Connecting to $name", Modifier.fillMaxWidth().semantics { heading(); liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center,
        )
        if (online) BatteryLabel(duck?.battery, style = MaterialTheme.typography.bodyLarge)
        else for (text in listOf(duck?.trouble.orEmpty(), if (hasAddress) "Check that the duck is powered on and on the same network as the dashboard." else "Open Wi-Fi in Care to finish the setup over Bluetooth."))
            if (text.isNotEmpty()) Text(text, style = MaterialTheme.typography.bodyLarge, color = Theme.sub, textAlign = TextAlign.Center)
    }
    Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 16.dp)) {
        if (!online) OtherButton("Change connection") { changing = true }
        NextButton("Done", action = close)
    }
    Haptic(HapticFeedbackType.Confirm, online) { online }
}

@Composable
private fun ColumnScope.ChangeConnection(id: String, close: () -> Unit) {
    val flock = LocalFlock.current
    val reader = remember(id) { BookReader() }
    LaunchedEffect(flock, id) { reader.read(flock) }
    val book = reader.book
    if (book != null) DuckForms(id, book, close)
    else Box(Modifier.fillMaxWidth().height(240.dp).padding(24.dp), Alignment.Center) { if (reader.error.isEmpty()) CircularProgressIndicator() else Trouble(reader.error) }
}
