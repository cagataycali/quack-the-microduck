package technology.tiny.quack.map

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import technology.tiny.quack.app.Args
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.Page
import technology.tiny.quack.flock.DuckPicker
import technology.tiny.quack.kit.Checkup
import technology.tiny.quack.kit.Clock
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.Readings
import technology.tiny.quack.kit.focusID
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

/** How the duck is: first in one sentence and four numbers, and everything else for whoever unfolds it. */
@Composable
fun TelemetryScreen() = Page("Telemetry", actions = { DuckPicker() }) { room ->
    val id = LocalFlock.current.focusID
    if (id == null) DuckChooser("Whose telemetry?", "Joints, sensors and recordings come from one duck at a time.", room, readings = true)
    else key(id) { TelemetryBoard(id, room) }
}

private enum class Topic { ready, walking, balance, joints, nearby, pad, diagnostics }

@Composable
private fun TelemetryBoard(id: String, room: PaddingValues) {
    val flock = LocalFlock.current
    // A copy taken a few times a second. The live values change too fast to read and would redraw the whole page.
    var duck by retain { mutableStateOf(flock.duck(id)) }
    var readings by retain { mutableStateOf(Readings()) }
    var open by rememberSaveable { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(id) {
        while (true) {
            flock.duck(id)?.let { now ->
                duck = now
                // Twice a second is plenty for a line a minute long.
                val last = readings.samples.values.mapNotNull { it.lastOrNull()?.time }.maxOrNull() ?: 0.0
                if (Clock.now() - last > 0.45) readings = readings.add(now.live, Clock.now())
            }
            delay(250)
        }
    }
    val scroll = rememberScrollState()
    // For a picture: --es unfold ready,walking or all, and --es scroll <dp>
    LaunchedEffect(Unit) {
        Args.string("unfold")?.let { wish -> open = if (wish == "all") Topic.entries.map { it.name } else wish.split(",") }
        Args.string("scroll")?.toIntOrNull()?.let { delay(1200); scroll.scrollTo(it) }
    }
    val now = duck ?: return
    Box(Modifier.fillMaxSize().verticalScroll(scroll).padding(room), Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 680.dp).padding(horizontal = Theme.edge).padding(bottom = 28.dp), Arrangement.spacedBy(Theme.gap)) {
            CheckupHeader(Checkup(now), now.isReal)
            ReadingTiles(now, readings)
            if (now.live.online) Topics(now, open) { open = if (it in open) open - it else open + it }
            RecordingsCard(id, now.about, now.live.online, now.live.recording)
        }
    }
}

@Composable
private fun Topics(duck: Duck, open: List<String>, turn: (String) -> Unit) {
    val flock = LocalFlock.current.about
    @Composable
    fun topic(which: Topic, title: String, sign: String, summary: String, content: @Composable () -> Unit) = FoldingCard(title, sign, summary, which.name in open, { turn(which.name) }, content)
    topic(Topic.ready, "Ready to move", "checklist", readySummary(duck)) { ReadyRows(duck) }
    topic(Topic.walking, "Walking", "figure.walk", walkSummary(duck)) { WalkRows(duck) }
    topic(Topic.balance, "Balance", "gyroscope", balanceSummary(duck)) { BalanceRows(duck) }
    topic(Topic.joints, "Joints", "point.topleft.down.to.point.bottomright.curvepath", duck.live.joints?.let { "${it.size} motors" } ?: "Not reported") { JointRows(duck) }
    if (duck.live.nearby.isNotEmpty()) topic(Topic.nearby, "Ducks nearby", "dot.radiowaves.left.and.right", nearbySummary(duck, flock)) { NearbyRows(duck, flock) }
    if (duck.isReal) topic(Topic.pad, "Its gamepad", "gamecontroller", "The one paired with the robot") { PadRows(duck) }
    topic(Topic.diagnostics, "Diagnostics", "stethoscope", "Everything the sensors say") { DiagnosticRows(duck) }
}

@Composable
private fun CheckupHeader(checkup: Checkup, real: Boolean) = Row(
    Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 12.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    Box(Modifier.size(52.dp).background(if (checkup.well) Theme.green else Theme.cream, CircleShape), Alignment.Center) {
        Icon(symbol(if (checkup.well) "heart.fill" else "exclamationmark"), null, Modifier.size(28.dp), tint = if (checkup.well) Theme.onGreen else Theme.amberText)
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(checkup.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
        Text(checkup.detail, style = MaterialTheme.typography.bodyMedium, color = Theme.sub)
        if (!real) Text("Simulated", style = MaterialTheme.typography.labelMedium, color = Theme.sub)
    }
}
