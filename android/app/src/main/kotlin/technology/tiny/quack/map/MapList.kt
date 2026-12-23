package technology.tiny.quack.map

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.RowLine
import technology.tiny.quack.app.Sheet
import technology.tiny.quack.kit.MapAge
import technology.tiny.quack.kit.MapCamera
import technology.tiny.quack.kit.MapLength
import technology.tiny.quack.kit.MapSpot
import technology.tiny.quack.kit.SightingGroup
import technology.tiny.quack.kit.spot
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

/** Everything on the map as a list: names without room on the map, and how long ago things were seen. */
@Composable
fun MapList(id: String, state: MapState, onDismiss: () -> Unit) {
    val flock = LocalFlock.current
    val places by remember(id) { derivedStateOf { flock.duck(id)?.live?.map?.places.orEmpty() } }
    val sightings by remember(id) { derivedStateOf { flock.duck(id)?.live?.map?.sightings.orEmpty() } }
    val here by remember(id) { derivedStateOf { flock.spot(id) } }
    val groups = remember(sightings) { SightingGroup.groups(sightings, 0.35) }
    val now: Double = rememberNow()
    fun away(spot: MapSpot) = here?.let { MapLength.words(it.distance(spot)) + " away" }

    Sheet(onDismiss, "On the map") { close ->
        fun show(picked: Picked, spot: MapSpot) = close {
            onDismiss()
            state.framing = MapState.Framing.free
            state.picked = picked
            val goal = MapCamera(spot.x, spot.y, maxOf(state.camera.scale, 120.0))
            state.fly(500, to = { goal })
        }
        LazyColumn(contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 24.dp)) {
            item { Title("Places") }
            if (places.isEmpty()) item { Note("No names yet. Tap a spot on the map to name it.") }
            items(places, { "place " + it.id }) { place ->
                RowLine(
                    place.name, away(place.spot) ?: MapLength.coordinates(place.spot), modifier = Modifier.clickable(role = Role.Button) { show(Picked.Place(place), place.spot) },
                    leading = { Icon(symbol("mappin"), null, tint = Theme.green) },
                )
            }
            item { Title("Seen by its camera") }
            if (groups.isEmpty()) item { Note("Nothing in the last half hour.") }
            items(groups, { "seen " + it.id }) { group ->
                RowLine(
                    group.title, listOfNotNull(MapAge.words(now - group.newest.last), away(group.newest.spot)).joinToString(" · "),
                    modifier = Modifier.clickable(role = Role.Button) { show(Picked.Sighting(group), group.newest.spot) },
                    leading = { Icon(SightingIcon.sign(group.newest.label), null, tint = Theme.amberText) },
                )
            }
            item {
                Text(
                    "A real duck’s camera recognises people, animals and things while agents may use it. The map keeps the last half hour.",
                    Modifier.padding(horizontal = 16.dp, vertical = 12.dp), style = MaterialTheme.typography.bodySmall, color = Theme.sub,
                )
            }
        }
    }
}
@Composable
private fun Title(text: String) = Text(text, Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall, color = Theme.green)
@Composable
private fun Note(text: String) = Text(text, Modifier.padding(horizontal = 16.dp, vertical = 10.dp), style = MaterialTheme.typography.bodyMedium, color = Theme.sub)
