package technology.tiny.quack.runs

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Args
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.LocalPath
import technology.tiny.quack.app.Page
import technology.tiny.quack.app.Question
import technology.tiny.quack.app.Unavailable
import technology.tiny.quack.app.low
import technology.tiny.quack.app.windowSize
import technology.tiny.quack.kit.API
import technology.tiny.quack.kit.CareWords
import technology.tiny.quack.kit.Run
import technology.tiny.quack.kit.RunShelf
import technology.tiny.quack.kit.Runs
import technology.tiny.quack.kit.tidy
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol
import technology.tiny.quack.moves.Blank
import technology.tiny.quack.moves.MenuChip
import technology.tiny.quack.moves.MoveNote
import technology.tiny.quack.moves.SearchField
import technology.tiny.quack.moves.SoftButton
import technology.tiny.quack.moves.listed

private enum class RunSheet { settings, sync, export }

/** Everything the ducks did, recorded: find a run, look at it again, say how it went, and share it for training. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RunsScreen() {
    val flock = LocalFlock.current
    val path = LocalPath.current
    val scope = rememberCoroutineScope()
    val shelf = retain(flock) { RunShelf(flock.api) }
    val list = rememberLazyListState()
    val low = windowSize().low
    var text by rememberSaveable { mutableStateOf("") }
    var sheet by remember { mutableStateOf<RunSheet?>(null) }
    var sure by remember { mutableStateOf<Run?>(null) }
    val open = { run: Run -> path.push("run ${run.id}") { RunPage(shelf, run) } }

    val life = LocalLifecycleOwner.current
    LaunchedEffect(shelf, life) {
        if (shelf.info == null) API.tidy()
        life.repeatOnLifecycle(Lifecycle.State.STARTED) {
            // New runs arrive while somebody drives.
            while (true) { shelf.refresh(); picture(shelf, open) { sheet = it }; delay(6000) }
        }
    }
    LaunchedEffect(shelf, text) {
        if (shelf.filter.text == text) return@LaunchedEffect
        delay(250)
        shelf.choose(shelf.filter.copy(text = text))
    }

    val field: @Composable (Modifier) -> Unit = { SearchField(text, "What it did, or what you wrote", it) { new -> text = new } }
    Page("Runs", actions = { More(shelf) { sheet = it } }, top = { if (!low) field(Modifier.padding(horizontal = Theme.edge).padding(bottom = 8.dp)) }) { room ->
        val side = LocalLayoutDirection.current
        val pull = rememberPullToRefreshState()
        var pulled by remember { mutableStateOf(false) }
        PullToRefreshBox(
            pulled, { scope.launch { pulled = true; try { shelf.refresh() } finally { pulled = false } } }, Modifier.fillMaxSize(), pull, Alignment.TopCenter,
            indicator = { PullToRefreshDefaults.Indicator(pull, pulled, Modifier.align(Alignment.TopCenter).padding(top = room.calculateTopPadding()), containerColor = Theme.paper, color = Theme.green) },
        ) {
            val days = remember(shelf.runs, shelf.filter) { shelf.days() }
            LazyColumn(
                Modifier.fillMaxSize(), list, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp),
                contentPadding = PaddingValues(room.calculateStartPadding(side) + Theme.edge, room.calculateTopPadding() + 4.dp, room.calculateEndPadding(side) + Theme.edge, room.calculateBottomPadding() + 24.dp),
            ) {
                if (low) part("search") { field(Modifier.padding(bottom = 8.dp)) }
                // Its place is there from the start: something that comes in above later would push the list out of sight.
                part("state") { shelf.info?.let { info -> RunState(info) { sheet = RunSheet.settings } } ?: Blank(Modifier.fillMaxWidth().height(80.dp), RoundedCornerShape(Theme.radius)) }
                part("filters") { RunFilters(shelf) }
                shelf.trouble?.let { why ->
                    part("trouble") {
                        Column(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                            MoveNote(why)
                            SoftButton("Try again") { scope.launch { shelf.refresh(); shelf.search() } }
                        }
                    }
                }
                for (day in days) {
                    part("day ${day.date}") { Text(dayName(day.date), Modifier.fillMaxWidth().padding(start = 16.dp, top = 16.dp, bottom = 6.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall, color = Theme.green) }
                    itemsIndexed(day.runs, { _, run -> run.id }, { _, _ -> "run" }) { at, run ->
                        val top = if (at == 0) Theme.radius else 6.dp; val bottom = if (at == day.runs.lastIndex) Theme.radius else 6.dp
                        RunItem(run, shelf, RoundedCornerShape(top, top, bottom, bottom), Modifier.widthIn(max = 720.dp).animateItem(), { open(run) }) { sure = run }
                    }
                }
                when {
                    shelf.info == null && shelf.trouble == null -> part("first") { Box(Modifier.fillMaxWidth().height(260.dp), Alignment.Center) { CircularProgressIndicator(color = Theme.green) } }
                    shelf.hasMore && shelf.trouble == null -> part("more") {
                        // Its place at the end of the list asks for the next page, and again when that one had nothing to show.
                        LaunchedEffect(shelf.runs.size) { shelf.more(); shelf.search() }
                        Box(Modifier.fillMaxWidth().padding(20.dp), Alignment.Center) { CircularProgressIndicator(color = Theme.green) }
                    }
                    shelf.shown.isEmpty() && !shelf.loading && shelf.trouble == null -> part("empty") { Empty(shelf, { sheet = RunSheet.settings }) { text = ""; scope.launch { shelf.choose(RunShelf.Filter()) } } }
                }
            }
        }
    }
    when (sheet) {
        RunSheet.settings -> RunSettings(shelf) { sheet = null }
        RunSheet.sync -> SyncSheet(shelf.api, RunScope(shelf)) { sheet = null }
        RunSheet.export -> ExportSheet(shelf.api, RunScope(shelf)) { sheet = null }
        null -> {}
    }
    sure?.let { run ->
        Question("Delete this run?", "“${run.name}” is deleted from the dashboard with its pictures, video and sound. It cannot be brought back.", "Delete", { sure = null }, danger = true) {
            AppModel.shared.attempt { shelf.delete(run.id); "The run is deleted" }
        }
    }
}
private fun LazyListScope.part(key: String, content: @Composable LazyItemScope.() -> Unit) = item(key, "part") { Box(Modifier.widthIn(max = 720.dp)) { this@item.content() } }

/** For pictures: `--es run first|video|<id>` opens a run and `runsheet settings|sync|export` a sheet. */
private var pictured = false
private fun picture(shelf: RunShelf, open: (Run) -> Unit, show: (RunSheet) -> Unit) {
    if (pictured) return
    pictured = true
    Args.string("run")?.let { id ->
        when (id) { "first" -> shelf.runs.firstOrNull(); "video" -> shelf.runs.firstOrNull { it.images > 0 && it.seconds > 3 }; else -> shelf.runs.firstOrNull { it.id == id } }?.let(open)
    }
    Args.string("runsheet")?.let { name -> RunSheet.entries.firstOrNull { it.name == name }?.let(show) }
}

