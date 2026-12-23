package technology.tiny.quack.map

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.exp
import kotlin.math.ln
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.kit.Clock
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.MapArea
import technology.tiny.quack.kit.MapBox
import technology.tiny.quack.kit.MapCamera
import technology.tiny.quack.kit.MapSize
import technology.tiny.quack.kit.MapSpot
import technology.tiny.quack.kit.MapViewport
import technology.tiny.quack.kit.SightingGroup

/** What a person pointed at. */
sealed interface Picked {
    data class Spot(val spot: MapSpot) : Picked
    data class Place(val place: technology.tiny.quack.kit.Place) : Picked
    data class Sighting(val group: SightingGroup) : Picked
    data object Duck : Picked
}
/** Something to ask before it happens. */
class MapQuestion(val title: String, val text: String, val yes: String, val danger: Boolean = false, val act: () -> Unit)
/** A sentence for the agent: only agents can name places. */
sealed interface NamingJob {
    data class Name(val spot: MapSpot) : NamingJob
    data class Remove(val place: technology.tiny.quack.kit.Place) : NamingJob
}

/** The map screen's own state: where it is looked at from and what is chosen on it. */
@Stable
class MapState {
    enum class Framing { whole, follow, free }
    /** A camera under way: where it is at each part of the way, 0…1. */
    internal class Flight(val ms: Int, val easing: Easing, val path: (Double) -> MapCamera)

    /** Changes with every frame of a drag. Read it while drawing, not while composing. */
    var camera by mutableStateOf(MapCamera())
    var view by mutableStateOf(MapViewport(MapSize(0.0, 0.0)))
    var framing by mutableStateOf(Framing.whole)
    var picked by mutableStateOf<Picked?>(null)
    var question by mutableStateOf<MapQuestion?>(null)
    var naming by mutableStateOf<NamingJob?>(null)
    /** Set once the first map was fitted to the screen. */
    var fitted by mutableStateOf(false)
    var opened by mutableStateOf(Clock.now())
    internal var flight by mutableStateOf<Flight?>(null)
        private set

    /** Lets the camera glide. A finger on the map ends it at once. */
    fun fly(ms: Int, easing: Easing = smooth, path: (Double) -> MapCamera) { flight = Flight(ms, easing, path) }
    /** Glides to a camera that may still move meanwhile, such as one over a walking duck. */
    fun fly(ms: Int, easing: Easing = smooth, to: () -> MapCamera) {
        val from = camera
        fly(ms, easing, path = { k -> from.toward(to(), k) })
    }
    fun hold() { flight = null }

    fun fit(area: MapArea, animated: Boolean = true) {
        if (view.size.width <= 0) return
        val goal = MapCamera.fitting(area, view)
        if (animated && fitted) { if (goal != camera) fly(500, to = { goal }) } else { hold(); camera = goal }
        fitted = true
    }
    /** Brings a chosen spot out from under the card that opens for it: up, or aside where there is no room above. */
    fun reveal(spot: MapSpot, card: MapBox) {
        val p = camera.point(spot, view)
        val room = 30
        if (p.x < card.x - room || p.x > card.right + room || p.y < card.y - room) return
        framing = Framing.free
        val goal = if (card.y - view.top > 160) camera.moved(0.0, card.y - room - p.y) else camera.moved(card.x - room - p.x, 0.0)
        fly(400, to = { goal })
    }
    /** For another duck: everything as when the screen opens. */
    fun restart() { picked = null; framing = Framing.whole; fitted = false; hold() }

    /** Runs the flights. The map that shows this state has it once. */
    @Composable
    internal fun Pilot() = LaunchedEffect(flight) {
        val now = flight ?: return@LaunchedEffect
        animate(0f, 1f, animationSpec = tween(now.ms, easing = now.easing)) { k, _ -> if (flight === now) camera = now.path(k.toDouble()) }
        if (flight === now) hold()
    }
    companion object {
        val smooth: Easing = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)
        /** Begins at three times the average speed, so a map that was thrown goes on just as fast. */
        val thrown = Easing { k -> 1 - (1 - k) * (1 - k) * (1 - k) }
    }
}
/** The logarithm makes a zoom feel even from start to end. */
internal fun MapCamera.toward(to: MapCamera, part: Double): MapCamera =
    if (part >= 1) to else MapCamera(x + (to.x - x) * part, y + (to.y - y) * part, exp(ln(scale) + (ln(to.scale) - ln(scale)) * part))

/** Lets the duck walk by itself. A real one asks first, because something in the room moves. */
fun walk(duck: Duck, state: MapState, title: String, does: String, yes: String, act: () -> Unit) {
    if (!duck.isReal) return act()
    state.question = MapQuestion(title, "${duck.name} $does without you. Is the floor clear, with no stairs or edges?", yes, act = act)
}
fun AppModel.mapStep(step: String, duck: Duck) = send("combo", mapOf("steps" to listOf(step))) { it.id == duck.id }
fun AppModel.wander(on: Boolean, duck: Duck) = send("play", mapOf("name" to "solo", "on" to on, "alone" to true)) { it.id == duck.id }
