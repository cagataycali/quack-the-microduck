package technology.tiny.quack.talk

import android.util.LruCache
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import technology.tiny.quack.kit.MarkdownBlock
import technology.tiny.quack.kit.StyledText
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.monospacedDigit
import technology.tiny.quack.look.symbol

/**
 * Markdown as the agents write it: headings, lists, tables, code and links. Links open only when they are tapped.
 * The words have the size of the text around it; wrap it in `ProvideTextStyle` for another one.
 *
 * @param growing the text is still being written
 */
@Composable
fun MarkdownText(text: String, modifier: Modifier = Modifier, growing: Boolean = false) {
    val blocks = remember(text, growing) { if (growing) MarkdownBlock.read(text, growing = true) else known(text) }
    Blocks(blocks, modifier)
}

private val kept = LruCache<String, List<MarkdownBlock>>(600)
/** A line is read once, however often it is drawn. */
private fun known(text: String): List<MarkdownBlock> = kept.get(text) ?: MarkdownBlock.read(text).also { kept.put(text, it) }

/** Words with their marks, for anything that shows text. Links are green and underlined. */
@Composable
fun StyledText.annotated(): AnnotatedString {
    val green = Theme.green
    val ground = Theme.base
    return remember(this, green, ground) { annotated(green, ground) }
}
private fun StyledText.annotated(green: Color, ground: Color): AnnotatedString = buildAnnotatedString {
    val links = TextLinkStyles(SpanStyle(color = green, textDecoration = TextDecoration.Underline))
    for (run in runs) {
        val style = SpanStyle(
            fontWeight = if (run.bold) FontWeight.SemiBold else null,
            fontStyle = if (run.italic) FontStyle.Italic else null,
            fontFamily = if (run.code) FontFamily.Monospace else null,
            background = if (run.code) ground else Color.Unspecified,
            textDecoration = if (run.struck) TextDecoration.LineThrough else null,
        )
        val link = run.link
        withStyle(style) { if (link == null) append(run.text) else withLink(LinkAnnotation.Url(link, links)) { append(run.text) } }
    }
}

@Composable
private fun Blocks(blocks: List<MarkdownBlock>, modifier: Modifier = Modifier) {
    Column(modifier, Arrangement.spacedBy(9.dp)) { for (block in blocks) Block(block) }
}

@Composable
private fun Block(block: MarkdownBlock) {
    when (block) {
        is MarkdownBlock.Heading -> Text(
            block.text.annotated(), Modifier.padding(top = 3.dp).semantics { heading() },
            style = when (block.level) { 1 -> MaterialTheme.typography.titleLarge; 2 -> MaterialTheme.typography.titleMedium; else -> MaterialTheme.typography.titleSmall },
        )
        is MarkdownBlock.Paragraph -> Text(block.text.annotated())
        is MarkdownBlock.Code -> CodeBlock(block.language, block.text)
        is MarkdownBlock.Quote -> {
            val line = Theme.sub.copy(alpha = 0.4f)
            CompositionLocalProvider(LocalContentColor provides Theme.sub) {
                Blocks(block.blocks, Modifier.drawBehind { drawRoundRect(line, Offset.Zero, Size(3.dp.toPx(), size.height), CornerRadius(2.dp.toPx())) }.padding(start = 13.dp))
            }
        }
        is MarkdownBlock.Items -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (item in block.items) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val done = item.done
                if (done != null) Icon(symbol(if (done) "checkmark.circle.fill" else "circle"), if (done) "Done" else "Not done", Modifier.padding(top = 2.dp).size(18.dp), tint = if (done) Theme.green else Theme.sub)
                else Text(item.mark, Modifier.alignByBaseline().widthIn(min = 14.dp), Theme.sub, textAlign = TextAlign.End, style = LocalTextStyle.current.monospacedDigit())
                Blocks(item.blocks, if (done == null) Modifier.alignByBaseline() else Modifier)
            }
        }
        is MarkdownBlock.Table -> Surface(shape = RoundedCornerShape(12.dp), color = Theme.base, contentColor = Theme.ink, border = BorderStroke(1.dp, Theme.line)) { TableGrid(block) }
        is MarkdownBlock.Rule -> HorizontalDivider(Modifier.padding(vertical = 2.dp), color = Theme.line)
    }
}

/** A small table fills the width; a wide one scrolls. A cell is as wide as it wants up to a limit, and wraps there. */
@Composable
private fun TableGrid(table: MarkdownBlock.Table) {
    val line = Theme.line
    val columns = table.header.size
    val lines = remember { mutableStateOf(emptyList<Float>()) }
    Layout(
        content = {
            for ((i, row) in (listOf(table.header) + table.rows).withIndex()) for (c in 0 until columns) {
                val side = table.sides.getOrNull(c)
                Text(
                    (row.getOrNull(c) ?: StyledText(emptyList())).annotated(), Modifier.padding(horizontal = 12.dp, vertical = 8.dp), fontWeight = if (i == 0) FontWeight.SemiBold else null,
                    textAlign = when (side) { MarkdownBlock.Side.right -> TextAlign.End; MarkdownBlock.Side.center -> TextAlign.Center; else -> TextAlign.Start },
                    style = MaterialTheme.typography.bodyMedium.monospacedDigit(),
                )
            }
        },
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).drawBehind { for (y in lines.value) drawLine(line, Offset(0f, y), Offset(size.width, y), 1.dp.toPx()) },
    ) { cells, room ->
        val most = 224.dp.roundToPx()
        val wanted = IntArray(columns) { c -> cells.indices.filter { it % columns == c }.maxOf { cells[it].maxIntrinsicWidth(Constraints.Infinity).coerceAtMost(most) } }
        // What is left over goes to every column alike.
        val spare = (room.minWidth - wanted.sum()).coerceAtLeast(0) / columns.coerceAtLeast(1)
        val widths = IntArray(columns) { wanted[it] + spare }
        val placed = cells.mapIndexed { i, cell -> cell.measure(Constraints.fixedWidth(widths[i % columns])) }
        val heights = placed.chunked(columns.coerceAtLeast(1)).map { row -> row.maxOf { it.height } }
        layout(widths.sum().coerceAtLeast(room.minWidth), heights.sum()) {
            var y = 0
            val edges = mutableListOf<Float>()
            placed.chunked(columns.coerceAtLeast(1)).forEachIndexed { r, row ->
                var x = 0
                if (r > 0) edges += y.toFloat()
                row.forEachIndexed { c, cell -> cell.place(x, y); x += widths[c] }
                y += heights[r]
            }
            if (lines.value != edges) lines.value = edges
        }
    }
}

@Composable
private fun CodeBlock(language: String, text: String) {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(1800); copied = false } }
    Surface(shape = RoundedCornerShape(12.dp), color = Theme.base, contentColor = Theme.ink, border = BorderStroke(1.dp, Theme.line)) {
        Column {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text(language.ifEmpty { "Code" }, Modifier.weight(1f), Theme.sub, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                TextButton({ context.copy(text); copied = true }) {
                    Icon(symbol(if (copied) "checkmark" else "doc.on.doc"), null, Modifier.size(16.dp))
                    Text(if (copied) "Copied" else "Copy", Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelMedium)
                }
            }
            HorizontalDivider(color = Theme.line)
            Text(text, Modifier.horizontalScroll(rememberScrollState()).padding(12.dp), fontFamily = FontFamily.Monospace, softWrap = false, style = MaterialTheme.typography.bodySmall)
        }
    }
}
