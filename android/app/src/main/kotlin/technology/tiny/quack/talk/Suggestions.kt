package technology.tiny.quack.talk

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.windowSize
import technology.tiny.quack.kit.Chip
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.SteadyChips
import technology.tiny.quack.kit.chosen
import technology.tiny.quack.kit.clearChips
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.reduceMotion

/**
 * What can be asked now. The agents change it while they work; until they do, a few things that always fit stand here.
 * A tap sends it; holding it down shows all of its words and lets you change them first.
 */
@Composable
internal fun Suggestions(edit: () -> Unit) {
    val model = AppModel.shared
    val chat = model.chat
    val flock = LocalFlock.current
    val scope = rememberCoroutineScope()
    val steady = remember(flock) { SteadyChips(scope) }
    val wanted by remember(flock) { derivedStateOf { flock.wanted(chat.canSee(flock)) } }
    val mayClear by remember(flock) { derivedStateOf { flock.offered.isNotEmpty() } }
    var held by remember(flock) { mutableStateOf<Chip?>(null) }
    val scroll = rememberScrollState()
    val still = reduceMotion()
    // The bar is never wider than this, so beside it there is room.
    val wide = windowSize().width > 720.dp
    val shine = remember { Animatable(1f) }
    LaunchedEffect(steady, wanted) { steady.offer(wanted) }
    LaunchedEffect(steady, scroll.isScrollInProgress) { steady.hold(SteadyChips.Hand.scroll, scroll.isScrollInProgress) }
    LaunchedEffect(steady, held) { steady.hold(SteadyChips.Hand.menu, held != null) }
    var first by remember(flock) { mutableStateOf(true) }
    LaunchedEffect(steady.shown) {
        if (steady.shown == null) return@LaunchedEffect
        if (first) { first = false; return@LaunchedEffect }
        // The likeliest one comes first, so new ones are shown from the start. They come up while a tap does not count yet.
        scroll.scrollTo(0)
        if (!still) { shine.snapTo(0.2f); shine.animateTo(1f, tween((steady.settle * 1000).toInt())) }
    }
    Row(
        Modifier.fillMaxWidth().onFocusChanged { steady.hold(SteadyChips.Hand.keyboard, it.hasFocus) }.pointerInput(steady) {
            // Before a chip or the scrolling has made up its mind, and without taking anything away from them.
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                steady.hold(SteadyChips.Hand.finger, true)
                try { do { val event = awaitPointerEvent(PointerEventPass.Final) } while (event.changes.any { it.pressed }) } finally { steady.hold(SteadyChips.Hand.finger, false) }
            }
        }.then(if (wide) Modifier.softEnds(scroll) else Modifier).horizontalScroll(scroll).padding(horizontal = 12.dp).graphicsLayer { alpha = shine.value },
        Arrangement.spacedBy(8.dp),
    ) {
        for (chip in steady.shown ?: wanted) key(chip) {
            OneSuggestion(chip, { if (steady.isReady) chat.send(chip) }, { held = chip }) {
                DropdownMenu(held == chip, { held = null }, shape = RoundedCornerShape(16.dp), containerColor = Theme.paper) {
                    if (chip.say != chip.label) Text("“${chip.say}”", Modifier.widthIn(max = 280.dp).padding(horizontal = 16.dp, vertical = 8.dp), Theme.sub, style = MaterialTheme.typography.bodyMedium)
                    Choice("Edit first", "pencil") { held = null; chat.draft = chip.say; edit() }
                    if (mayClear) Choice("Clear suggestions", "xmark") { held = null; model.attempt(quiet = true) { flock.api.clearChips(flock.calm.chosen); "" } }
                }
            }
        }
    }
}
private val Flock.offered: List<Chip> get() = chips.suggested(calm.chosen)
private fun Flock.wanted(canSee: Boolean): List<Chip> {
    val all = offered.ifEmpty { listOfNotNull("Battery?", "What do you see?".takeIf { canSee }, "Look left, then chirp", "What do you remember?", "Find moves hop").map { Chip(it) } }
    val up = Chip("Get up")
    return if (calm.targets.any { it.fallen } && up !in all) listOf(up) + all else all
}

/** In the middle of a wide screen there is no edge for the row to go under, so it fades where it goes on. */
private fun Modifier.softEnds(scroll: ScrollState) = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    val soft = 32.dp.toPx()
    fun fade(from: Float, to: Float) = drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), from, to), Offset(minOf(from, to), 0f), Size(soft, size.height), blendMode = BlendMode.DstIn)
    if (scroll.canScrollBackward) fade(0f, soft)
    if (scroll.canScrollForward) fade(size.width, size.width - soft)
}

/** One line of plain text, always as tall as its neighbours. What does not fit ends in "…". */
@Composable
private fun OneSuggestion(chip: Chip, send: () -> Unit, hold: () -> Unit, menu: @Composable () -> Unit) {
    Surface(shape = CircleShape, color = Theme.paper, contentColor = Theme.ink, border = BorderStroke(1.dp, Theme.line)) {
        Box(
            Modifier.clip(CircleShape).combinedClickable(role = Role.Button, onClickLabel = if (chip.say == chip.label) "Send" else "Send “${chip.say}”", onLongClickLabel = "More", onLongClick = hold, onClick = send)
                .heightIn(min = 40.dp).widthIn(max = 300.dp).padding(horizontal = 16.dp),
            Alignment.Center,
        ) {
            Text(chip.label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
            menu()
        }
    }
}
