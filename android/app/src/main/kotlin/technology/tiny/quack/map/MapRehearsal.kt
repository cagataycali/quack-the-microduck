package technology.tiny.quack.map

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Args
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.MapLength
import technology.tiny.quack.kit.MapSpot
import technology.tiny.quack.kit.MapTrip
import technology.tiny.quack.kit.Mode
import technology.tiny.quack.kit.QuackError
import technology.tiny.quack.kit.Remote
import technology.tiny.quack.kit.SightingGroup
import technology.tiny.quack.kit.words

/**
 * Opens a state for a picture: `--es map spot|place|sighting|duck|legend|list|name|remove|ask|depth|follow|go`, with
 * `--es x 0.4 --es y 0.6` where a spot is needed, `--es corner none|camera|twin`, and `--ez armed true` for a duck that
 * may move. Nothing in a release.
 */
@Composable
internal fun MapRehearsal(id: String, state: MapState, sight: (Sight) -> Unit, legend: (Boolean) -> Unit, list: (Boolean) -> Unit) {
    val flock = LocalFlock.current
    LaunchedEffect(id) {
        Args.string("corner")?.let { wish -> Corner.entries.firstOrNull { it.name == wish }?.let { corner = it } }
        if (Args.bool("armed")) try { until { flock.connection == Flock.Connection.open }; Remote.takeControls(id, flock) } catch (e: QuackError) { AppModel.shared.say(e.words, bad = true) }
        val wish = Args.string("map") ?: return@LaunchedEffect
        if (wish == "depth") return@LaunchedEffect sight(Sight.depth)
        until { flock.duck(id)?.live?.map?.seen != null && state.fitted }
        delay(300)
        val duck = flock.duck(id) ?: return@LaunchedEffect
        val map = duck.live.map ?: return@LaunchedEffect
        val spot = MapSpot(Args.string("x")?.toDoubleOrNull() ?: 0.0, Args.string("y")?.toDoubleOrNull() ?: 0.0)
        when (wish) {
            "spot" -> state.picked = Picked.Spot(spot)
            "place" -> state.picked = map.places.firstOrNull()?.let(Picked::Place)
            "sighting" -> state.picked = SightingGroup.groups(map.sightings, 0.3).firstOrNull()?.let(Picked::Sighting)
            "duck" -> state.picked = Picked.Duck
            "legend" -> legend(true)
            "list" -> list(true)
            "name" -> state.naming = NamingJob.Name(spot)
            "remove" -> state.naming = map.places.firstOrNull()?.let(NamingJob::Remove)
            "follow" -> state.framing = MapState.Framing.follow
            "go" -> { state.picked = Picked.Spot(spot); AppModel.shared.mapStep(MapTrip.step(spot), duck) }
            "ask" -> walk(duck.copy(about = duck.about.copy(mode = Mode.robot)), state, "Send ${duck.name} to ${MapLength.coordinates(spot)} m?", "walks there", "Send it") {}
        }
    }
}
private suspend fun until(met: () -> Boolean) { while (!met()) delay(100) }
