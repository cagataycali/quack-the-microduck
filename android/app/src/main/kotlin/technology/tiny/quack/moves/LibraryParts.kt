package technology.tiny.quack.moves

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import technology.tiny.quack.kit.GalleryFilter
import technology.tiny.quack.kit.GalleryMove
import technology.tiny.quack.kit.Hub
import technology.tiny.quack.kit.MovesLibrary
import technology.tiny.quack.kit.titled
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.monospacedDigit
import technology.tiny.quack.look.symbol
import technology.tiny.quack.settings.Haptic
import androidx.compose.ui.hapticfeedback.HapticFeedbackType

/** A round field for a search, with a cross that empties it. */
@Composable
fun SearchField(text: String, prompt: String, modifier: Modifier = Modifier, change: (String) -> Unit) {
    val focus = LocalFocusManager.current
    // The bar behind it turns white when the page scrolls. This tone stands out from both.
    val ground = Theme.ink.copy(alpha = 0.07f)
    TextField(
        text, change, modifier.fillMaxWidth(), singleLine = true, shape = CircleShape,
        placeholder = { Text(prompt, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(symbol("magnifyingglass"), null) },
        trailingIcon = if (text.isEmpty()) null else ({ IconButton({ change("") }) { Icon(symbol("xmark"), "Clear the search") } }),
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Text, imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions { focus.clearFocus() },
        colors = TextFieldDefaults.colors(
            focusedContainerColor = ground, unfocusedContainerColor = ground, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
            focusedLeadingIconColor = Theme.sub, unfocusedLeadingIconColor = Theme.sub, focusedPlaceholderColor = Theme.sub, unfocusedPlaceholderColor = Theme.sub, cursorColor = Theme.green,
        ),
    )
}
@Composable
internal fun LibrarySearch(library: MovesLibrary, modifier: Modifier = Modifier) =
    SearchField(library.filter.text, "Move, author or owner/repository", modifier) { library.filter = library.filter.copy(text = it) }

/** One filter: green while it is on. */
@Composable
fun PickChip(text: String, sign: String, on: Boolean, modifier: Modifier = Modifier, menu: (@Composable () -> Unit)? = null, act: () -> Unit) {
    FilterChip(
        on, act, { Text(text, style = MaterialTheme.typography.labelLarge) }, modifier, shape = CircleShape,
        leadingIcon = { Icon(symbol(sign), null, Modifier.size(FilterChipDefaults.IconSize)) }, trailingIcon = menu, border = null,
        colors = FilterChipDefaults.filterChipColors(
            Theme.paper, Theme.ink, Theme.sub, selectedContainerColor = Theme.green, selectedLabelColor = Theme.onGreen, selectedLeadingIconColor = Theme.onGreen, selectedTrailingIconColor = Theme.onGreen,
        ),
    )
}
/** A chip that opens a list to choose from. */
@Composable
fun <T> MenuChip(text: String, sign: String, on: Boolean, now: T, all: List<T>, name: (T) -> String, choose: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        PickChip(text, sign, on, menu = { Icon(symbol("chevron.down"), null, Modifier.size(FilterChipDefaults.IconSize)) }) { open = true }
        DropdownMenu(open, { open = false }, shape = RoundedCornerShape(16.dp), containerColor = Theme.paper) {
            for (one in all) DropdownMenuItem({ Text(name(one)) }, { open = false; choose(one) }, trailingIcon = if (one == now) ({ Icon(symbol("checkmark"), "Chosen", tint = Theme.green) }) else null)
        }
    }
}

/** The filters worth a tap, with order and event in menus. */
@Composable
internal fun LibraryFilters(library: MovesLibrary, modifier: Modifier = Modifier) {
    val f = library.filter
    fun set(new: GalleryFilter) { library.filter = new }
    fun gear(one: GalleryFilter.Gear) = set(f.copy(gear = if (f.gear == one) null else one))
    fun event(name: String) = if (name.isEmpty()) "Every event" else name.replace("-", " ").titled
    Haptic(HapticFeedbackType.SegmentTick, f.gear)
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Theme.edge), Arrangement.spacedBy(8.dp)) {
        MenuChip(f.order.title, "arrow.up.arrow.down", f.order != GalleryFilter.Order.featured, f.order, GalleryFilter.Order.entries, { it.title }) { set(f.copy(order = it)) }
        PickChip("Official", "checkmark.seal.fill", f.official) { set(f.copy(official = !f.official)) }
        PickChip("Walks", "figure.walk", f.gear == GalleryFilter.Gear.feet) { gear(GalleryFilter.Gear.feet) }
        PickChip("Rolls", "figure.skating", f.gear == GalleryFilter.Gear.rollers) { gear(GalleryFilter.Gear.rollers) }
        PickChip("Starts sitting", "chair.fill", f.seated) { set(f.copy(seated = !f.seated)) }
        PickChip("Bookmarks", "bookmark.fill", f.saved) { set(f.copy(saved = !f.saved)) }
        PickChip("With film", "film", f.filmed) { set(f.copy(filmed = !f.filmed)) }
        if (library.events.isNotEmpty()) MenuChip(if (f.event.isEmpty()) "Event" else event(f.event), "trophy", f.event.isNotEmpty(), f.event, listOf("") + library.events, ::event) { set(f.copy(event = it)) }
        PickChip("Changed hardware", "slider.horizontal.3", f.gear == GalleryFilter.Gear.modified) { gear(GalleryFilter.Gear.modified) }
    }
}

