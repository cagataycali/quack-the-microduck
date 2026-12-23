package technology.tiny.quack.talk

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Args
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.drive.ControlsNotice
import technology.tiny.quack.kit.Conversation
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.monospacedDigit
import technology.tiny.quack.look.symbol
import technology.tiny.quack.kit.Row as Line

/** One entry with what stands above it. `day` is set on the first line of a day. */
private class Placed(val entry: Conversation.Entry, val day: LocalDate?, val headed: Boolean)

/**
 * The conversation. It stays at the newest line while you are there, and stays still while you read older ones.
 *
 * The list is laid out from the bottom: its first item is the end of the conversation. So new lines push older ones up,
 * the keyboard lifts everything, and older lines come in above without moving what is on screen.
 */
@Composable
fun Timeline(room: PaddingValues) {
    val chat = AppModel.shared.chat
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val near = with(LocalDensity.current) { 60.dp.toPx() }
    val atEnd by remember(state) { derivedStateOf { state.isAtEnd(near) } }
    var unread by remember { mutableIntStateOf(0) }
    val lines = remember(chat.entries) { placed(chat.entries) }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state, room, reverseLayout = true, verticalArrangement = Arrangement.Top, horizontalAlignment = Alignment.CenterHorizontally) {
            item("end", "end") { End() }
            items(lines, { it.entry.id }, { if (it.entry.row.isPerson) "person" else "agent" }) { line ->
                Column(Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(horizontal = 16.dp).animateItem(placementSpec = null, fadeOutSpec = null)) {
                    line.day?.let { DayLabel(it) }
                    val top = if (line.headed) 18.dp else 8.dp
                    MessageView(line.entry, Modifier.padding(top = top).staysStill(state, near, line.entry.delivery == Conversation.Delivery.answering), line.headed)
                }
            }
            if (chat.more) item("more", "more") {
                Box(Modifier.fillMaxWidth().height(56.dp).semantics { contentDescription = "Loading older messages" }, Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.5.dp) }
            }
        }
        Latest(!atEnd, unread, Modifier.align(Alignment.BottomEnd).padding(room).padding(end = 16.dp)) { scope.launch { state.animateScrollToItem(0) } }
    }

    LaunchedEffect(state) {
        // Older lines come in before the person reaches the first one.
        snapshotFlow { (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) to state.layoutInfo.totalItemsCount }.collect { (last, all) -> if (all > 0 && last >= all - 6) chat.older() }
    }
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress to atEnd }.collect { (moves, end) ->
            if (end) unread = 0
            if (moves || !end) return@collect
            // Almost there is there: only right at the end the list follows what is new.
            if (state.canScrollBackward) state.animateScrollToItem(0)
            chat.trim()
        }
    }
    val newest = lines.firstOrNull()?.entry
    var before by remember { mutableStateOf(newest?.id) }
    LaunchedEffect(newest?.id) {
        if (newest == null || newest.id == before) return@LaunchedEffect
        val old = before
        before = newest.id
        when {
            // What was just asked is worth seeing, wherever the person was.
            newest.delivery == Conversation.Delivery.answering -> state.animateScrollToItem(0)
            !atEnd && lines.any { it.entry.id == old } -> unread += 1
        }
    }
    var filter by remember { mutableStateOf(chat.only) }
    LaunchedEffect(chat.only) { if (chat.only != filter) { filter = chat.only; state.scrollToItem(0) } }
    // `scroll 4`: after four seconds goes to the top, for pictures and to see that older lines come in without a jump.
    Args.string("scroll")?.toDoubleOrNull()?.let { wait -> LaunchedEffect(Unit) { delay((wait * 1000).toLong()); state.animateScrollToItem(state.layoutInfo.totalItemsCount - 1) } }
}

private fun LazyListState.isAtEnd(near: Float): Boolean = firstVisibleItemIndex <= 1 && firstVisibleItemScrollOffset < near

/**
 * The list holds on to its lower edge. An answer that grows while somebody reads further up in it would push their lines
 * away, so the list moves by as much as it grew, before anything is drawn.
 */
@Composable
private fun Modifier.staysStill(state: LazyListState, near: Float, growing: Boolean): Modifier {
    val height = remember { IntArray(1) }
    if (!growing) return this
    return onGloballyPositioned { place ->
        val grown = place.size.height - height[0]
        if (height[0] > 0 && grown > 0 && state.firstVisibleItemIndex <= 1 && !state.isAtEnd(near)) state.dispatchRawDelta(grown.toFloat())
        height[0] = place.size.height
    }
}

/** What is below the newest line: why the duck did not move, and who is at work. */
@Composable
private fun End() {
    val chat = AppModel.shared.chat
    val flock = LocalFlock.current
    val held by remember(flock) { derivedStateOf { flock.whyNot != null } }
    val busy by remember(flock) { derivedStateOf { flock.working } }
    Column(Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(horizontal = 16.dp)) {
        // The answer says that the duck did not move; this says why, with the way out.
        if (chat.stumbled && !chat.answering && held) ControlsNotice(Modifier.padding(top = 14.dp), showsRelease = false)
        val working = working(chat, busy)
        if (working.isNotEmpty()) Thinking("$working · Thinking…", Modifier.padding(top = 12.dp))
        Spacer(Modifier.height(4.dp))
    }
}
/** Agents at work elsewhere. This phone's own answer shows itself. */
private fun working(chat: ChatModel, busy: String): String {
    if (chat.only != null) return ""
    val all = busy.split(" · ").filter { it.isNotEmpty() }
    return (if (chat.answering) all.filter { it != "Chat" } else all).joinToString(" · ")
}

@Composable
private fun Latest(shows: Boolean, unread: Int, modifier: Modifier, jump: () -> Unit) {
    AnimatedVisibility(shows, modifier, enter = scaleIn() + fadeIn(), exit = scaleOut() + fadeOut()) {
        Surface(jump, Modifier.defaultMinSize(48.dp, 48.dp).semantics { contentDescription = if (unread > 0) "$unread new. Latest message" else "Latest message" }, shape = CircleShape, color = Theme.paper, contentColor = Theme.ink, shadowElevation = 4.dp) {
            Row(Modifier.padding(horizontal = if (unread > 0) 16.dp else 12.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                if (unread > 0) Text("$unread new", style = MaterialTheme.typography.labelLarge.monospacedDigit())
                Icon(symbol("arrow.down"), null, tint = Theme.green)
            }
        }
    }
}

@Composable
private fun DayLabel(day: LocalDate) {
    val today = LocalDate.now()
    val text = when (day) { today -> "Today"; today.minusDays(1) -> "Yesterday"; else -> day.format(DateTimeFormatter.ofPattern(if (day.year == today.year) "EEEE, d MMMM" else "EEEE, d MMMM yyyy")) }
    Text(text, Modifier.fillMaxWidth().padding(top = 20.dp).semantics { heading() }, Theme.sub, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium)
}

/** Newest first, as the list wants them. */
private fun placed(entries: List<Conversation.Entry>): List<Placed> {
    var old: Line? = null
    val zone = ZoneId.systemDefault()
    return entries.map { entry ->
        val row = entry.row
        val before = old
        val day = row.date.atZone(zone).toLocalDate()
        val sameDay = before?.date?.atZone(zone)?.toLocalDate() == day
        val goesOn = sameDay && before != null && before.isPerson == row.isPerson && before.source == row.source && row.ts - before.ts < 300
        old = row
        Placed(entry, if (sameDay) null else day, !goesOn)
    }.asReversed()
}
