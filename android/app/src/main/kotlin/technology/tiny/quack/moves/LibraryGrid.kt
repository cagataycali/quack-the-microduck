package technology.tiny.quack.moves

import android.text.format.DateUtils
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Unavailable
import technology.tiny.quack.kit.GalleryFilter
import technology.tiny.quack.kit.GalleryMove
import technology.tiny.quack.kit.MovesLibrary
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.reduceMotion

/** A row of the grid as wide as the page. */
internal fun LazyGridScope.row(key: String, content: @Composable LazyGridItemScope.() -> Unit) = item(key, { GridItemSpan(maxLineSpan) }, "row", content)

/** The public library: a large row of featured moves, then every move that fits the filter. */
internal fun LazyGridScope.library(library: MovesLibrary, stage: FilmStage, plays: Boolean, big: Boolean, open: (GalleryMove) -> Unit) {
    val f = library.filter
    val gallery = library.gallery
    row("library") {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            MovesHeading("Library", detail = library.count())
            LibraryFilters(library, Modifier.bleed(Theme.edge))
        }
    }
    val trouble = library.trouble
    if (trouble != null) row("trouble") {
        Retry(gallery?.let { "$trouble Showing the gallery of ${ago(it.fetched.toEpochMilli())}." } ?: trouble, "wifi.exclamationmark", library.loading) { library.refresh() }
    } else if (gallery?.stale == true) row("stale") {
        MoveNote("The gallery cannot be reached now. This is the last one the dashboard saw.", sign = "clock.arrow.circlepath", bad = false)
    }
    fun tiles(place: String, moves: List<GalleryMove>) = items(moves, { "$place ${it.id}" }, contentType = { "move" }) { move ->
        MoveTile(move, "$place ${move.id}", stage, plays, library, Modifier.animateItem()) { open(move) }
    }
    when {
        // A search and two of the filters ask the Hub themselves, so they work without the gallery.
        gallery == null && f.text.length < 3 && !f.seated && !f.official -> if (trouble == null) items(6, { "waiting $it" }, contentType = { "waiting" }) { WaitingTile() }
        f.seated -> { tiles("sitting", library.sitting); row("further") { Further(library) } }
        else -> {
            if (f.official) {
                val set = library.official
                if (library.officials.isNotEmpty()) {
                    row("set") { Under("Made for every duck") }
                    tiles("official", library.officials)
                    if (library.shown.isNotEmpty()) row("more official") { Under("More by Pollen Robotics") }
                } else if (set.loading) row("official waits") { Busy() }
                set.trouble?.let { row("official trouble") { Retry(it) { library.openOfficial() } } }
            }
            // Pollen's own order starts with its favourites, so they get the large row.
            val star = if (f.isPlain && !big) library.shown.take(6) else emptyList()
            if (star.isNotEmpty()) row("featured") { Featured(star, library, stage, plays, open) }
            tiles("shown", library.shown.drop(star.size))
            if (f.text.length > 2) {
                val search = library.hub
                if (library.found.isNotEmpty()) row("hub") { Under("More on Hugging Face") }
                tiles("hub", library.found)
                when {
                    search.trouble != null -> row("hub trouble") { Retry(search.trouble!!) { library.moreFound() } }
                    search.loading -> row("hub waits") { Busy("Searching Hugging Face…") }
                    search.more -> row("hub more") { More("Show more") { library.moreFound() } }
                    library.shown.isEmpty() && library.found.isEmpty() -> row("nothing") { Nothing(library) }
                }
            } else if (library.shown.isEmpty() && (!f.official || library.officials.isEmpty() && !library.official.loading)) row("nothing") { Nothing(library) }
        }
    }
}
private fun MovesLibrary.count(): String = when {
    gallery == null -> ""
    filter.seated -> "${sitting.size}"
    filter.official -> "${officials.size + shown.size}"
    else -> "${shown.size}"
}
/** "yesterday", "3 days ago" */
private fun ago(at: Long): String = DateUtils.getRelativeTimeSpanString(at, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString().replaceFirstChar(Char::lowercase)

@Composable
private fun Featured(moves: List<GalleryMove>, library: MovesLibrary, stage: FilmStage, plays: Boolean, open: (GalleryMove) -> Unit) {
    val list = rememberLazyListState()
    LazyRow(
        Modifier.bleed(Theme.edge), list, PaddingValues(horizontal = Theme.edge), horizontalArrangement = Arrangement.spacedBy(14.dp),
        flingBehavior = rememberSnapFlingBehavior(list, SnapPosition.Start),
    ) {
        items(moves, { it.id }) { move -> FeaturedCard(move, stage, plays, library, Modifier.widthIn(max = 440.dp).fillParentMaxWidth(0.92f)) { open(move) } }
    }
}

@Composable
private fun Under(text: String) = Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Busy(text: String = "") = Column(Modifier.fillMaxWidth().padding(12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
    LoadingIndicator(color = Theme.green)
    if (text.isNotEmpty()) Text(text, style = MaterialTheme.typography.bodyMedium, color = Theme.sub)
}

/** What it loads goes on when the button scrolls away. */
@Composable
private fun More(title: String, act: suspend () -> Unit) = Box(Modifier.fillMaxWidth(), Alignment.Center) { SoftButton(title) { AppModel.shared.scope.launch { act() } } }

@Composable
private fun Retry(why: String, sign: String = "exclamationmark.triangle.fill", loading: Boolean = false, act: suspend () -> Unit) =
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        MoveNote(why, sign = sign)
        if (loading) CircularProgressIndicator(color = Theme.green) else More("Try again", act)
    }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Further(library: MovesLibrary) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
    val looked = library.further.rows.size
    Text(
        if (looked == 0) "Only a move's own page says how it starts, so Quack looks through them." else "Looked through $looked moves so far.",
        style = MaterialTheme.typography.bodyMedium, color = Theme.sub, textAlign = TextAlign.Center,
    )
    library.further.trouble?.let { MoveNote(it) }
    if (library.further.loading) LoadingIndicator(color = Theme.green)
    else if (library.further.more || looked == 0 || library.further.trouble != null) More("Look through more") { library.lookFurther() }
}

@Composable
private fun Nothing(library: MovesLibrary) {
    val none = library.filter.saved && library.saved.isEmpty()
    // It fills what it gets, and in a list that has no end.
    Box(Modifier.fillMaxWidth().height(340.dp)) {
        Unavailable(
            if (none) "No bookmarks yet" else "No matching move", if (library.filter.saved) "bookmark.fill" else "magnifyingglass",
            text = if (none) "Hold a move or open it to bookmark it on this phone." else "Try other words, or show every move again.",
        ) { if (!library.filter.isPlain) SoftButton("Clear filters") { library.filter = GalleryFilter() } }
    }
}

/** Where a move will be. */
@Composable
private fun WaitingTile() {
    val still = reduceMotion()
    val breath by rememberInfiniteTransition(label = "waiting").animateFloat(1f, if (still) 1f else 0.55f, infiniteRepeatable(tween(900), RepeatMode.Reverse), "breath")
    Column(Modifier.graphicsLayer { alpha = breath }.clearAndSetSemantics { contentDescription = "Opening the gallery" }, Arrangement.spacedBy(8.dp)) {
        Blank(Modifier.fillMaxWidth().aspectRatio(1.12f), RoundedCornerShape(18.dp))
        Blank(Modifier.fillMaxWidth(0.8f).height(16.dp))
        Blank(Modifier.fillMaxWidth(0.5f).height(12.dp))
    }
}
