package technology.tiny.quack.map

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Floating
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.Page
import technology.tiny.quack.app.Question
import technology.tiny.quack.app.RoundButton
import technology.tiny.quack.app.Screen
import technology.tiny.quack.app.TabStack
import technology.tiny.quack.app.low
import technology.tiny.quack.app.windowSize
import technology.tiny.quack.flock.DuckPicker
import technology.tiny.quack.kit.Clock
import technology.tiny.quack.kit.MapBox
import technology.tiny.quack.kit.MapSize
import technology.tiny.quack.kit.MapSpot
import technology.tiny.quack.kit.MapViewport
import technology.tiny.quack.kit.Sense
import technology.tiny.quack.kit.focusID
import technology.tiny.quack.settings.Kept

enum class Sight(val title: String) { map("Map"), depth("Distances") }
enum class Corner(val title: String, val sign: String) { camera("Camera", "video"), twin("The duck in 3D", "cube"), none("None", "rectangle.slash") }

/** What the small picture beside the map shows, also the next time. */
internal var corner by Kept("mapCorner", Corner.camera, { name -> Corner.entries.firstOrNull { it.name == name } }, Corner::name)

@Composable
fun MapScreen() = TabStack(Screen.map) {
    val flock = LocalFlock.current
    // Only who the duck is: how it is changes many times a second and is read further down.
    val id = flock.focusID
    var sight by rememberSaveable { mutableStateOf(Sight.map) }
    val state = retain { MapState() }
    var listing by remember { mutableStateOf(false) }
    var legend by rememberSaveable { mutableStateOf(false) }

    DisposableEffect(flock, sight) {
        state.opened = Clock.now()
        flock.watch("map screen", if (sight == Sight.map) Sense.map else Sense.depth)
        onDispose { flock.watch("map screen", null) }
    }
    // The state outlives a look at another tab, and it belongs to one duck.
    var whose by retain { mutableStateOf(id) }
    LaunchedEffect(id) { if (whose != id) { whose = id; state.restart() } }

    if (id == null) {
        Page(leading = { DuckPicker() }) { room -> DuckChooser("One map at a time", "Every duck draws its own map. Choose whose to see.", room) }
        return@TabStack
    }
    Page(
        over = sight == Sight.map,
        leading = { if (sight == Sight.map) Floating(shape = CircleShape) { DuckPicker() } else DuckPicker() },
        actions = { Sights(sight) { sight = it }; MapMore(id, state) },
    ) { room ->
        // Another duck's map begins anew, with nothing of the one before under the finger.
        key(id) { when (sight) {
            Sight.map -> TheMap(id, state, room, legend, { legend = it }) { listing = true }
            Sight.depth -> DepthBoard(id, room)
        } }
    }

    state.question?.let { q -> Question(q.title, q.text, q.yes, { state.question = null }, q.danger, act = q.act) }
    state.naming?.let { job -> NamingSheet(id, job, state) { state.naming = null } }
    if (listing) MapList(id, state) { listing = false }
    MapRehearsal(id, state, { sight = it }, { legend = it }, { listing = it })
}

