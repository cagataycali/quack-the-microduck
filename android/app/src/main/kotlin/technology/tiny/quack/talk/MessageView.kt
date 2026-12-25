package technology.tiny.quack.talk

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.kit.Channel
import technology.tiny.quack.kit.Conversation
import technology.tiny.quack.kit.Part
import technology.tiny.quack.kit.said
import technology.tiny.quack.kit.shortTime
import technology.tiny.quack.kit.titled
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.monospacedDigit
import technology.tiny.quack.look.reduceMotion
import technology.tiny.quack.look.symbol
import technology.tiny.quack.settings.AppPreferences
import technology.tiny.quack.kit.Row as Line

/** What Swift calls `name`, which every Kotlin enum has already. */
val Channel.title: String get() = name.titled
val Channel.symbol: String
    get() = when (this) {
        Channel.chat -> "bubble.left.fill"
        Channel.voice -> "waveform"
        Channel.telegram -> "paperplane.fill"
        Channel.thinker -> "lightbulb.fill"
    }
private fun channel(name: String): Channel? = Channel.entries.firstOrNull { it.name == name }

/** Who said it, and where. */
val Line.source: String
    get() {
        val from = channel(channel)
        return when {
            isPerson && from == Channel.telegram -> "$actor · Telegram"
            isPerson && from == Channel.voice -> if (duck.isEmpty()) "You · Voice" else "Heard by $duck"
            isPerson -> "You"
            else -> listOf(duck, from?.title ?: channel.titled).filter { it.isNotEmpty() }.joinToString(" · ")
        }
    }
val Line.symbol: String get() = channel(channel)?.symbol ?: "circle.fill"
internal val Line.time: String get() = shortTime(date)

/**
 * One line of the conversation: what a person said, or what an agent said and did.
 *
 * @param headed says who and when. Left out while the same one goes on
 */
@Composable
fun MessageView(entry: Conversation.Entry, modifier: Modifier = Modifier, headed: Boolean = true) {
    val row = entry.row
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), if (row.isPerson) Alignment.End else Alignment.Start) {
        if (headed) Header(row)
        if (row.isPerson) Asked(entry) else AnswerView(entry)
    }
}