/** A card that opens a move, and shows what else can be done with it when it is held. */
@Composable
private fun Pressable(move: GalleryMove, library: MovesLibrary, modifier: Modifier, shape: RoundedCornerShape, open: () -> Unit, content: @Composable () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val web = LocalUriHandler.current
    Box(modifier) {
        Box(Modifier.clip(shape).combinedClickable(onLongClickLabel = "Bookmark or share", onLongClick = { menu = true }, onClick = open)) { content() }
        DropdownMenu(menu, { menu = false }, shape = RoundedCornerShape(16.dp), containerColor = Theme.paper) {
            val saved = move.repo in library.saved
            DropdownMenuItem({ Text(if (saved) "Remove bookmark" else "Bookmark") }, { menu = false; library.toggleSaved(move.repo) }, leadingIcon = { Icon(symbol(if (saved) "bookmark.slash" else "bookmark.fill"), null) })
            // The moves of the demo flock are invented, so they have no page.
            if (!library.flock.api.dashboard.isDemo) {
                DropdownMenuItem({ Text("Page on Hugging Face") }, { menu = false; web.openUri(Hub.page(move.repo).toString()) }, leadingIcon = { Icon(symbol("safari"), null) })
                DropdownMenuItem({ Text("Share…") }, { menu = false; context.share(Hub.page(move.repo).toString()) }, leadingIcon = { Icon(symbol("square.and.arrow.up"), null) })
            }
        }
    }
}

@Composable
internal fun FeaturedCard(move: GalleryMove, stage: FilmStage, plays: Boolean, library: MovesLibrary, modifier: Modifier, open: () -> Unit) {
    val id = "star ${move.id}"
    val now = stage.follow(id)
    Pressable(move, library, modifier.onStage(stage, id), RoundedCornerShape(24.dp), open) {
        Surface(color = Theme.paper, contentColor = Theme.ink) {
            Column(Modifier.clearAndSetSemantics { contentDescription = "${move.title} by ${move.author}"; stateDescription = move.about }) {
                FilmView(move.clip, plays && now, Modifier.fillMaxWidth().aspectRatio(16f / 9), width = 1100, name = move.title)
                Column(Modifier.padding(16.dp), Arrangement.spacedBy(4.dp)) {
                    Text(move.title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    // Two lines are kept, so all cards are equally tall.
                    Text(move.about.ifEmpty { "by ${move.author}" }, style = MaterialTheme.typography.bodyMedium, color = Theme.sub, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
internal fun MoveTile(move: GalleryMove, id: String, stage: FilmStage, plays: Boolean, library: MovesLibrary, modifier: Modifier, open: () -> Unit) {
    val now = stage.follow(id)
    val saved = move.repo in library.saved
    Pressable(move, library, modifier.onStage(stage, id), RoundedCornerShape(18.dp), open) {
        val facts = listOfNotNull(if (move.rollers) "Needs rollers" else null, if (move.likes > 0) "${move.likes} likes" else null, if (saved) "Bookmarked" else null).joinToString(", ")
        Column(Modifier.clearAndSetSemantics { contentDescription = "${move.title} by ${move.author}"; if (facts.isNotEmpty()) stateDescription = facts }, Arrangement.spacedBy(8.dp)) {
            Box(Modifier.fillMaxWidth().aspectRatio(1.12f).clip(RoundedCornerShape(18.dp))) {
                FilmView(move.clip, plays && now, Modifier.matchParentSize(), name = move.title)
                if (move.rollers) FilmTag("Rolls", "figure.skating", Modifier.align(Alignment.BottomStart).padding(8.dp))
                if (saved) Surface(Modifier.align(Alignment.TopEnd).padding(8.dp), CircleShape, Theme.pane, Theme.amber) { Icon(symbol("bookmark.fill"), null, Modifier.padding(6.dp).size(16.dp)) }
            }
            Column(Modifier.padding(start = 2.dp, end = 2.dp, bottom = 4.dp), Arrangement.spacedBy(2.dp)) {
                Text(move.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(move.author, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = Theme.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (move.likes > 0) {
                        Icon(symbol("heart.fill"), null, Modifier.padding(start = 6.dp).size(13.dp), tint = Theme.sub)
                        Spacer(Modifier.width(3.dp))
                        Text("${move.likes}", style = MaterialTheme.typography.bodySmall.monospacedDigit(), color = Theme.sub, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}
