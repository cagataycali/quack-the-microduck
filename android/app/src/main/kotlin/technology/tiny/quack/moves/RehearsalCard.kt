package technology.tiny.quack.moves

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import technology.tiny.quack.kit.Clock
import technology.tiny.quack.kit.MoveFacts
import technology.tiny.quack.kit.MoveTrainer
import technology.tiny.quack.kit.Practice
import technology.tiny.quack.kit.endless
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.monospacedDigit
import technology.tiny.quack.look.reduceMotion
import technology.tiny.quack.look.symbol
import technology.tiny.quack.twin.TwinView

/** The move in the dashboard's physics simulator: ask for it, watch it in 3D, and read whether the duck stayed up. */
@Composable
internal fun RehearsalCard(trainer: MoveTrainer, modifier: Modifier = Modifier) {
    val practice = trainer.practice
    val phase = trainer.phase
    MoveCard("Rehearsal", modifier) {
        if (practice != null) {
            if (practice.length > 0) key(practice) { Replay(practice) }
            Verdict(practice)
        } else if (phase is MoveTrainer.Phase.Rehearsing) {
            Waiting("Running it with a simulated duck", "Usually a few seconds, at most a minute or two.", phase.since)
            SoftButton("Stop waiting", color = Theme.sub) { trainer.cancel() }
        } else {
            Text(
                "Watch a simulated duck do it first. The dashboard runs the real physics and says whether it stays up. No duck moves.",
                style = MaterialTheme.typography.bodyMedium, color = Theme.sub,
            )
            if (trainer.policy.endless) MoveOptionsForm(trainer)
            SoftButton("Rehearse", Modifier.fillMaxWidth(), "play.fill", !trainer.busy) { trainer.rehearse() }
        }
        if (practice != null && trainer.policy.endless) {
            var open by remember { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = if (open) "Close" else "Open") { open = !open }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Try it another way", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = Theme.green)
                Icon(symbol("chevron.down"), null, Modifier.rotate(if (open) 180f else 0f), tint = Theme.green)
            }
            AnimatedVisibility(open) { MoveOptionsForm(trainer) }
        }
    }
}

/** Something that takes a while, and for how long already. */
@Composable
internal fun Waiting(text: String, detail: String, since: Double, modifier: Modifier = Modifier) {
    var now by remember(since) { mutableLongStateOf(maxOf(0, (Clock.now() - since).toLong())) }
    LaunchedEffect(since) { while (true) { now = maxOf(0, (Clock.now() - since).toLong()); delay(1000 - ((Clock.now() - since) * 1000).toLong().mod(1000L)) } }
    Row(modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.spacedBy(14.dp)) {
        CircularProgressIndicator(Modifier.padding(top = 2.dp).size(22.dp), Theme.green, strokeWidth = 2.5.dp)
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Text(text, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = Theme.sub)
        }
        Text("${now / 60}:${"%02d".format(Locale.ROOT, now % 60)}", style = MaterialTheme.typography.bodyMedium.monospacedDigit(), color = Theme.sub)
    }
}

/** What the rehearsal showed, in words. */
@Composable
private fun Verdict(practice: Practice) {
    val color = if (practice.ok) Theme.green else Theme.amberText
    Column(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(symbol(if (practice.ok) "checkmark.circle.fill" else "exclamationmark.triangle.fill"), null, tint = color)
            Text(if (practice.ok) "It stayed up" else "It fell over", style = MaterialTheme.typography.titleLarge, color = color)
        }
        Text((listOf(MoveFacts.length(practice.seconds)) + practice.facts).joinToString(MoveFacts.dot).sentence, style = MaterialTheme.typography.bodyMedium.monospacedDigit(), color = Theme.sub)
    }
}

