package technology.tiny.quack.app

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.retain.retainRetainedValuesStoreRegistry
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * The pages of one tab above its first screen. It stays when another tab is shown.
 *
 *     val path = LocalPath.current
 *     path.push(Screen.settings)                         what NavigationLink(value:) does on iPhone
 *     path.push("dashboard") { DashboardPage() }         what NavigationLink { … } does
 *     path.back()                                        what dismiss() does
 *
 * A page keeps `rememberSaveable` and `retain { … }` until it is closed, also while a page above it or another tab is
 * shown. `remember` is forgotten then: use `retain` for what @State holds on iPhone.
 */
@Stable
class TabPath(val tab: Screen) {
    class Page internal constructor(val name: String, val screen: Screen?, val content: @Composable () -> Unit) {
        internal val id = "$name ${next++}"
        private companion object { var next = 0 }
    }
    var pages by mutableStateOf<List<Page>>(emptyList()); private set
    val screens: List<Screen> get() = pages.mapNotNull { it.screen }

    fun push(screen: Screen) = add(page(screen))
    /** `name` tells two pages apart, so a second quick tap does not open the same one twice. */
    fun push(name: String, content: @Composable () -> Unit) = add(Page(name, null, content))
    private fun add(page: Page) { if (pages.lastOrNull()?.name != page.name) pages = pages + page }
    fun back() { pages = pages.dropLast(1) }
    /** Back to the first screen of the tab. */
    fun home() { pages = emptyList() }
    /** Only this screen, for whoever comes from outside. Already on top, it stays as it is. */
    fun show(screen: Screen) { if (pages.lastOrNull()?.screen != screen) pages = listOf(page(screen)) }
    internal fun restore(screens: List<Screen>) { pages = screens.map(::page) }
    private fun page(screen: Screen) = Page(screen.name, screen) { screen.View() }
}

val LocalPath = staticCompositionLocalOf<TabPath> { error("Only inside a TabStack") }
/** How many pages lie below this one. Zero on the first screen of a tab. */
internal val LocalDepth = compositionLocalOf { 0 }

/** A tab's navigation, with its first screen as the content. Every tab's screen starts with it. */
@Composable
fun TabStack(tab: Screen, content: @Composable () -> Unit) {
    val path = AppModel.shared.path(tab)
    CompositionLocalProvider(LocalPath provides path) { Pages(path, content) }
}

/** One page of a stack with its place in it. Null is the first screen of the tab. */
private data class Spot(val page: TabPath.Page?, val depth: Int) { val id: String get() = page?.id ?: "first" }

@Composable
private fun Pages(path: TabPath, first: @Composable () -> Unit) {
    val pages = path.pages
    val top = Spot(pages.lastOrNull(), pages.size)
    val seek = remember { SeekableTransitionState(top) }
    val transition = rememberTransition(seek, label = "pages")
    val saved = rememberSaveableStateHolder()
    val kept = retainRetainedValuesStoreRegistry()

    // While the finger is on the edge of the screen, the page below already shows.
    var pulled by remember { mutableFloatStateOf(0f) }
    var pulling by remember { mutableStateOf(false) }
    PredictiveBackHandler(pages.isNotEmpty()) { progress ->
        try {
            progress.collect { pulled = it.progress; pulling = true }
            path.back()
        } finally { pulling = false }
    }
    if (pulling && pages.isNotEmpty()) {
        val below = Spot(pages.getOrNull(pages.size - 2), pages.size - 1)
        LaunchedEffect(pulled) { seek.seekTo(pulled, below) }
    } else LaunchedEffect(top) {
        if (seek.currentState != top) seek.animateTo(top) else {
            // The person changed their mind: the page comes back from where the finger left it.
            val length = transition.totalDurationNanos / 1_000_000
            animate(seek.fraction, 0f, animationSpec = tween((seek.fraction * length).toInt())) { value, _ ->
                launch { if (value > 0) seek.seekTo(value) else seek.snapTo(top) }
            }
        }
    }
    // What a closed page remembered goes once it is out of sight.
    val seen = remember { mutableSetOf<String>() }
    LaunchedEffect(transition.isRunning, pages) {
        if (transition.isRunning || pulling) return@LaunchedEffect
        val open = pages.mapTo(mutableSetOf("first")) { it.id }
        for (id in seen - open) { saved.removeState(id); kept.clearChild(id) }
        seen.retainAll(open); seen += open
    }

    transition.AnimatedContent(transitionSpec = { turn() }, contentKey = Spot::id) { spot ->
        // A shadow while it moves, because both pages have the same colour.
        Box(if (spot.depth > 0 && (transition.isRunning || pulling)) Modifier.shadow(16.dp, RoundedCornerShape(28.dp), clip = true) else Modifier) {
            CompositionLocalProvider(LocalDepth provides spot.depth) {
                saved.SaveableStateProvider(spot.id) { kept.LocalRetainedValuesStoreProvider(spot.id) { if (spot.page == null) first() else spot.page.content() } }
            }
        }
    }
}

private fun AnimatedContentTransitionScope<Spot>.turn(): ContentTransform {
    val deeper = targetState.depth >= initialState.depth
    val shift = 96
    return ContentTransform(
        targetContentEnter = if (deeper) slideInHorizontally(tween(LENGTH, easing = FastOutSlowInEasing)) { shift * 2 } + fadeIn(tween(LENGTH / 3, 40))
            else scaleIn(tween(LENGTH), 0.98f),
        initialContentExit = if (deeper) slideOutHorizontally(tween(LENGTH, easing = FastOutSlowInEasing)) { -shift }
            // Smaller first and gone last, so that the page can still be read while the finger decides.
            else scaleOut(tween(LENGTH), 0.88f) + slideOutHorizontally(tween(LENGTH)) { it / 5 } + fadeOut(tween(LENGTH / 3, LENGTH * 2 / 3)),
        targetContentZIndex = targetState.depth.toFloat(),
        sizeTransform = null,
    )
}
private const val LENGTH = 320
