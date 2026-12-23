package technology.tiny.quack.call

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.kit.Part
import technology.tiny.quack.kit.VoiceCaptions
import technology.tiny.quack.kit.titled
import technology.tiny.quack.look.Rounded
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

/** What was said and done, the newest at the bottom. */
@Composable
internal fun CallCaptions(name: String, modifier: Modifier = Modifier) {
    val voice = AppModel.shared.voice
    val lines = voice.captions.lines
    Box(modifier) {
        EndList(lines, lines.lastOrNull()?.id, { it.id }) { line ->
            CaptionLine(line, name, Modifier.animateItem().alpha(if (line.id == lines.last().id || lines.size < 3) 1f else 0.75f))
        }
        if (lines.isEmpty() && voice.waiting.isEmpty()) Empty("Say something. The words appear here.")
    }
}
@Composable
internal fun Empty(text: String) = Box(Modifier.fillMaxSize().padding(16.dp), Alignment.Center) { Text(text, style = MaterialTheme.typography.bodyMedium, color = Theme.sub, textAlign = TextAlign.Center) }

/** A list that stands on its last line and follows it, unless somebody scrolled up to read. Its top fades out. */
@Composable
internal fun <T> EndList(all: List<T>, last: Any?, id: (T) -> Any, gap: Int = 12, item: @Composable LazyItemScope.(T) -> Unit) {
    val state = rememberLazyListState()
    LaunchedEffect(last) { if (last != null && state.firstVisibleItemIndex <= 1) state.animateScrollToItem(0) }
    LazyColumn(
        Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
            drawContent()
            drawRect(Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black, endY = 20.dp.toPx()), blendMode = BlendMode.DstIn)
        },
        state, PaddingValues(horizontal = 4.dp, vertical = 8.dp), reverseLayout = true, verticalArrangement = Arrangement.spacedBy(gap.dp, Alignment.Bottom),
    ) { items(all.asReversed(), { id(it) }) { item(it) } }
}

@Composable
private fun CaptionLine(line: VoiceCaptions.Line, name: String, modifier: Modifier) {
    when (val content = line.content) {
        is VoiceCaptions.Content.Said -> if (content.person) Person(content.text, content.final, modifier) else Text(
            content.text.ifEmpty { "…" }, modifier.fillMaxWidth().padding(end = 32.dp).clearAndSetSemantics { contentDescription = "$name: ${content.text}" },
            style = MaterialTheme.typography.titleLarge, fontFamily = Rounded, fontWeight = FontWeight.Medium,
        )
        is VoiceCaptions.Content.Tool -> Tool(content.tool, modifier)
    }
}
@Composable
private fun Person(text: String, final: Boolean, modifier: Modifier) = Box(modifier.fillMaxWidth().padding(start = 48.dp), Alignment.CenterEnd) {
    // A sound without words was still heard, so it is shown.
    Text(
        text.ifEmpty { if (final) "Heard you, without words" else "…" },
        Modifier.background(Theme.mint, RoundedCornerShape(18.dp)).padding(horizontal = 14.dp, vertical = 9.dp).clearAndSetSemantics { contentDescription = "You: ${text.ifEmpty { "no words" }}" },
        style = MaterialTheme.typography.bodyLarge, color = if (text.isEmpty()) Theme.sub else Theme.ink,
    )
}
@Composable
private fun Tool(tool: Part.Tool, modifier: Modifier) {
    val title = tool.name.replace("duck_", "").titled
    // The dashboard's answer often begins with the tool's name, which is there already.
    val detail = if (tool.text.lowercase().startsWith(title.lowercase() + " · ")) tool.text.drop(title.length + 3) else tool.text
    val done = when (tool.ok) { false -> "failed"; null -> "running"; true -> "done" }
    val sub = Theme.sub
    Row(
        modifier.fillMaxWidth().background(Theme.paper, RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 9.dp).clearAndSetSemantics { contentDescription = "$title, $done. $detail" },
        Arrangement.spacedBy(8.dp),
    ) {
        val sign = when (tool.ok) { false -> "exclamationmark.triangle.fill"; null -> "ellipsis"; true -> "checkmark.circle.fill" }
        Icon(symbol(sign), null, Modifier.size(18.dp), tint = if (tool.ok == false) Theme.amberText else Theme.green)
        Text(
            buildAnnotatedString { withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(title) }; if (detail.isNotEmpty()) withStyle(SpanStyle(color = sub)) { append("  $detail") } },
            style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis,
        )
    }
}
