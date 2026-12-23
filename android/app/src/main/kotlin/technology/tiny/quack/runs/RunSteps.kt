package technology.tiny.quack.runs

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.Card
import technology.tiny.quack.app.Heading
import technology.tiny.quack.kit.CareWords
import technology.tiny.quack.kit.Replay
import technology.tiny.quack.kit.RunStep
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.monospacedDigit
import technology.tiny.quack.look.symbol

/** What was asked and done, in order. A tap moves everything to that moment. */
@Composable
internal fun RunSteps(player: RunPlayer) {
    var all by remember(player) { mutableStateOf(false) }
    val steps = player.detail.steps
    if (steps.isEmpty()) return
    val shown = if (all) steps else steps.take(12)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Heading("What happened", Modifier.padding(horizontal = 4.dp))
        Card(Modifier.fillMaxWidth(), padding = PaddingValues(6.dp)) {
            for (step in shown) RunStepRow(step, player.step == step.id) { player.pause(); player.seek(step.t) }
            if (steps.size > shown.size) TextButton({ all = true }, Modifier.align(Alignment.CenterHorizontally)) { Text("Show all ${steps.size}") }
        }
    }
}

@Composable
private fun RunStepRow(step: RunStep, now: Boolean, go: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val ground by animateColorAsState(if (now) Theme.mint else Theme.mint.copy(alpha = 0f), label = "step")
    val small = MaterialTheme.typography.bodySmall
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(ground)) {
        Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = "Move the run to this moment", onClick = go).semantics { selected = now }.heightIn(min = 48.dp)
                .padding(start = if (step.isPart) 28.dp else 14.dp, end = 14.dp, top = 9.dp, bottom = 9.dp),
            Arrangement.spacedBy(12.dp),
        ) {
            Text(Replay.clock(step.t), Modifier.alignByBaseline().widthIn(min = 34.dp), style = small.monospacedDigit(), color = Theme.sub, textAlign = TextAlign.End)
            Column(Modifier.alignByBaseline().weight(1f), Arrangement.spacedBy(3.dp)) {
                if (step.thought.isNotEmpty()) Text("“${step.thought}”", style = MaterialTheme.typography.bodyMedium, color = Theme.sub)
                Text(step.text, style = if (step.isPart) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleSmall)
                val more = listOfNotNull(
                    if (step.tool.isEmpty()) null else "By the agent's tool ${step.tool}",
                    if (step.seconds >= 0.5) "for ${CareWords.number(Math.round(step.seconds * 10) / 10.0)} s" else null,
                ).joinToString(", ")
                if (more.isNotEmpty()) Text(more, style = small, color = Theme.sub)
                if (step.result.isNotEmpty()) {
                    val color = if (step.ok == false) Theme.amberText else Theme.sub
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(symbol(if (step.ok == false) "exclamationmark.triangle.fill" else "arrow.turn.down.right"), if (step.ok == false) "Failed" else null, Modifier.size(16.dp), tint = color)
                        Text(step.result, style = small, color = color, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        if (step.reasoning.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().clickable(onClickLabel = if (open) "Close" else "Open") { open = !open }.heightIn(min = 44.dp).padding(start = 60.dp, end = 14.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                Text("Reasoning", style = MaterialTheme.typography.labelLarge, color = Theme.green)
                Icon(symbol("chevron.down"), null, Modifier.size(18.dp).rotate(if (open) 180f else 0f), tint = Theme.green)
            }
            AnimatedVisibility(open) { SelectionContainer { Text(step.reasoning, Modifier.padding(start = 60.dp, end = 14.dp, bottom = 12.dp), style = small, color = Theme.sub) } }
        }
    }
}
