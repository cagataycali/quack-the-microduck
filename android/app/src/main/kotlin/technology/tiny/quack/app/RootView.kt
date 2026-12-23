package technology.tiny.quack.app

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.ReportDrawnWhen
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.ShortNavigationBarItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.retain.retainRetainedValuesStoreRegistry
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import technology.tiny.quack.drive.DriveSpeakerView
import technology.tiny.quack.drive.DriveScreen
import technology.tiny.quack.flock.FlockScreen
import technology.tiny.quack.home.HomeScreen
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.Mode
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol
import technology.tiny.quack.map.MapScreen
import technology.tiny.quack.onboarding.OnboardingScreen
import technology.tiny.quack.talk.TalkScreen

/**
 * What the bars of the app and of the phone cover: the status bar, a hole for the camera, the Stop bar with the tabs, the
 * keyboard. Pictures and maps go on under them; words and buttons keep this free. `Page` does it by itself.
 */
val LocalRoom = compositionLocalOf { PaddingValues() }

/** How wide the tabs beside the page are. Nothing when they are below. */
internal val LocalRail = compositionLocalOf { 0.dp }

/** The size of the window. `low` is a phone held sideways, `wide` has room for two panes. */
@Composable
fun windowSize(): DpSize = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.let { DpSize(it.width.toDp(), it.height.toDp()) } }
val DpSize.low: Boolean get() = height < 480.dp
val DpSize.wide: Boolean get() = width >= 600.dp

@Composable
fun RootView() {
    val model = AppModel.shared
    QuackTheme {
        SystemBars(hidden = false, lightSigns = Theme.isDark)
        Box(Modifier.fillMaxSize().background(Theme.stage)) {
            val flock = model.flock
            val drive = model.drive
            if (flock != null && drive != null && model.pairing == null) {
                CompositionLocalProvider(LocalFlock provides flock, LocalDrive provides drive) {
                    // Another dashboard starts with fresh screens.
                    key(flock) { Tabs(model); DriveSpeakerView() }
                }
            } else Alone(flock)
            ToastOver(model)
        }
        AskFirstView()
        LocalNetworkView()
    }
    // Tells the system, and scripts/shot.sh, that there is something to see.
    ReportDrawnWhen { model.flock.let { it == null || model.pairing != null || it.about.isNotEmpty() || it.connection == Flock.Connection.lost || it.connection == Flock.Connection.signedOut } }
}

