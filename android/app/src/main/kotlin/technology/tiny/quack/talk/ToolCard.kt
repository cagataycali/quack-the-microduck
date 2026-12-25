package technology.tiny.quack.talk

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.roundToInt
import technology.tiny.quack.kit.MarkdownBlock
import technology.tiny.quack.kit.Part
import technology.tiny.quack.kit.titled
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.monospacedDigit
import technology.tiny.quack.look.symbol

/**
 * What an agent did with one of its tools: running, done or failed. Unfolds to what went in and what came back.
 *
 * @param repeated leaves out the short result, because the answer says the same below
 */
@Composable
fun ToolCard(tool: Part.Tool, modifier: Modifier = Modifier, repeated: Boolean = false) {
    var open by rememberSaveable { mutableStateOf(false) }
    val turn by animateFloatAsState(if (open) 180f else 0f, label = "fold")
    val short = remember(tool.text) { MarkdownBlock.summary(tool.text) }
    Column(modifier, Arrangement.spacedBy(8.dp)) {
        Surface(shape = RoundedCornerShape(16.dp), color = Theme.base, contentColor = Theme.ink, border = BorderStroke(1.dp, if (tool.ok == false) Theme.amber.copy(alpha = 0.6f) else Theme.line)) {
            Column {
                Row(
                    Modifier.fillMaxWidth().clickable(onClickLabel = if (open) "Hide the details" else "Show the details", role = Role.Button) { open = !open }.heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 11.dp),
                    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                ) {
                    Sign(tool.ok)
                    Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                        // With big words the state goes below the name.
                        FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
                            Text(tool.name.titled, Modifier.padding(end = 8.dp), style = MaterialTheme.typography.titleSmall)
                            Text(state(tool), color = if (tool.ok == false) Theme.amberText else Theme.sub, style = MaterialTheme.typography.labelMedium.monospacedDigit())
                        }
                        if (!open && !repeated && tool.ok != null && short.isNotEmpty()) Text(short, color = Theme.sub, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                    }
                    Icon(symbol("chevron.down"), null, Modifier.size(20.dp).rotate(turn), tint = Theme.sub)
                }
                AnimatedVisibility(open, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) { Details(tool) }
            }
        }
        if (tool.images.isNotEmpty()) Pictures(tool.images)
    }
}

/** Why an agent did what comes next. One line until somebody wants to read it all. */
@Composable
fun ReasoningCard(why: String) {
    if (why.isBlank()) return
    var open by rememberSaveable { mutableStateOf(false) }
    val turn by animateFloatAsState(if (open) 180f else 0f, label = "fold")
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = if (open) "Hide its reasoning" else "Show its reasoning", role = Role.Button) { open = !open }.heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 8.dp),
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            Icon(symbol("lightbulb.fill"), null, Modifier.size(20.dp), tint = Theme.sub)
            Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                Text("Its reasoning", color = Theme.sub, style = MaterialTheme.typography.titleSmall)
                if (!open) Text(remember(why) { MarkdownBlock.summary(why) }, color = Theme.sub, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            }
            Icon(symbol("chevron.down"), null, Modifier.size(20.dp).rotate(turn), tint = Theme.sub)
        }
        AnimatedVisibility(open, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            ProvideTextStyle(MaterialTheme.typography.bodySmall) { MarkdownText(why, Modifier.padding(start = 46.dp, end = 14.dp, bottom = 12.dp)) }
        }
    }
}

@Composable
private fun Details(tool: Part.Tool) {
    val input = tool.input.orEmpty()
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = 14.dp), Arrangement.spacedBy(10.dp)) {
        HorizontalDivider(color = Theme.line)
        if (input.isNotEmpty()) Titled("Input") {
            SelectionContainer { Text(input, Modifier.horizontalScroll(rememberScrollState()), fontFamily = FontFamily.Monospace, softWrap = false, style = MaterialTheme.typography.bodySmall) }
        }
        when {
            tool.ok == null -> Text("Waiting for a result…", color = Theme.sub, style = MaterialTheme.typography.bodySmall)
            tool.text.isNotEmpty() -> Titled("Result") { ProvideTextStyle(MaterialTheme.typography.bodySmall) { MarkdownText(tool.text) } }
            input.isEmpty() -> Text("It returned nothing to read.", color = Theme.sub, style = MaterialTheme.typography.bodySmall)
        }
    }
}
@Composable
private fun Titled(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { Text(title, color = Theme.sub, style = MaterialTheme.typography.labelMedium); content() }
}

/** The words beside it say the same, so it is silent. */
@Composable
private fun Sign(ok: Boolean?) {
    Box(Modifier.size(20.dp), Alignment.Center) {
        when (ok) {
            null -> CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            true -> Icon(symbol("checkmark"), null, tint = Theme.green)
            false -> Icon(symbol("exclamationmark.triangle.fill"), null, tint = Theme.amberText)
        }
    }
}
private fun state(tool: Part.Tool): String {
    val time = tool.ms?.let { if (it < 1000) "${it.roundToInt()} ms" else String.format(Locale.getDefault(), "%.1f s", it / 1000) }
    return listOfNotNull(when (tool.ok) { null -> "Running"; true -> "Done"; false -> "Failed" }, time).joinToString(" · ")
}
