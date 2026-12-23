package technology.tiny.quack.map

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Floating
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.drive.ControlsNotice
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.Grid
import technology.tiny.quack.kit.MapAge
import technology.tiny.quack.kit.MapLength
import technology.tiny.quack.kit.MapSpot
import technology.tiny.quack.kit.MapStatus
import technology.tiny.quack.kit.MapTrip
import technology.tiny.quack.kit.kind
import technology.tiny.quack.kit.rounded
import technology.tiny.quack.kit.spot
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

/** Where the duck is, to a centimetre, so that nothing is composed again for a tremble. */
internal fun Flock.spot(id: String): MapSpot? =
    duck(id)?.let { MapStatus.pose(it, grids[id])?.spot }?.let { MapSpot((it.x * 100).rounded() / 100, (it.y * 100).rounded() / 100) }
/** Now, in seconds since 1970, moving on every few seconds for words like "40 s ago". */
@Composable
internal fun rememberNow(): Double = produceState(System.currentTimeMillis() / 1000.0) { while (true) { delay(2000); value = System.currentTimeMillis() / 1000.0 } }.value

/** What was tapped, and what can be done with it. */
@Composable
fun MapCard(id: String, state: MapState, picked: Picked, modifier: Modifier = Modifier) {
    val flock = LocalFlock.current
    val duck = flock.calm.duck(id) ?: return
    val here by remember(id) { derivedStateOf { flock.spot(id) } }
    val grid by remember(id) { derivedStateOf { flock.grids[id] } }
    val spot = when (picked) {
        is Picked.Spot -> picked.spot
        is Picked.Place -> picked.place.spot
        is Picked.Sighting -> picked.group.newest.spot
        Picked.Duck -> here
    }
    // There is more to read here than on a button, so nothing of the map shines through.
    Floating(modifier, RoundedCornerShape(28.dp), Theme.paper) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(18.dp), Arrangement.spacedBy(14.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Sign(picked)
                Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                    val title = when (picked) {
                        is Picked.Spot -> MapLength.coordinates(picked.spot) + " m"
                        is Picked.Place -> picked.place.name
                        is Picked.Sighting -> picked.group.title
                        Picked.Duck -> duck.name
                    }
                    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(detail(picked, duck, spot, grid, here), style = MaterialTheme.typography.bodyMedium, color = Theme.sub)
                }
                // Its room to tap reaches into the edge of the card, so that the sign lines up with the title.
                IconButton({ state.picked = null }, Modifier.offset(10.dp, (-8).dp)) { Icon(symbol("xmark"), "Close", Modifier.size(20.dp), tint = Theme.sub) }
            }
            if (picked != Picked.Duck && !duck.ready && duck.live.control.combo == null) ControlsNotice()
            FittingRow {
                if (picked != Picked.Duck) Button({ if (spot != null) send(duck, flock, state, picked, spot) }, Modifier.heightIn(min = 48.dp), duck.ready) {
                    Label(if (duck.live.control.combo != null) "${duck.name} is busy" else "Send ${duck.name} ${if (picked is Picked.Spot) "here" else "there"}", "figure.walk.motion")
                }
                if (picked is Picked.Place) FilledTonalButton({ state.naming = NamingJob.Remove(picked.place) }, Modifier.heightIn(min = 48.dp)) { Label("Remove", "trash") }
                else FilledTonalButton({ if (spot != null) state.naming = NamingJob.Name(spot) }, Modifier.heightIn(min = 48.dp).semantics { contentDescription = "Name this place" }, spot != null) { Label("Name it", "mappin.and.ellipse") }
            }
        }
    }
}
@Composable
private fun Label(text: String, sign: String) {
    Icon(symbol(sign), null, Modifier.size(20.dp))
    Spacer(Modifier.width(8.dp))
    Text(text, style = MaterialTheme.typography.labelLarge)
}
@Composable
private fun Sign(picked: Picked) {
    val (sign, ink, paper) = when (picked) {
        is Picked.Spot -> Triple(symbol("mappin"), Theme.onGreen, Theme.green)
        is Picked.Place -> Triple(symbol("mappin.circle.fill"), Theme.paper, Theme.ink)
        is Picked.Sighting -> Triple(SightingIcon.sign(picked.group.newest.label), Theme.amberText, Theme.cream)
        Picked.Duck -> Triple(symbol("location.north.fill"), Color.White, Theme.amber)
    }
    Box(Modifier.size(42.dp).background(paper, CircleShape), Alignment.Center) { Icon(sign, null, Modifier.size(22.dp), tint = ink) }
}
@Composable
private fun detail(picked: Picked, duck: Duck, spot: MapSpot?, grid: Grid?, here: MapSpot?): String {
    if (spot == null) return "${duck.name} does not know where it is."
    val far = here?.let { "${MapLength.words(it.distance(spot))} from ${duck.name}" }
    val at = MapLength.coordinates(spot) + " m"
    return when (picked) {
        is Picked.Spot -> {
            val ground = when (grid?.kind(spot)) {
                Grid.Cell.wall -> "A wall or furniture. It stops on the nearest open floor."
                Grid.Cell.floor -> "Open floor."
                else -> "Not seen yet. It looks for a way as it walks."
            }
            listOfNotNull(far, ground).joinToString(". ")
        }
        is Picked.Place -> listOfNotNull(far, at).joinToString(" · ")
        is Picked.Sighting -> listOfNotNull("Seen " + MapAge.words(rememberNow() - picked.group.newest.last), far).joinToString(", ")
        Picked.Duck -> "At $at"
    }
}
private fun send(duck: Duck, flock: Flock, state: MapState, picked: Picked, spot: MapSpot) {
    val map = flock.duck(duck.id)?.live?.map
    val (step, name) = when (picked) {
        is Picked.Place -> MapTrip.step(picked.place) to picked.place.name
        is Picked.Sighting -> MapTrip.step(picked.group.newest, map?.sightings ?: emptyList(), map?.places ?: emptyList()) to "the ${picked.group.newest.label}"
        else -> MapTrip.step(spot) to MapLength.coordinates(spot) + " m"
    }
    walk(duck, state, "Send ${duck.name} to $name?", "walks there", "Send it") { AppModel.shared.mapStep(step, duck); state.picked = null }
}
