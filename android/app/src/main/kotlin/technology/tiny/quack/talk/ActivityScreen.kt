package technology.tiny.quack.talk

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import technology.tiny.quack.app.Loading
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.Page
import technology.tiny.quack.app.Unavailable
import technology.tiny.quack.kit.Channel
import technology.tiny.quack.kit.titled
import technology.tiny.quack.kit.words
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.monospacedDigit
import technology.tiny.quack.look.symbol
import technology.tiny.quack.kit.Row as Line

/** Everything that happened lately: what people did by hand, what agents did, and what went wrong. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivityScreen() {
    val flock = LocalFlock.current
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf<List<Line>?>(null) }
    var problem by remember { mutableStateOf("") }
    var pulled by remember { mutableStateOf(false) }
    var only by rememberSaveable { mutableStateOf<Channel?>(null) }

    suspend fun load() {
        try {
            // The whole recent page each time: it is small, and lines the dashboard dropped go too.
            rows = flock.api.log().asReversed(); problem = ""
        } catch (e: CancellationException) { throw e } catch (e: Exception) { problem = e.words }
    }
    LaunchedEffect(flock) { while (true) { load(); delay(3500) } }

    Page("Activity", background = Theme.paper, actions = { Filter(only) { only = it } }) { room ->
        val shown = rows?.filter { only == null || it.channel == only?.name }
        when {
            shown == null && problem.isEmpty() -> Loading("Loading what happened…", Modifier.padding(room))
            shown == null -> Unavailable("No activity yet", "wifi.exclamationmark", text = problem, room = room)
            else -> PullToRefreshBox(pulled, { scope.launch { pulled = true; try { load() } finally { pulled = false } } }, Modifier.padding(top = room.calculateTopPadding()).fillMaxSize()) {
                if (shown.isEmpty() && problem.isEmpty()) Unavailable("Nothing here lately", "clock", text = "What people and agents do with the ducks appears here.")
                LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = room.calculateBottomPadding()), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (problem.isNotEmpty()) item("problem") {
                        Surface(Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), RoundedCornerShape(16.dp), Theme.cream, Theme.amberText) {
                            Row(Modifier.padding(14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Icon(symbol("wifi.exclamationmark"), null); Text(problem, style = MaterialTheme.typography.bodyMedium) }
                        }
                    }
                    items(shown, { it.id }) { Event(it, several = flock.about.size > 1) }
                }
            }
        }
    }
}

@Composable
private fun Filter(only: Channel?, choose: (Channel?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    fun name(channel: Channel?) = when (channel) { null -> "Everything"; Channel.chat -> "Dashboard"; else -> channel.title }
    IconButton({ open = true }, Modifier.semantics { stateDescription = name(only) }) {
        Icon(symbol("line.3.horizontal.decrease"), "Show", tint = if (only == null) Theme.ink else Theme.green)
        DropdownMenu(open, { open = false }, shape = RoundedCornerShape(16.dp), containerColor = Theme.paper) {
            for (channel in listOf(null) + Channel.entries) Choice(name(channel), channel?.symbol ?: "tray.full", chosen = only == channel) { open = false; choose(channel) }
        }
    }
}

@Composable
private fun Event(row: Line, several: Boolean) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    Column(Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
        Row(
            Modifier.combinedClickable(onLongClickLabel = "Copy", onLongClick = { open = true }, onClickLabel = "Copy") { open = true }.semantics(mergeDescendants = true) {}.padding(horizontal = 16.dp, vertical = 12.dp),
            Arrangement.spacedBy(14.dp),
        ) {
            Icon(symbol(sign(row)), null, Modifier.padding(top = 1.dp).size(20.dp), tint = tint(row))
            Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                Text(row.text, maxLines = 6, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                Text(about(row, several), color = Theme.sub, style = MaterialTheme.typography.labelMedium)
                DropdownMenu(open, { open = false }, shape = RoundedCornerShape(16.dp), containerColor = Theme.paper) {
                    Choice("Copy", "doc.on.doc") { open = false; context.copy(row.text) }
                    Choice("Share", "square.and.arrow.up") { open = false; context.share(row.text) }
                }
            }
            Text(row.time, color = Theme.sub, style = MaterialTheme.typography.labelMedium.monospacedDigit())
        }
        HorizontalDivider(Modifier.padding(start = 50.dp), color = Theme.line)
    }
}
private fun about(row: Line, several: Boolean): String = buildList {
    add(row.actor.titled); add(row.kind.titled)
    if (row.channel != "chat" && row.channel != row.actor) add(row.channel.titled)
    if (several && row.duck.isNotEmpty()) add(row.duck)
}.joinToString(" · ")
private fun sign(row: Line): String = when (row.kind) {
    "warning" -> "exclamationmark.triangle.fill"
    "stop" -> "stop.circle.fill"
    "thought" -> "lightbulb.fill"
    "user" -> "bubble.right.fill"
    "access", "settings" -> "gearshape.fill"
    else -> if (row.actor == "agent" || row.actor == "thinker") "sparkles" else "gamecontroller.fill"
}
@Composable
private fun tint(row: Line): Color = when (row.kind) { "warning" -> Theme.amberText; "stop" -> Theme.stop; "thought" -> Theme.amber; else -> Theme.green }