@Composable
private fun Header(row: Line) {
    Row(Modifier.padding(horizontal = 4.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Icon(symbol(row.symbol), null, Modifier.size(14.dp), tint = if (row.channel == "thinker") Theme.amber else Theme.green)
        Text(row.source, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        Text(row.time, color = Theme.sub, maxLines = 1, fontWeight = FontWeight.Normal, style = MaterialTheme.typography.labelMedium.monospacedDigit())
    }
}

@Composable
private fun Asked(entry: Conversation.Entry) {
    val row = entry.row
    val failed = entry.delivery == Conversation.Delivery.failed
    val shape = RoundedCornerShape(22.dp, 22.dp, 6.dp, 22.dp)
    // At most this wide, so it is seen at once that a person said it.
    Held(row.text, Modifier.fillMaxWidth(0.86f).wrapContentWidth(Alignment.End).alpha(if (entry.delivery == Conversation.Delivery.sending) 0.7f else 1f)) {
        Surface(shape = shape, color = if (failed) Theme.base else Theme.mint, contentColor = Theme.ink) { MarkdownText(row.text, Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) }
    }
    for (part in row.parts) if (part is Part.Pictures) Pictures(part.images, atEnd = true)
    if (failed) {
        var open by remember { mutableStateOf(false) }
        TextButton({ open = true }) {
            Icon(symbol("exclamationmark.circle.fill"), null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
            Text("Not sent", Modifier.padding(start = 6.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelLarge)
            DropdownMenu(open, { open = false }, shape = RoundedCornerShape(16.dp), containerColor = Theme.paper) {
                Choice("Try again", "arrow.clockwise") { open = false; AppModel.shared.chat.retry(entry.id) }
                Choice("Delete", "trash", danger = true) { open = false; AppModel.shared.chat.dismiss(entry.id) }
            }
        }
    }
}

/** What an agent said and did. The one being written reads its words from the model, so the list stays still. */
@Composable
private fun AnswerView(entry: Conversation.Entry) {
    val live = if (entry.delivery == Conversation.Delivery.answering) AppModel.shared.chat.answer else null
    val row = entry.row
    val parts = live?.parts ?: row.parts
    val state = live?.state
    val growing = state == Conversation.Answer.State.Writing || state == Conversation.Answer.State.Waiting
    // Also an answer that broke off can end in the middle of a mark.
    val cut = live != null && state != Conversation.Answer.State.Done || row.kind == "interrupted"
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        parts.forEachIndexed { i, part ->
            when (part) {
                is Part.Text -> Words(part.text, growing = cut && i == parts.lastIndex)
                is Part.Reasoning -> ReasoningCard(part.text)
                is Part.Tool -> ToolCard(part, repeated = says(part, parts, i, row.text))
                is Part.Pictures -> Pictures(part.images)
                else -> {}
            }
        }
        // A line without parts, or one that only carries tools, still has its own words.
        if (live == null && row.kind != "tool" && row.kind != "interrupted" && parts.said.isEmpty()) Words(row.text, growing = false)
        if (row.kind == "interrupted") Row(Modifier.padding(horizontal = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Icon(symbol("scissors"), null, Modifier.size(16.dp), tint = Theme.sub)
            Text(row.text, color = Theme.sub, style = MaterialTheme.typography.bodySmall)
        }
        if (growing && parts.lastOrNull() !is Part.Text) Thinking("Thinking…")
        if (state is Conversation.Answer.State.Failed) Failure(entry.id, state.why, live.received)
    }
}
@Composable
private fun Words(text: String, growing: Boolean) {
    if (text.isBlank()) return
    Held(text) { MarkdownText(text, Modifier.padding(horizontal = 4.dp, vertical = 2.dp), growing) }
}
@Composable
private fun Failure(id: String, why: String, received: Boolean) {
    val chat = AppModel.shared.chat
    Surface(Modifier.fillMaxWidth(), RoundedCornerShape(16.dp), Theme.cream, Theme.ink) {
        Column(Modifier.padding(14.dp), Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(symbol("exclamationmark.triangle.fill"), null, Modifier.size(20.dp), tint = Theme.amberText)
                Text(why, color = Theme.amberText, style = MaterialTheme.typography.bodyMedium)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton({ chat.retry(id) }) { Icon(symbol("arrow.clockwise"), null, Modifier.size(18.dp)); Text("Try again", Modifier.padding(start = 8.dp)) }
                // A message that never arrived has its own menu.
                if (received) TextButton({ chat.dismiss(id) }) { Text("Dismiss", color = Theme.sub) }
            }
        }
    }
}
/** The words after a tool often repeat its result. */
private fun says(tool: Part.Tool, parts: List<Part>, i: Int, text: String): Boolean {
    if (tool.ok == null) return false
    val next = if (i + 1 < parts.size) (parts[i + 1] as? Part.Text)?.text.orEmpty() else text
    return tool.text.trim() == next.trim()
}

/** Three dots that take turns, and what they stand for. */
@Composable
fun Thinking(text: String, modifier: Modifier = Modifier) {
    val still = reduceMotion()
    Row(modifier.padding(4.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { repeat(3) { Dot(it, still) } }
        Text(text, color = Theme.sub, style = MaterialTheme.typography.bodyMedium)
    }
}
@Composable
private fun Dot(place: Int, still: Boolean) {
    val color = Theme.green
    val beat = if (still) null else rememberInfiniteTransition(label = "thinking").animateFloat(0.25f, 1f, infiniteRepeatable(tween(520), RepeatMode.Reverse, StartOffset(place * 170)), label = "dot")
    Box(Modifier.size(6.dp).graphicsLayer { alpha = beat?.value ?: 0.7f }.background(color, CircleShape))
}

/** Holding it down shows what can be done with something that was said. */
@Composable
private fun Held(text: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val hand = LocalHapticFeedback.current
    var open by remember { mutableStateOf(false) }
    fun show() { if (AppPreferences.haptics) hand.performHapticFeedback(HapticFeedbackType.LongPress); open = true }
    Box(modifier.semantics(mergeDescendants = true) { onLongClick("Copy, share or remember") { show(); true } }.pointerInput(Unit) { detectTapGestures(onLongPress = { show() }) }) {
        content()
        DropdownMenu(open, { open = false }, shape = RoundedCornerShape(16.dp), containerColor = Theme.paper) {
            Choice("Copy", "doc.on.doc") { open = false; context.copy(text) }
            Choice("Share", "square.and.arrow.up") { open = false; context.share(text) }
            Choice("Remember this", "brain.head.profile") {
                open = false
                AppModel.shared.flock?.api?.let { api -> AppModel.shared.attempt { api.remember(text); "Saved as a note" } }
            }
        }
    }
}
/** One line of a menu. */
@Composable
internal fun Choice(title: String, sign: String?, danger: Boolean = false, chosen: Boolean = false, onClick: () -> Unit) {
    val color = if (danger) MaterialTheme.colorScheme.error else Theme.ink
    DropdownMenuItem(
        { Text(title, color = color) }, onClick, leadingIcon = if (sign == null) null else ({ Icon(symbol(sign), null, tint = if (danger) color else Theme.sub) }),
        trailingIcon = if (chosen) ({ Icon(symbol("checkmark"), "Chosen", tint = Theme.green) }) else null,
    )
}