@Composable
private fun TheMap(id: String, state: MapState, room: PaddingValues, legend: Boolean, explain: (Boolean) -> Unit, list: () -> Unit) {
    val density = LocalDensity.current
    val low = windowSize().low
    val side = LocalLayoutDirection.current
    val left = room.calculateLeftPadding(side) + 14.dp
    val right = room.calculateRightPadding(side) + 14.dp
    val top = room.calculateTopPadding()
    val bottom = room.calculateBottomPadding() + 10.dp
    var size by remember { mutableStateOf(DpSize.Zero) }
    LaunchedEffect(size, room, low) {
        fun view(top: Dp, bottom: Dp, left: Dp, right: Dp) =
            MapViewport(MapSize(size.width.value.toDouble(), size.height.value.toDouble()), top.value.toDouble(), bottom.value.toDouble(), left.value.toDouble(), right.value.toDouble())
        // Held sideways the map has the middle for itself, up to the clock.
        state.view = if (low) view(top - 44.dp, bottom, left + 140.dp, right + SMALL + 14.dp) else view(top + 60.dp, bottom + 82.dp, left + 4.dp, right + 58.dp)
    }
    Box(Modifier.fillMaxSize().onSizeChanged { size = with(density) { DpSize(it.width.toDp(), it.height.toDp()) } }) {
        MapBoard(id, state, Modifier.fillMaxSize())
        val around = Modifier.fillMaxSize().padding(room).padding(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 10.dp)
        val below: @Composable (Modifier) -> Unit = {
            Below(id, state, legend, { explain(false) }, it) { spot, card ->
                val x = if (low) size.width - right - card.width else left
                state.reveal(spot, MapBox(x.value.toDouble(), (size.height - bottom - card.height).value.toDouble(), card.width.value.toDouble(), card.height.value.toDouble()))
            }
        }
        // Held sideways there is no height for everything in one column.
        if (low) Row(around, Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(1f).fillMaxHeight(), Arrangement.spacedBy(10.dp)) {
                MapStatusPill(id, state.opened)
                CornerPicture(id, Modifier.weight(1f, fill = false))
                Box(Modifier.weight(1f), Alignment.BottomStart) { MapRuler(state) }
            }
            Column(Modifier.fillMaxHeight(), Arrangement.spacedBy(10.dp), Alignment.End) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { SideButtons(state, legend, explain, list) }
                Box(Modifier.weight(1f), Alignment.BottomEnd) { below(Modifier.width(if (state.picked != null) 400.dp else if (legend) min(500.dp, size.width - left - right - 150.dp) else SMALL)) }
            }
        } else Column(around, Arrangement.spacedBy(10.dp)) {
            // On a short phone a card with all its buttons needs the room of what stands above it.
            val short = size.height < 780.dp
            val squeezed = short && (state.picked != null || legend)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f), Arrangement.spacedBy(10.dp)) {
                    MapStatusPill(id, state.opened)
                    if (!squeezed) CornerPicture(id)
                }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { SideButtons(state, legend, explain, if (squeezed) null else list) }
            }
            Column(Modifier.weight(1f), Arrangement.spacedBy(10.dp, Alignment.Bottom)) {
                // With large words the card needs that room, and the ruler would lie in the middle of the map.
                if (!legend && (state.picked == null || !short && density.fontScale < 1.5f)) MapRuler(state)
                below(Modifier.weight(1f, fill = false).widthIn(max = 520.dp))
            }
        }
    }
}
/** How wide the three things the duck can do are where the map stands beside them. */
private val SMALL = 300.dp

/** What stands at the lower edge: what was tapped, what the marks mean, or what the duck can do. */
@Composable
private fun Below(id: String, state: MapState, legend: Boolean, close: () -> Unit, modifier: Modifier, covers: (MapSpot, DpSize) -> Unit) {
    val density = LocalDensity.current
    AnimatedContent(
        state.picked to legend, modifier, contentAlignment = Alignment.BottomStart, contentKey = { (one, open) -> if (one != null) one::class else open }, label = "below",
        transitionSpec = { (fadeIn() + slideInVertically { it / 4 }) togetherWith fadeOut() },
    ) { (one, open) ->
        when {
            one != null -> MapCard(id, state, one, Modifier.onSizeChanged { box -> if (one is Picked.Spot && one == state.picked) covers(one.spot, with(density) { DpSize(box.width.toDp(), box.height.toDp()) }) })
            open -> MapLegend(id, close)
            else -> MapActions(id, state)
        }
    }
}

/** Without `list` only the two that move the map. */
@Composable
private fun SideButtons(state: MapState, legend: Boolean, explain: (Boolean) -> Unit, list: (() -> Unit)?) {
    val following = state.framing == MapState.Framing.follow
    RoundButton(if (following) "location.fill" else "location", "Follow the duck", on = following) { state.framing = if (following) MapState.Framing.free else MapState.Framing.follow }
    RoundButton("arrow.up.left.and.arrow.down.right", "Show the whole map", on = state.framing == MapState.Framing.whole) { state.framing = MapState.Framing.whole }
    if (list == null) return
    RoundButton("list.bullet", "What is on the map", onClick = list)
    RoundButton("questionmark", "What the marks mean", on = legend) { state.picked = null; explain(!legend) }
}
