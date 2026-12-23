package technology.tiny.quack.map

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.util.UUID
import kotlin.math.IEEErem
import kotlin.math.PI
import kotlin.math.min
import kotlinx.coroutines.flow.collectLatest
import technology.tiny.quack.app.LimitedText
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.MapArea
import technology.tiny.quack.kit.MapCamera
import technology.tiny.quack.kit.MapSize
import technology.tiny.quack.kit.MapSpot
import technology.tiny.quack.kit.MapStatus
import technology.tiny.quack.kit.MapViewport
import technology.tiny.quack.kit.Pose
import technology.tiny.quack.kit.Sense
import technology.tiny.quack.kit.area
import technology.tiny.quack.kit.focusID
import technology.tiny.quack.kit.spot
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

/** The floor map with the duck on it, small enough for a corner. Watches the map while it is shown. */
@Composable
fun MapCanvas(duck: Duck, modifier: Modifier = Modifier) {
    val flock = LocalFlock.current
    val id = duck.id
    DisposableEffect(flock) {
        val place = "small map " + UUID.randomUUID()
        flock.watch(place, Sense.map)
        onDispose { flock.watch(place, null) }
    }
    val density = LocalDensity.current.density
    var size by remember { mutableStateOf(MapSize(0.0, 0.0)) }
    val view = MapViewport(size)
    val grid by remember(id) { derivedStateOf { flock.grids[id] } }
    val status by remember(id) { derivedStateOf { flock.duck(id)?.let { MapStatus(it, flock.grids[id]) } ?: MapStatus(MapStatus.Kind.waiting, "Waiting for the map") } }
    val route by remember(id) { derivedStateOf { flock.duck(id)?.live?.map?.route.orEmpty().spots } }
    val places by remember(id) { derivedStateOf { flock.duck(id)?.live?.map?.places.orEmpty() } }
    val known by remember(id) { derivedStateOf { flock.duck(id)?.let { MapStatus.pose(it, flock.grids[id]) } != null } }
    val walker = remember(id) { MapWalker() }
    LaunchedEffect(walker) {
        snapshotFlow { flock.duck(id)?.let { MapStatus.pose(it, flock.grids[id]) } }.collectLatest { now -> if (now != null) walker.glide(Stand(now, null)) }
    }
    val picture = rememberPicture(grid)
    val alone = flock.focusID == id

    Box(
        modifier.clipToBounds().background(Theme.stage).onSizeChanged { size = MapSize(it.width / density.toDouble(), it.height / density.toDouble()) }
            .clearAndSetSemantics { contentDescription = "Map of ${duck.name}"; stateDescription = status.title },
    ) {
        if (picture != null || known) {
            MapPlot(MapScene(picture, route = route, places = places, faded = !known, small = true), view, { smallCamera(grid?.area, walker.stand?.pose, view) }, { walker.stand.takeIf { known } }, Modifier.fillMaxSize())
        }
        LimitedText {
            if (!alone) Note("Shown when ${duck.name} is chosen alone")
            else if (picture == null) Note(if (status.kind == MapStatus.Kind.known) "Drawing the map" else status.title)
            else if (!known) Text(
                status.title, Modifier.align(Alignment.BottomCenter).padding(6.dp).background(Theme.cream, CircleShape).padding(horizontal = 8.dp, vertical = 3.dp),
                style = MaterialTheme.typography.labelSmall, color = Theme.amberText, maxLines = 1,
            )
        }
    }
}
/** All of a small map; of a large one the part around the duck. */
private fun smallCamera(area: MapArea?, pose: Pose?, view: MapViewport): MapCamera {
    val whole = MapCamera.fitting(area ?: MapArea(pose?.spot ?: MapSpot(0.0, 0.0), 1.0), view)
    val least = min(view.size.width, view.size.height) / 3.6
    return if (whole.scale < least && pose != null) MapCamera(pose.x, pose.y, least) else whole
}
@Composable
private fun Note(text: String) = Column(Modifier.fillMaxSize().padding(8.dp), Arrangement.spacedBy(5.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
    Icon(symbol("map"), null, Modifier.size(20.dp), tint = Theme.sub)
    Text(text, style = MaterialTheme.typography.labelSmall, color = Theme.sub, textAlign = TextAlign.Center)
}

/** The same heading, counted on from the one before, so that a turn past the back does not spin the long way round. */
internal fun Pose.unwound(from: Pose?): Pose = if (from == null) this else copy(yaw = from.yaw + (yaw - from.yaw).IEEErem(2 * PI))
internal val List<List<Double>>.spots: List<MapSpot> get() = mapNotNull { if (it.size == 2) MapSpot(it[0], it[1]) else null }
