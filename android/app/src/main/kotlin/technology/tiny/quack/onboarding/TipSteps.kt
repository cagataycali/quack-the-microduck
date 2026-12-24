package technology.tiny.quack.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import technology.tiny.quack.app.Question
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.words
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

/** Where the same things can be done without opening the app. */
@Composable
fun ShortcutsStep(next: () -> Unit) = StepCard({ NextButton("Continue", action = next) }) {
    CardText("Also outside the app", "See how your ducks are and stop them without opening Quack.")
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp)) {
        TipLine("hand.raised.fill", "**Quick Settings:** add the Stop tile, and one tap stops every duck.")
        TipLine("square.grid.2x2.fill", "**Home screen:** add a widget for the flock, for one duck or for its camera.")
        TipLine("button.horizontal.top.press.fill", "**App icon:** hold it for the quickest ways in.")
    }
    Text(marked("Everything is under **Settings → Shortcuts and widgets**."), style = MaterialTheme.typography.bodySmall, color = Theme.sub, textAlign = TextAlign.Center)
}

/** Only with a real duck: who may move it while nobody watches this app, and what that asks of the room. */
@Composable
fun ControlsStep(flock: Flock, next: () -> Unit) {
    var asks by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var answer by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    val scope = rememberCoroutineScope()

    val real = flock.calm.ducks.filter { it.isReal }
    val ready = real.filter { it.canEnable }
    val kept = real.isNotEmpty() && real.all { it.live.control.armed && it.live.control.keep }
    fun enable() {
        busy = true
        val ids = ready.map { it.id }
        scope.launch {
            answer = try { flock.enable(keep = true, ids = ids) to false } catch (e: CancellationException) { throw e } catch (e: Exception) { e.words to true }
            busy = false
        }
    }

    StepCard({
        if (kept || ready.isEmpty()) NextButton("Done", action = next) else {
            NextButton(if (busy) "Switching on…" else "Switch motion on", enabled = !busy) { asks = true }
            OtherButton("Not now", action = next)
        }
    }) {
        CardText("Who may move a real duck", "A real duck moves only while its motion is on. That is one switch for everybody who is signed in, and it stays on until somebody switches it off.")
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp)) {
            TipLine("sparkles", "With motion on, **shortcuts, widgets and agents** can move the duck while this app is closed.")
            TipLine("circle.dashed", "Leave it on a **clear, level floor**, away from stairs, and keep people and pets in mind.")
            TipLine("hand.raised.fill", "**Stop** ends walking, games and combos. A move that already runs plays to its end, and the motors stay on. It needs a connection.")
        }
        answer?.let { (text, bad) ->
            Row(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                val color = if (bad) Theme.amberText else Theme.green
                Icon(symbol(if (bad) "exclamationmark.triangle.fill" else "checkmark.circle.fill"), null, tint = color)
                Text(text, style = MaterialTheme.typography.titleSmall, color = color)
            }
        }
        if (kept || ready.isEmpty()) Text(
            if (kept) "Motion is on." else "You can switch motion on under Drive when the duck is ready.",
            style = MaterialTheme.typography.bodySmall, color = Theme.sub, textAlign = TextAlign.Center,
        )
    }
    if (asks) Question(
        if (ready.size == 1) "Is ${ready[0].name} ready to move?" else "Are ${ready.size} ducks ready to move?",
        "The duck may stand up. Check that it is in sight on a clear, level floor, with people and pets away.", "Yes, switch motion on", { asks = false },
    ) { enable() }
}

@Composable
private fun TipLine(sign: String, text: String) = Row(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(14.dp)) {
    Icon(symbol(sign), null, tint = Theme.green)
    Text(marked(text), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Theme.ink)
}
