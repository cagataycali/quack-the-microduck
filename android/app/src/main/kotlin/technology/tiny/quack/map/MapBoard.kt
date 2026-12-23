package technology.tiny.quack.map

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.flow.collectLatest
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.kit.Grid
import technology.tiny.quack.kit.MapArea
import technology.tiny.quack.kit.MapCamera
import technology.tiny.quack.kit.MapHit
import technology.tiny.quack.kit.MapPicture
import technology.tiny.quack.kit.MapPoint
import technology.tiny.quack.kit.MapSpot
import technology.tiny.quack.kit.MapStatus
import technology.tiny.quack.kit.MapView
import technology.tiny.quack.kit.Pose
import technology.tiny.quack.kit.SightingGroup
import technology.tiny.quack.kit.area
import technology.tiny.quack.kit.rounded
import technology.tiny.quack.kit.spot
import technology.tiny.quack.look.Theme

/** The map under a finger: drag, pinch, double tap and tap. Fills whatever it is given. */
@Composable
fun MapBoard(id: String, state: MapState, modifier: Modifier = Modifier) {
    val flock = LocalFlock.current
    val name = flock.about.firstOrNull { it.id == id }?.name ?: return
    val walker = remember(id) { MapWalker() }
    // Every piece by itself: the readings change fifteen times a second, and most of them not one of these.
    val grid by remember(id) { derivedStateOf { flock.grids[id] } }
    val map by remember(id) { derivedStateOf { flock.duck(id)?.live?.map?.lasting } }
    val known by remember(id) { derivedStateOf { flock.duck(id)?.let { MapStatus.pose(it, flock.grids[id]) } != null } }
    val step by remember(state) { derivedStateOf { step(state.camera.scale) } }
    val groups = remember(map?.sightings, step) { SightingGroup.groups(map?.sightings ?: emptyList(), 24 / step) }
    val picture = rememberPicture(grid)
    val whole = remember(grid, map) { whole(grid, map) }
    val scene = MapScene(
        picture = picture, stops = remember(grid) { grid?.keyframes?.map { it.spot } ?: emptyList() }, route = remember(map?.route) { (map?.route ?: emptyList()).spots },
        places = map?.places ?: emptyList(), groups = groups, pin = (state.picked as? Picked.Spot)?.spot,
        ghost = if (known) null else walker.last, faded = map == null || map?.trouble != null,
    )

    state.Pilot()
    LaunchedEffect(walker) {
        snapshotFlow { flock.duck(id)?.let { duck -> MapStatus.pose(duck, flock.grids[id])?.let { Stand(it, duck.live.joints?.getOrNull(HEAD_YAW)?.steadied) } } }
            .collectLatest { now -> if (now != null) walker.glide(now) { state.follow(it) } }
    }
    LaunchedEffect(whole) { if (whole != null && state.framing == MapState.Framing.whole) state.fit(whole) }
    LaunchedEffect(state.view) { if (whole != null && state.framing == MapState.Framing.whole) state.fit(whole, animated = false) }
    LaunchedEffect(state.framing) {
        when (state.framing) {
            MapState.Framing.whole -> if (whole != null) state.fit(whole)
            MapState.Framing.follow -> walker.stand?.let { state.catchUp { walker.stand?.pose ?: it.pose } }
            MapState.Framing.free -> {}
        }
    }

    val now by rememberUpdatedState(scene)
    fun pick(point: MapPoint) {
        val hit = MapHit.find(point, state.camera, state.view, now.places, now.groups, walker.stand?.pose?.spot.takeIf { now.ghost == null })
        state.picked = when (hit) {
            is MapHit.Place -> Picked.Place(hit.place)
            is MapHit.Sighting -> Picked.Sighting(hit.group)
            MapHit.Duck -> Picked.Duck
            // A tap beside a chosen spot puts it away; the next one chooses again.
            null -> if (state.picked == null && now.picture != null) Picked.Spot(state.camera.spot(point, state.view)) else null
        }
    }
    /** How far the map may be dragged: over everything on it. */
    fun reach(): MapArea {
        val here = walker.stand?.pose?.spot
        val area = grid?.area ?: MapArea(here ?: MapSpot(0.0, 0.0), 2.0)
        return (map?.sightings.orEmpty().map { it.spot } + listOfNotNull(here)).fold(area) { all, spot -> all.including(spot) }
    }
    Box(
        modifier.mapFingers(state, ::reach, ::pick).semantics {
            isTraversalGroup = true
            contentDescription = "Map of $name’s home. Up is the map’s y direction."
            customActions = listOf(
                CustomAccessibilityAction("Zoom in") { state.zoom(2.0, state.view.centre); true },
                CustomAccessibilityAction("Zoom out") { state.zoom(0.5, state.view.centre); true },
            )
        },
    ) {
        MapPlot(scene, state.view, { state.camera }, { walker.stand.takeIf { now.ghost == null } }, Modifier.fillMaxSize())
        MapSpoken(name, scene, state, walker)
    }
}
private const val HEAD_YAW = 7
/** A standing duck trembles a little. Drawing that would keep the phone busy for nothing. */
private val Double.steadied: Double get() = (this * 100).rounded() / 100
/** The same map without what changes all the time: the pose and the age of the reading. */
private val MapView.lasting: MapView get() = copy(seen = null, age = null, info = null)