@Composable
private fun More(shelf: RunShelf, show: (RunSheet) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val any = (shelf.info?.count ?: 0) > 0
    Box {
        IconButton({ open = true }) { Icon(symbol("ellipsis"), "More") }
        DropdownMenu(open, { open = false }, shape = RoundedCornerShape(16.dp), containerColor = Theme.paper) {
            DropdownMenuItem({ Text(if (shelf.filter.isWide) "Export all runs" else "Export these runs") }, { open = false; show(RunSheet.export) }, enabled = any, leadingIcon = { Icon(symbol("square.and.arrow.up"), null) })
            if (shelf.info?.canSync == true) DropdownMenuItem({ Text("Send to Hugging Face") }, { open = false; show(RunSheet.sync) }, enabled = any, leadingIcon = { Icon(symbol("arrow.triangle.2.circlepath"), null) })
            DropdownMenuItem({ Text("Recording settings") }, { open = false; show(RunSheet.settings) }, leadingIcon = { Icon(symbol("record.circle"), null) })
        }
    }
}

@Composable
private fun RunFilters(shelf: RunShelf) {
    val flock = LocalFlock.current
    // The choice goes on when the row scrolls away.
    fun set(change: RunShelf.Filter.() -> RunShelf.Filter) { flock.scope.launch { shelf.choose(shelf.filter.change()) } }
    val f = shelf.filter
    @Composable
    fun chip(title: String, sign: String, now: String, all: List<String>, name: (String) -> String, choose: (String) -> Unit) =
        MenuChip(if (now.isEmpty()) title else name(now), sign, now.isNotEmpty(), now, listOf("") + all, { if (it.isEmpty()) "All" else name(it) }, choose)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), Arrangement.spacedBy(8.dp)) {
        chip("Duck", "bird", f.duck, shelf.info?.ducks.orEmpty(), flock::called) { set { copy(duck = it) } }
        chip("Outcome", "hand.thumbsup.fill", f.outcome, RunRating.entries.map { it.name }, { RunRating.of(it).title }) { set { copy(outcome = it) } }
        chip("Started by", "person.fill", f.source, shelf.sources, ::starter) { set { copy(source = it) } }
    }
}

