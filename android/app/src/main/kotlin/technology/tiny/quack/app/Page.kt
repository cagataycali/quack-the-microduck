package technology.tiny.quack.app

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

/**
 * A screen with its bar at the top: a title or the duck picker, buttons, and the way back when it was pushed.
 *
 *     Page("Care", actions = { DuckPicker() }) { room -> LazyColumn(contentPadding = room) { … } }
 *
 * The content goes on under all bars. `room` is what they cover: give it to a list as `contentPadding`, or to a
 * `Modifier.padding`.
 *
 * @param large a big title that shrinks when the page scrolls, for the first screen of a tab and for long lists
 * @param leading stands where the title would, such as `DuckPicker()`
 * @param over the bar is clear and lies over a picture or a map
 * @param top a second bar below the first, such as a row of chips
 * @param bottom stays above the Stop bar, such as the ask bar
 * @param wide uses all of a tablet's width, for panes and grids. Otherwise lines stay short enough to read.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun Page(
    title: String = "",
    subtitle: String = "",
    large: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    over: Boolean = false,
    wide: Boolean = over,
    background: Color = Theme.stage,
    top: @Composable ColumnScope.() -> Unit = {},
    bottom: @Composable BoxScope.() -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    // A phone held sideways has no height to spare for a big title.
    val large = large && !windowSize().low
    val room = LocalRoom.current
    val side = LocalLayoutDirection.current
    val free = windowSize().width - room.calculateStartPadding(side) - room.calculateEndPadding(side) - LocalRail.current
    val margin = if (wide) 0.dp else ((free - 840.dp) / 2).coerceAtLeast(0.dp)
    val start = room.calculateStartPadding(side)
    val end = room.calculateEndPadding(side)
    val pushed = LocalDepth.current > 0
    val path = LocalPath.current
    val scroll = if (large) TopAppBarDefaults.exitUntilCollapsedScrollBehavior() else TopAppBarDefaults.pinnedScrollBehavior()
    val lifted by remember(scroll) { derivedStateOf { if (large) scroll.state.collapsedFraction > 0.9f else scroll.state.overlappedFraction > 0.01f } }
    val behind by animateColorAsState(if (over) background.copy(alpha = 0f) else if (lifted) Theme.paper else background, label = "bar")
    val colors = TopAppBarDefaults.topAppBarColors(
        containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent,
        navigationIconContentColor = Theme.ink, titleContentColor = Theme.ink, actionIconContentColor = Theme.ink, subtitleContentColor = Theme.sub,
    )
    val back: @Composable () -> Unit = { if (pushed) IconButton(path::back) { Icon(symbol("arrow.left"), "Back") } }
    val heading: @Composable () -> Unit = { if (leading != null) leading() else Text(title, Modifier.semantics { heading() }, maxLines = if (large) 2 else 1, overflow = TextOverflow.Ellipsis) }
    val under: (@Composable () -> Unit)? = if (subtitle.isEmpty()) null else ({ Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis) })
    val none = WindowInsets(0)
    Scaffold(
        Modifier.nestedScroll(scroll.nestedScrollConnection), containerColor = background, contentColor = Theme.ink, contentWindowInsets = none,
        topBar = {
            // With the phone held sideways a keyboard leaves room for the field and Stop, and for nothing else.
            if (isTight()) Spacer(Modifier.height(room.calculateTopPadding())) else Column(Modifier.drawBehind { drawRect(behind) }.padding(start = start, top = room.calculateTopPadding(), end = end).padding(horizontal = if (large) margin else 0.dp)) {
                // Its line has one height, so the words in it do not grow as far as everywhere else.
                LimitedText {
                    if (large) LargeFlexibleTopAppBar(heading, subtitle = under, navigationIcon = back, actions = actions, windowInsets = none, colors = colors, scrollBehavior = scroll)
                    else TopAppBar(heading, under ?: {}, navigationIcon = back, actions = actions, windowInsets = none, colors = colors, scrollBehavior = scroll)
                }
                top()
            }
        },
        bottomBar = { Box(Modifier.fillMaxWidth().then(if (over) Modifier else Modifier.background(Brush.verticalGradient(0f to background.copy(alpha = 0f), 0.25f to background.copy(alpha = 0.7f), 0.45f to background))).padding(start = start + margin, end = end + margin, bottom = room.calculateBottomPadding()), Alignment.BottomCenter, content = bottom) },
    ) { inner -> content(PaddingValues(start + margin, inner.calculateTopPadding(), end + margin, inner.calculateBottomPadding() + if (over) 0.dp else 16.dp)) }
}

/** A keyboard is open on a phone held sideways. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun isTight(): Boolean = WindowInsets.isImeVisible && windowSize().low

/**
 * A sheet from below, as tall as its content and never taller than the screen. The content closes it with
 * `close { … }`, which runs the rest once the sheet is down.
 *
 *     if (asking) Sheet({ asking = false }, "Switch motion on?") { close -> … }
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(onDismiss: () -> Unit, title: String = "", content: @Composable ColumnScope.(close: (after: () -> Unit) -> Unit) -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(onDismiss, sheetState = state, containerColor = Theme.paper, contentColor = Theme.ink) {
        Column(Modifier.navigationBarsPadding()) {
            if (title.isNotEmpty()) Text(title, Modifier.padding(horizontal = 24.dp).padding(bottom = 16.dp).semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            content { after -> scope.launch { state.hide() }.invokeOnCompletion { after() } }
        }
    }
}