/** The map's picture for this grid, drawn elsewhere. The one before stays until the new one is ready. */
@Composable
fun rememberPicture(grid: Grid?): MapPicture<androidx.compose.ui.graphics.ImageBitmap>? {
    val dark = Theme.isDark
    var picture by remember { mutableStateOf<MapPicture<androidx.compose.ui.graphics.ImageBitmap>?>(null) }
    // The robot sends the same map again every second or two, only with another pose.
    val key = remember(grid, dark) { grid?.let { MapPicture.Key(it, dark) } }
    LaunchedEffect(key) { if (grid != null && key != null) picture = MapPictures.draw(grid, key) }
    return picture
}

/** The duck on the map, gliding from one reading to the next. */
@Stable
class MapWalker {
    var stand by mutableStateOf<Stand?>(null); private set
    /** Where the duck was before it got lost. */
    var last by mutableStateOf<Pose?>(null); private set

    /** Readings come up to 15 times a second from the dashboard but only 4 from the robot; gliding between them hides the steps. */
    suspend fun glide(to: Stand, moved: (Pose) -> Unit = {}) {
        last = to.pose
        val from = stand
        val goal = to.copy(pose = to.pose.unwound(from?.pose))
        if (from == null) { stand = goal; moved(goal.pose); return }
        animate(0f, 1f, animationSpec = tween(200, easing = LinearEasing)) { k, _ ->
            fun between(a: Double, b: Double) = a + (b - a) * k
            val pose = Pose(between(from.pose.x, goal.pose.x), between(from.pose.y, goal.pose.y), between(from.pose.yaw, goal.pose.yaw))
            stand = Stand(pose, goal.gaze?.let { between(from.gaze ?: it, it) })
            moved(pose)
        }
    }
}
private fun MapState.follow(pose: Pose) { if (framing == MapState.Framing.follow && flight == null) camera = camera.centred(pose.spot) }
private fun MapState.catchUp(pose: () -> Pose) {
    val scale = maxOf(camera.scale, 150.0)
    fly(500, to = { pose().let { MapCamera(it.x, it.y, scale) } })
}

/** The mapped floor and the named places. What the camera saw through a door may lie outside. */
private fun whole(grid: Grid?, map: MapView?): MapArea? {
    val places = map?.places.orEmpty().map { it.spot }
    // Without a map, what is remembered still has an order of its own.
    val known = if (grid == null) places + map?.sightings.orEmpty().map { it.spot } else places
    val start = grid?.area ?: known.firstOrNull()?.let { MapArea(it, 0.5) } ?: return null
    return known.fold(start) { all, spot -> all.including(spot, 0.2) }
}