/** A link from outside opens the onboarding over everything, perhaps while a duck walks. Stop stays. */
@Composable
private fun Alone(flock: Flock?) {
    val bars = WindowInsets.safeDrawing
    Scaffold(
        containerColor = Theme.stage, contentWindowInsets = bars,
        bottomBar = {
            if (flock.mayMove) Box(Modifier.fillMaxWidth().background(Theme.paper).windowInsetsPadding(bars.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(vertical = 6.dp), Alignment.Center) { StopButton() }
        },
    ) { room -> CompositionLocalProvider(LocalRoom provides room) { Box(Modifier.fillMaxSize().consumeWindowInsets(room)) { OnboardingScreen() } } }
}
/** Something real may be walking. */
internal val Flock?.mayMove: Boolean get() = this != null && connection != Flock.Connection.signedOut && about.any { it.mode == Mode.robot }

private class Tab(val screen: Screen, val name: String, val sign: String, val view: @Composable () -> Unit)
private val tabs = listOf(
    Tab(Screen.duck, "Duck", "bird.fill") { HomeScreen() },
    Tab(Screen.drive, "Drive", "gamecontroller.fill") { DriveScreen() },
    Tab(Screen.map, "Map", "map.fill") { MapScreen() },
    Tab(Screen.talk, "Talk", "bubble.left.and.bubble.right.fill") { TalkScreen() },
    Tab(Screen.flock, "Flock", "square.grid.2x2.fill") { FlockScreen() },
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Tabs(model: AppModel) {
    val size = windowSize()
    val inside = StopBar.isInside(model.tab, size.low)
    val typing = WindowInsets.isImeVisible
    val rail = size.wide && !inside
    if (inside) SystemBars(hidden = true, lightSigns = Theme.isDark)
    // Back first closes pages, then leads to the first tab, and only then leaves.
    BackHandler(model.tab != Screen.duck && model.path(model.tab).pages.isEmpty()) { model.tab = Screen.duck }
    fun choose(screen: Screen) { if (model.tab == screen) model.path(screen).home() else model.tab = screen }

    Row {
        if (rail) Rail(model.tab, size.low, ::choose)
        // Beside the rail the left edge is no longer the edge of the screen.
        val edges = WindowInsets.safeDrawing.only(if (rail) WindowInsetsSides.Vertical + WindowInsetsSides.End else WindowInsetsSides.Vertical + WindowInsetsSides.Horizontal)
        Scaffold(
            Modifier.weight(1f), containerColor = Theme.stage,
            contentWindowInsets = if (inside) WindowInsets.displayCutout else edges,
            bottomBar = {
                if (!inside) Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    val below = if (rail || typing) Modifier.windowInsetsPadding(edges.only(WindowInsetsSides.Bottom)) else Modifier
                    StatusBar(below.windowInsetsPadding(edges.only(if (rail) WindowInsetsSides.End else WindowInsetsSides.Horizontal)).padding(horizontal = 12.dp).padding(bottom = 8.dp))
                    // The keyboard needs the room more. Stop stays above it.
                    if (!rail && !typing) Bar(model.tab, ::choose)
                }
            },
        ) { room ->
            CompositionLocalProvider(LocalRoom provides room, LocalRail provides if (rail) 80.dp else 0.dp) { Box(Modifier.fillMaxSize().consumeWindowInsets(room)) { Shown(model.tab) } }
        }
    }
}

/** One tab at a time. The others keep what they had, and nothing in them runs. */
@Composable
private fun Shown(tab: Screen) {
    val saved = rememberSaveableStateHolder()
    val kept = retainRetainedValuesStoreRegistry()
    AnimatedContent(tab, transitionSpec = { fadeIn(tween(180, 60)) togetherWith fadeOut(tween(60)) }, label = "tabs") { shown ->
        saved.SaveableStateProvider(shown.name) { kept.LocalRetainedValuesStoreProvider(shown.name) { tabs.first { it.screen == shown }.view() } }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Bar(now: Screen, choose: (Screen) -> Unit) = LimitedText {
    ShortNavigationBar(containerColor = Theme.paper, windowInsets = WindowInsets.navigationBars.union(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))) {
        for (tab in tabs) ShortNavigationBarItem(
            now == tab.screen, { choose(tab.screen) }, { Icon(symbol(tab.sign), null) }, { Text(tab.name, maxLines = 1) },
            colors = ShortNavigationBarItemDefaults.colors(selectedIconColor = Theme.green, selectedTextColorTopIconPosition = Theme.ink, unselectedIconColor = Theme.sub, unselectedTextColor = Theme.sub, selectedIndicatorColor = Theme.mint),
        )
    }
}

@Composable
private fun Rail(now: Screen, low: Boolean, choose: (Screen) -> Unit) = LimitedText {
    NavigationRail(containerColor = Theme.paper, windowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Vertical + WindowInsetsSides.Start)) {
        Column(Modifier.weight(1f), if (low) Arrangement.SpaceEvenly else Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
            for (tab in tabs) NavigationRailItem(
                now == tab.screen, { choose(tab.screen) }, { Icon(symbol(tab.sign), null) }, label = { Text(tab.name, maxLines = 1) },
                colors = NavigationRailItemDefaults.colors(selectedIconColor = Theme.green, selectedTextColor = Theme.ink, unselectedIconColor = Theme.sub, unselectedTextColor = Theme.sub, indicatorColor = Theme.mint),
            )
        }
    }
}

/**
 * The phone's own bars while this is shown. `lightSigns` for a dark picture behind the clock; the screen that asked last
 * decides, and when it goes the one before does again.
 */
@Composable
fun SystemBars(hidden: Boolean = false, lightSigns: Boolean) {
    val window = LocalActivity.current?.window ?: return
    val wish = remember { Any() }
    DisposableEffect(hidden, lightSigns) {
        wishes += wish to (hidden to lightSigns)
        fun follow() {
            val (hide, light) = wishes.values.lastOrNull() ?: return
            WindowCompat.getInsetsController(window, window.decorView).run {
                isAppearanceLightStatusBars = !light; isAppearanceLightNavigationBars = !light
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (hide) hide(WindowInsetsCompat.Type.systemBars()) else show(WindowInsetsCompat.Type.systemBars())
            }
        }
        follow()
        onDispose { wishes -= wish; follow() }
    }
}
private val wishes = LinkedHashMap<Any, Pair<Boolean, Boolean>>()

/** What the dashboard answered, at the top, where no thumb is. A tap sends it away. */
@Composable
private fun BoxScope.ToastOver(model: AppModel) {
    val toast = model.toast
    // It still says something while it leaves.
    var last by remember { mutableStateOf(toast) }
    LaunchedEffect(toast) { if (toast != null) last = toast }
    AnimatedVisibility(
        toast != null, Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout)).padding(horizontal = 20.dp, vertical = 8.dp),
        enter = slideInVertically { -it } + fadeIn(), exit = slideOutVertically { -it } + fadeOut(),
    ) { (toast ?: last)?.let { ToastView(it, model::hush) } }
}

@Composable
fun ToastView(toast: AppModel.Toast, tap: () -> Unit = {}) {
    Surface(tap, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, shape = CircleShape, color = Theme.paper, contentColor = if (toast.bad) Theme.amberText else Theme.ink, shadowElevation = 6.dp) {
        Row(Modifier.padding(start = 14.dp, end = 18.dp, top = 11.dp, bottom = 11.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Icon(symbol(if (toast.bad) "exclamationmark.triangle.fill" else "checkmark.circle.fill"), null, tint = if (toast.bad) Theme.amberText else Theme.green)
            Text(toast.text, style = MaterialTheme.typography.labelLarge)
        }
    }
}