@Composable
private fun Empty(shelf: RunShelf, settings: () -> Unit, clear: () -> Unit) = Box(Modifier.fillMaxWidth().height(380.dp)) {
    val on = shelf.info?.enabled == true
    if (shelf.filter.isEmpty) Unavailable(
        "No runs yet", "film.stack", text = if (on) "Drive a duck or play a move. The run appears here to look at again and rate." else "Recording is off. Turn it on, and everything the ducks do is kept here.",
    ) { if (!on) SoftButton("Recording settings", onClick = settings) }
    else Unavailable("No run fits", "magnifyingglass") { SoftButton("Show all runs", onClick = clear) }
}

/** Whether it records, and what that takes. */
@Composable
private fun RunState(info: Runs, open: () -> Unit) {
    val flock = LocalFlock.current
    val ducks = info.active.map(flock::called)
    val color = when { info.error.isNotEmpty() -> Theme.amber; ducks.isNotEmpty() -> MaterialTheme.colorScheme.error; info.enabled -> Theme.green; else -> Theme.sub }
    Surface(open, Modifier.fillMaxWidth(), shape = RoundedCornerShape(Theme.radius), color = Theme.paper, contentColor = Theme.ink) {
        Row(Modifier.padding(16.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Icon(symbol(if (info.enabled) "record.circle" else "pause.circle"), null, Modifier.size(28.dp), tint = color)
            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                Text(if (info.error.isNotEmpty()) info.error else if (ducks.isNotEmpty()) "Recording ${ducks.listed()}" else if (info.enabled) "Ready to record" else "Recording is off", style = MaterialTheme.typography.titleMedium)
                Text("${info.count} ${if (info.count == 1) "run" else "runs"} · ${CareWords.size(info.bytes)} used · ${CareWords.size(info.free)} free", style = MaterialTheme.typography.bodyMedium, color = Theme.sub)
            }
            Icon(symbol("slider.horizontal.3"), "Recording settings", tint = Theme.green)
        }
    }
}

/** One run of the list. A swipe to the right says that it went well, one to the left deletes it; holding it shows every choice. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RunItem(run: Run, shelf: RunShelf, shape: RoundedCornerShape, modifier: Modifier, open: () -> Unit, delete: () -> Unit) {
    val scope = rememberCoroutineScope()
    val swipe = rememberSwipeToDismissBoxState()
    var menu by remember { mutableStateOf(false) }
    fun rate(rating: RunRating) = AppModel.shared.attempt {
        shelf.put(shelf.api.review(run.id, run.task, rating.name, run.note))
        "Rated: ${rating.title.lowercase()}"
    }
    SwipeToDismissBox(
        swipe, modifier = modifier,
        onDismiss = { way -> if (way == SwipeToDismissBoxValue.StartToEnd) rate(RunRating.success) else delete(); scope.launch { swipe.reset() } },
        backgroundContent = {
            val good = swipe.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            if (swipe.dismissDirection != SwipeToDismissBoxValue.Settled) Surface(Modifier.fillMaxSize(), shape, if (good) Theme.green else Theme.stop, if (good) Theme.onGreen else Color.White) {
                Box(Modifier.padding(horizontal = 22.dp), if (good) Alignment.CenterStart else Alignment.CenterEnd) { Icon(symbol(if (good) RunRating.success.sign else "trash.fill"), null) }
            }
        },
    ) {
        Surface(Modifier.fillMaxWidth(), shape, Theme.paper, Theme.ink) {
            RunRow(run, Modifier.combinedClickable(onLongClickLabel = "Rate or delete", onLongClick = { menu = true }, onClick = open))
            DropdownMenu(menu, { menu = false }, shape = RoundedCornerShape(16.dp), containerColor = Theme.paper) {
                for (one in RunRating.entries.drop(1)) DropdownMenuItem({ Text(one.title) }, { menu = false; rate(one) }, leadingIcon = { Icon(symbol(one.sign), null, tint = one.color) })
                val red = MaterialTheme.colorScheme.error
                DropdownMenuItem({ Text("Delete", color = red) }, { menu = false; delete() }, leadingIcon = { Icon(symbol("trash"), null, tint = red) })
            }
        }
    }
}
