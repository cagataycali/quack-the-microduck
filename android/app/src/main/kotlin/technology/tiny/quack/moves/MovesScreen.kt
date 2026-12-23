package technology.tiny.quack.moves

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import technology.tiny.quack.app.Args
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.LocalPath
import technology.tiny.quack.app.Page
import technology.tiny.quack.app.low
import technology.tiny.quack.app.wide
import technology.tiny.quack.app.windowSize
import technology.tiny.quack.flock.DuckPicker
import technology.tiny.quack.kit.GalleryFilter
import technology.tiny.quack.kit.KnownMove
import technology.tiny.quack.kit.MovesLibrary
import technology.tiny.quack.kit.chosen
import technology.tiny.quack.kit.origin
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.monospacedDigit

/** What the ducks can do, and everything they could learn. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MovesScreen() {
    val flock = LocalFlock.current
    val path = LocalPath.current
    val library = remember(flock) { MovesLibrary.of(flock) }
    val scope = rememberCoroutineScope()
    val stage = remember { FilmStage(scope) }
    val list = rememberLazyGridState()
    val size = windowSize()
    val big = LocalDensity.current.fontScale > 1.5f
    val open = { topic: MoveTopic -> path.push("move " + topic.id) { MovePage(topic, library) } }

    LaunchedEffect(library) { library.open() }
    LaunchedEffect(library, library.filter.official) { if (library.filter.official) library.openOfficial() }
    LaunchedEffect(library, library.filter.seated) { if (library.filter.seated && library.further.rows.isEmpty()) library.lookFurther() }
    LifecycleResumeEffect(stage) { stage.open = true; onPauseOrDispose { stage.open = false } }
    // What was typed stays readable, and the keyboard gets out of the way of what it found.
    val focus = LocalFocusManager.current
    LaunchedEffect(list) { snapshotFlow { list.isScrollInProgress && list.lastScrolledForward }.collect { if (it) focus.clearFocus() } }
    if (Args.string("screen") == "moves") LaunchedEffect(Unit) { picture(library, open) { list.scrollToItem(it) } }

    // Sideways there is no room for a field that always stays.
    val field: @Composable (Modifier) -> Unit = { LibrarySearch(library, it) }
    Page("Moves", actions = { DuckPicker() }, top = { if (!size.low) field(Modifier.padding(horizontal = Theme.edge).padding(bottom = 8.dp)) }) { room ->
        val side = LocalLayoutDirection.current
        val pull = rememberPullToRefreshState()
        var pulled by remember { mutableStateOf(false) }
        PullToRefreshBox(
            pulled, { scope.launch { pulled = true; try { library.refresh() } finally { pulled = false } } }, Modifier.fillMaxSize(), pull,
            indicator = { PullToRefreshDefaults.Indicator(pull, pulled, Modifier.align(Alignment.TopCenter).padding(top = room.calculateTopPadding()), containerColor = Theme.paper, color = Theme.green) },
        ) {
            val plays = filmsPlay(technology.tiny.quack.look.reduceMotion())
            LazyVerticalGrid(
                GridCells.Adaptive(if (big) 300.dp else if (size.wide) 190.dp else 158.dp), Modifier.fillMaxSize(), list,
                PaddingValues(room.calculateStartPadding(side) + Theme.edge, room.calculateTopPadding() + 8.dp, room.calculateEndPadding(side) + Theme.edge, room.calculateBottomPadding() + 24.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (size.low) row("search") { field(Modifier) }
                library.teaching?.let { lesson -> row("lesson") { LessonNotice(lesson) { open(MoveTopic.Published(library.card(lesson.policy))) } } }
                // While somebody searches, the library is what they mean.
                if (library.filter.text.isEmpty()) row("known") { KnownMoves(library, open) }
                library(library, stage, plays, big) { open(MoveTopic.Published(it)) }
            }
        }
    }
}

/** A heading as large as the lists below it. */
@Composable
fun MovesHeading(title: String, modifier: Modifier = Modifier, detail: String = "") {
    Row(modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        Text(title, Modifier.alignByBaseline().weight(1f, fill = false).semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
        if (detail.isNotEmpty()) Text(detail, Modifier.alignByBaseline(), style = MaterialTheme.typography.bodyLarge.monospacedDigit(), color = Theme.sub)
    }
}

/**
 * For pictures: `--es moves.known <number>` opens a move the duck knows, `moves.open <owner/repository>` one of the library,
 * `moves.search <words>`, `moves.show library`, and `moves.filter official|seated|rollers|saved`.
 */
private suspend fun picture(library: MovesLibrary, open: (MoveTopic) -> Unit, scroll: suspend (Int) -> Unit) {
    if (jumped) return
    jumped = true
    val flock = library.flock
    Args.string("moves.search")?.let { library.filter = library.filter.copy(text = it) }
    snapshotFlow { flock.chosen.firstOrNull()?.moves.orEmpty().isNotEmpty() && (library.gallery != null || library.trouble != null) }.first { it }
    when (Args.string("moves.filter")) {
        "official" -> library.filter = library.filter.copy(official = true)
        "seated" -> library.filter = library.filter.copy(seated = true)
        "rollers" -> library.filter = library.filter.copy(gear = GalleryFilter.Gear.rollers)
        "saved" -> library.filter = library.filter.copy(saved = true)
    }
    if (Args.string("moves.show") == "library") { delay(300); scroll(1) }
    Args.string("moves.open")?.let { id ->
        val card = library.gallery?.moves?.firstOrNull { it.id == id } ?: runCatching { library.policies(id).firstOrNull() }.getOrNull()?.let(library::card)
        if (card != null) open(MoveTopic.Published(card))
    }
    Args.string("moves.known")?.toIntOrNull()?.let { at -> KnownMove.all(flock.chosen).getOrNull(at)?.let { open(library.topic(it)) } }
}
private var jumped = false

/** The page of a move a duck knows. */
fun MovesLibrary.topic(known: KnownMove): MoveTopic {
    val origin = known.move.origin ?: return MoveTopic.Own(known)
    // The gallery knows more about it, such as its author's likes; the name stays the one the duck uses.
    gallery?.moves?.firstOrNull { it.repo == origin.id.substringBefore('#') }?.let { return MoveTopic.Published(it.copy(id = origin.id, title = known.move.label)) }
    return technology.tiny.quack.kit.GalleryMove(known.move, clip(origin.id.substringBefore('#')))?.let(MoveTopic::Published) ?: MoveTopic.Own(known)
}
