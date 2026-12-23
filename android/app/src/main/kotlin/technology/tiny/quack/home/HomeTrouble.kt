package technology.tiny.quack.home

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.Question
import technology.tiny.quack.app.Screen
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.look.PixelDuck
import technology.tiny.quack.look.Theme
import technology.tiny.quack.onboarding.NextButton
import technology.tiny.quack.onboarding.OtherButton

private enum class Wait { looking, unreachable, empty }

/** Nothing to show yet: still looking, no way to the dashboard, or no duck there. */
@Composable
internal fun HomeWaiting(room: PaddingValues) {
    val model = AppModel.shared
    val flock = LocalFlock.current
    val open = flock.connection == Flock.Connection.open
    var late by remember { mutableStateOf(false) }
    var leaves by remember { mutableStateOf(false) }
    var turn by remember { mutableStateOf(0) }
    LaunchedEffect(open, turn) { late = false; delay(if (open) 1500 else 5000); late = true }
    Crossfade(if (!late) Wait.looking else if (open) Wait.empty else Wait.unreachable, label = "waiting") { wait ->
        Middle(room) {
            when (wait) {
                Wait.looking -> {
                    PixelDuck(Modifier.width(150.dp), animated = true)
                    Words("Looking for your ducks")
                    CircularProgressIndicator()
                }
                Wait.unreachable -> {
                    PixelDuck(Modifier.width(150.dp).alpha(0.4f))
                    Words("Your dashboard does not answer", "Quack keeps trying to reach ${model.dashboard?.url?.host ?: "your dashboard"}. Check that this phone is online and that the dashboard runs.")
                    NextButton("Try now") { turn += 1; flock.stop(); flock.start() }
                    OtherButton("Scan the dashboard's code again") { model.go(Screen.pair) }
                    OtherButton("Forget this dashboard") { leaves = true }
                }
                Wait.empty -> {
                    PixelDuck(Modifier.width(150.dp), animated = true)
                    Words("No duck yet", "Add a simulated duck to try everything, or set up a real one.")
                    NextButton("Add a duck", icon = "plus") { model.go(Screen.flock) }
                }
            }
        }
    }
    if (leaves) Question("Forget this dashboard?", "This phone forgets its key. You need a new code from the dashboard to come back.", "Forget it", { leaves = false }, danger = true) { model.disconnect() }
}

/** The owner removed this phone, or the dashboard was set up again. */
@Composable
internal fun HomeUnpaired(room: PaddingValues) {
    val model = AppModel.shared
    var leaves by remember { mutableStateOf(false) }
    Middle(room) {
        PixelDuck(Modifier.width(150.dp))
        Words(
            "No longer paired",
            "The dashboard does not know this phone any more. Someone removed it, or the dashboard was set up again. You find its code on the dashboard under Settings, Phones.",
        )
        NextButton("Scan the dashboard's code", icon = "qrcode.viewfinder") { model.go(Screen.pair) }
        OtherButton("Forget this dashboard") { leaves = true }
    }
    if (leaves) Question("Forget this dashboard?", "This phone forgets its key. You need a new code from the dashboard to come back.", "Forget it", { leaves = false }, danger = true) { model.disconnect() }
}

/** In the middle when it fits, and it scrolls when the words are big. */
@Composable
private fun Middle(room: PaddingValues, content: @Composable ColumnScope.() -> Unit) = Box(Modifier.fillMaxSize().padding(room), Alignment.Center) {
    Column(Modifier.verticalScroll(rememberScrollState()).widthIn(max = 420.dp).padding(28.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally, content)
}
@Composable
private fun Words(title: String, text: String = "") {
    Spacer(Modifier.height(4.dp))
    Text(title, Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.headlineSmall, color = Theme.ink, textAlign = TextAlign.Center)
    if (text.isNotEmpty()) Text(text, style = MaterialTheme.typography.bodyLarge, color = Theme.sub, textAlign = TextAlign.Center)
    Spacer(Modifier.height(4.dp))
}
