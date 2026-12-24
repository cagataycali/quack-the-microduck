package technology.tiny.quack.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.min
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Args
import technology.tiny.quack.app.Card
import technology.tiny.quack.app.Floating
import technology.tiny.quack.app.LocalPath
import technology.tiny.quack.app.LocalRoom
import technology.tiny.quack.app.Page
import technology.tiny.quack.app.Screen
import technology.tiny.quack.app.low
import technology.tiny.quack.app.windowSize
import technology.tiny.quack.flock.DuckPicker
import technology.tiny.quack.flock.bigText
import technology.tiny.quack.flock.refresh
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol
import technology.tiny.quack.talk.AskBar

/** Wide enough, and wider than high: a tablet, an open foldable or a phone on its side. */
private val DpSize.pairs: Boolean get() = width >= 600.dp && width > height

/**
 * The frame of the Duck tab: a picture, and what belongs to it. Below each other on a phone held upright, beside each
 * other where there is room, so that the duck stays in sight while the rest scrolls.
 *
 * @param stage the picture, with how much of its top the bar covers
 * @param panels get a modifier that keeps them off the edges
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomePage(focus: String?, stage: @Composable (Dp, Modifier) -> Unit, panels: @Composable (Modifier) -> Unit) {
    val view = windowSize()
    val beside = view.pairs
    val big = bigText
    // With large letters, or little height, it would cover too much, so there it is a part of the page instead.
    val asksBelow = !big && !view.low
    val scroll = rememberScrollState()
    // -scrolled YES starts at the end of the page, for pictures.
    if (Args.bool("scrolled")) LaunchedEffect(scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }

    Page(
        over = true, leading = { DuckPicker(floats = true) }, actions = { HomeSigns(focus) },
        bottom = { if (!beside) HomeGround { if (asksBelow) AskBar() } },
    ) { room ->
        val side = LocalLayoutDirection.current
        val top = room.calculateTopPadding()
        val edges = Modifier.padding(start = room.calculateStartPadding(side), end = room.calculateEndPadding(side))
        val all: @Composable () -> Unit = {
            panels(Modifier.widthIn(max = 760.dp).padding(horizontal = 20.dp).fillMaxWidth())
            if (!asksBelow) AskBar(Modifier.padding(horizontal = 8.dp))
        }
        if (beside) Row(edges.fillMaxSize()) {
            // It ends above the Stop bar: feet belong on a floor one can see.
            stage(top, Modifier.weight(1f).fillMaxHeight().padding(bottom = LocalRoom.current.calculateBottomPadding()))
            Column(Modifier.width((view.width * 0.46f).coerceIn(300.dp, 460.dp))) {
                Box(Modifier.weight(1f)) {
                    Refreshing(top) { HomeStack(Modifier.fillMaxSize().verticalScroll(scroll).padding(top = top + 12.dp, bottom = 20.dp + if (asksBelow) 0.dp else room.calculateBottomPadding()), content = all) }
                    HomeRoof(top, Modifier.graphicsLayer { alpha = min(1f, scroll.value / 40.dp.toPx()) })
                }
                if (asksBelow) HomeGround { AskBar(Modifier.padding(bottom = LocalRoom.current.calculateBottomPadding())) }
            }
        } else Box(Modifier.fillMaxSize()) {
            val free = view.height - room.calculateBottomPadding()
            // One duck is as large as leaves room for its favourites and agents, so that nothing has to be scrolled for.
            val high = (if (big) free * 0.48f else if (focus == null) free * 0.6f else free - with(LocalDensity.current) { 254.dp + 56.sp.toDp() }).coerceIn(320.dp, 660.dp)
            Refreshing(top) {
                HomeStack(Modifier.fillMaxSize().verticalScroll(scroll).padding(bottom = room.calculateBottomPadding() + 20.dp)) {
                    stage(top, Modifier.widthIn(max = 760.dp).fillMaxWidth().height(high))
                    all()
                }
            }
            // What scrolls by must not make the clock hard to read.
            HomeRoof(top, Modifier.graphicsLayer { alpha = ((scroll.value - (high - top - 60.dp).toPx()) / 60.dp.toPx()).coerceIn(0f, 1f) })
        }
    }
}

/** Telemetry of the duck that is shown, and the settings. */
@Composable
private fun HomeSigns(focus: String?) {
    val path = LocalPath.current
    Floating(Modifier.padding(end = 8.dp), CircleShape) {
        Row {
            if (focus != null) IconButton({ path.push(Screen.telemetry) }) { Icon(symbol("waveform.path.ecg"), "Telemetry") }
            IconButton({ path.push(Screen.settings) }) { Icon(symbol("gearshape"), "Settings") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Refreshing(top: Dp, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val state = rememberPullToRefreshState()
    var busy by remember { mutableStateOf(false) }
    PullToRefreshBox(
        busy, { scope.launch { busy = true; try { AppModel.shared.refresh(); delay(400) } finally { busy = false } } }, Modifier.fillMaxSize(), state,
        indicator = { PullToRefreshDefaults.Indicator(state, busy, Modifier.align(Alignment.TopCenter).padding(top = top), Theme.paper, Theme.green) },
    ) { content() }
}

/** Puts things below each other. A part with nothing to say has no height and leaves no gap either. */
@Composable
private fun HomeStack(modifier: Modifier, gap: Dp = 18.dp, content: @Composable () -> Unit) = Layout(content, modifier) { all, room ->
    val parts = all.map { it.measure(room.copy(minWidth = 0, minHeight = 0)) }
    // A part that comes or goes softly takes its gap with it.
    val gaps = parts.mapIndexed { i, part -> if (i == parts.lastIndex) 0 else min(gap.roundToPx(), part.height) }
    layout(room.maxWidth, parts.sumOf { it.height } + gaps.sum()) {
        var y = 0
        parts.forEachIndexed { i, part -> part.placeRelative((room.maxWidth - part.width) / 2, y); y += part.height + gaps[i] }
    }
}

/** A calm ground for what stays at the bottom, so that the page does not show between it and the bars below. */
@Composable
private fun HomeGround(content: @Composable () -> Unit) {
    val stage = Theme.stage
    val below = LocalRoom.current.calculateBottomPadding()
    Box(
        // Never without any height, also when nothing is in it: Compose paints a gradient on an empty place black.
        Modifier.fillMaxWidth().heightIn(min = 1.dp).drawBehind {
            val above = 26.dp.toPx()
            val high = size.height + above + below.toPx()
            // It fades only above what it carries. From there on it covers all, or words of the page show between the buttons.
            drawRect(Brush.verticalGradient(0f to stage.copy(alpha = 0f), 0.6f to stage.copy(alpha = 0.8f), 1f to stage, startY = -above, endY = 0f), Offset(0f, -above), Size(size.width, high))
        },
        Alignment.BottomCenter,
    ) { content() }
}

/** Keeps the clock and the buttons readable over whatever is below them. */
@Composable
internal fun HomeRoof(top: Dp, modifier: Modifier = Modifier) =
    Spacer(modifier.fillMaxWidth().height(top + 24.dp).background(Brush.verticalGradient(0f to Theme.stage.copy(alpha = 0.92f), 0.6f to Theme.stage.copy(alpha = 0.85f), 1f to Theme.stage.copy(alpha = 0f))))

/** In the demo: that nothing here is real, and the way to a dashboard of one's own. */
@Composable
internal fun HomeDemo(modifier: Modifier = Modifier) {
    val model = AppModel.shared
    if (model.dashboard?.isDemo == true) Card(modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(symbol("sparkles"), null, tint = Theme.green)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("This is the demo", style = MaterialTheme.typography.titleMedium)
                Text("You are looking at pretend ducks. Nothing leaves this phone.", style = MaterialTheme.typography.bodyMedium, color = Theme.sub)
                ScanButton(Modifier.padding(top = 8.dp))
            }
        }
    }
}
/** The way to another dashboard. It takes the place of the one before. */
@Composable
internal fun ScanButton(modifier: Modifier = Modifier) = FilledTonalButton({ AppModel.shared.go(Screen.pair) }, modifier) {
    Icon(symbol("qrcode.viewfinder"), null)
    Text("Scan a dashboard's code", Modifier.padding(start = 10.dp))
}