/** Plays the rehearsal in the 3D twin, with a slider to look at any moment. */
@Composable
private fun Replay(practice: Practice) {
    val still = reduceMotion()
    var playing by remember { mutableStateOf(!still) }
    var at by remember { mutableDoubleStateOf(0.0) }
    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        if (at >= practice.length - 0.05) at = 0.0
        val from = at
        val began = withFrameNanos { it }
        while (at < practice.length) withFrameNanos { at = minOf(practice.length, from + (it - began) / 1e9) }
        playing = false
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box {
            // The recording has a picture for every fiftieth of a second. Between two of them there is nothing to draw.
            val duck by remember { derivedStateOf { practice.duck(at) } }
            duck?.let { TwinView(it, Modifier.fillMaxWidth().aspectRatio(1.25f).clip(RoundedCornerShape(18.dp)).semantics { contentDescription = "The rehearsal in 3D" }) }
            FilmTag("Simulated", "cube", Modifier.padding(10.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton({ playing = !playing }) { Icon(symbol(if (playing) "pause.fill" else "play.fill"), if (playing) "Pause" else "Play", Modifier.size(28.dp), tint = Theme.green) }
            Slider(
                at.toFloat(), { at = it.toDouble(); playing = false }, Modifier.weight(1f).padding(horizontal = 4.dp).semantics { contentDescription = "Moment"; stateDescription = MoveFacts.length(at) },
                valueRange = 0f..maxOf(0.1, practice.length).toFloat(), colors = sliderColors(),
            )
            Text(MoveFacts.length(at), Modifier.widthIn(min = 48.dp), style = MaterialTheme.typography.bodyMedium.monospacedDigit(), color = Theme.sub, textAlign = TextAlign.End)
        }
    }
}
@Composable
internal fun sliderColors() = SliderDefaults.colors(Theme.green, Theme.green, inactiveTrackColor = Theme.mint)

/** How long, and in which direction, for a move that runs until it is stopped. */
@Composable
private fun MoveOptionsForm(trainer: MoveTrainer) {
    val now = trainer.options
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("This move runs until it is told to stop, so choose for how long.", style = MaterialTheme.typography.bodyMedium, color = Theme.sub)
        Stepper("Seconds", now.seconds, 0.5..60.0, 0.5, !trainer.busy) { trainer.options = trainer.options.copy(seconds = it) }
        listOf("Forward", "Left", "Turn left").forEachIndexed { axis, name ->
            Stepper(name, now.command[axis], -5.0..5.0, 0.1, !trainer.busy) { to -> trainer.options = trainer.options.run { copy(command = command.toMutableList().also { it[axis] = to }) } }
        }
    }
}

/** A number with a button for less and one for more. Held down, it goes on by itself. */
@Composable
internal fun Stepper(name: String, value: Double, range: ClosedFloatingPointRange<Double>, step: Double, enabled: Boolean = true, change: (Double) -> Unit) {
    val now by rememberUpdatedState(value)
    val tell by rememberUpdatedState(change)
    fun go(by: Double) { val to = (Math.round((now + by) * 10) / 10.0).coerceIn(range); if (to != now) tell(to) }
    val shown = String.format(Locale.getDefault(), "%.1f", value)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).semantics(mergeDescendants = true) {
            contentDescription = name; stateDescription = shown
            progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), range.start.toFloat()..range.endInclusive.toFloat())
            setProgress { to -> if (!enabled) false else { go(if (to > now) step else -step); true } }
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(name, Modifier.weight(1f).clearAndSetSemantics {}, style = MaterialTheme.typography.bodyLarge)
        StepButton("−", enabled && value > range.start) { go(-step) }
        Text(shown, Modifier.widthIn(min = 56.dp).clearAndSetSemantics {}, style = MaterialTheme.typography.titleMedium.monospacedDigit(), textAlign = TextAlign.Center)
        StepButton("+", enabled && value < range.endInclusive) { go(step) }
    }
}
@Composable
private fun StepButton(sign: String, enabled: Boolean, go: () -> Unit) {
    val scope = rememberCoroutineScope()
    val act by rememberUpdatedState(go)
    FilledTonalIconButton(
        go, Modifier.clearAndSetSemantics {}.pointerInput(enabled) {
            if (enabled) awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                val more = scope.launch { delay(450); while (true) { act(); delay(80) } }
                waitForUpOrCancellation()
                more.cancel()
            }
        },
        enabled = enabled, colors = IconButtonDefaults.filledTonalIconButtonColors(Theme.mint, Theme.green, Theme.base, Theme.sub.copy(alpha = 0.6f)),
    ) { Text(sign, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
}
