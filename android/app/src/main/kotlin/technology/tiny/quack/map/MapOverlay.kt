package technology.tiny.quack.map

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Floating
import technology.tiny.quack.app.LimitedText
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.drive.ControlsNotice
import technology.tiny.quack.kit.Clock
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.GameName
import technology.tiny.quack.kit.Grid
import technology.tiny.quack.kit.MapLength
import technology.tiny.quack.kit.MapStatus
import technology.tiny.quack.kit.MapTrip
import technology.tiny.quack.kit.titled
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.monospacedDigit
import technology.tiny.quack.look.symbol

/**
 * How the map is doing, in words, and the trip under way. `since` is when the map was first watched: the readings right
 * after that are old, and that says nothing yet.
 */
@Composable
fun MapStatusPill(id: String, since: Double, modifier: Modifier = Modifier) {
    val flock = LocalFlock.current
    var early by remember(since) { mutableStateOf(Clock.now() - since < 2.5) }
    LaunchedEffect(since) { delay(((2.5 - (Clock.now() - since)) * 1000).toLong()); early = false }
    val status by remember(id) { derivedStateOf { flock.duck(id)?.let { said(it, flock.grids[id], early) } } }
    val now = status ?: return
    Floating(modifier.widthIn(max = 270.dp), RoundedCornerShape(22.dp)) {
        Row(Modifier.padding(start = 12.dp, end = 16.dp, top = 9.dp, bottom = 9.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Sign(now.kind)
            // Large words would leave nothing of the map to see.
            LimitedText(1.5f) {
                Column {
                    Text(now.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (now.detail.isNotEmpty()) Text(now.detail, style = MaterialTheme.typography.labelMedium.monospacedDigit(), color = Theme.sub, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
private fun said(duck: Duck, grid: Grid?, early: Boolean): MapStatus {
    val status = MapStatus(duck, grid)
    val left = MapTrip.length(duck.live.map?.route ?: emptyList())
    return when {
        left > 0 -> MapStatus(status.kind, if (duck.performing.isEmpty()) "On its way" else trip(duck), "${MapLength.words(left)} to walk")
        status.kind == MapStatus.Kind.trouble && early && duck.live.online -> MapStatus(MapStatus.Kind.waiting, "Waiting for the map")
        else -> status
    }
}
/** The step's own words, such as "Go to kitchen", without its number when it is the only one. */
private fun trip(duck: Duck): String = duck.live.control.combo?.let { it.steps.getOrNull(it.at)?.titled } ?: duck.performing
@Composable
private fun Sign(kind: MapStatus.Kind) {
    val size = Modifier.size(20.dp)
    when (kind) {
        MapStatus.Kind.waiting -> CircularProgressIndicator(size, strokeWidth = 2.5.dp)
        MapStatus.Kind.looking -> Icon(symbol("eye.fill"), null, size, tint = Theme.green)
        MapStatus.Kind.known -> Icon(symbol("checkmark.circle.fill"), null, size, tint = Theme.green)
        MapStatus.Kind.empty -> Icon(symbol("map"), null, size, tint = Theme.sub)
        MapStatus.Kind.lost -> Icon(symbol("questionmark.circle.fill"), null, size, tint = Theme.amber)
        MapStatus.Kind.trouble -> Icon(symbol("exclamationmark.circle.fill"), null, size, tint = Theme.amber)
    }
}

/** What the duck can do to know its home better. */
@Composable
fun MapActions(id: String, state: MapState, modifier: Modifier = Modifier) {
    val duck = LocalFlock.current.calm.duck(id) ?: return
    val model = AppModel.shared
    val wandering = GameName.solo in duck.live.games
    val able = duck.canWalk && duck.live.games.isEmpty()
    Column(modifier, Arrangement.spacedBy(10.dp)) {
        if (!wandering && duck.live.control.combo == null && !duck.ready) ControlsNotice()
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Action("Look around", "arrow.trianglehead.2.clockwise.rotate.90", able, Modifier.weight(1f)) {
                walk(duck, state, "Look all around?", "turns on the spot", "Look around") { model.mapStep(MapTrip.lookAround, duck) }
            }
            Action("Explore", "map", able, Modifier.weight(1f)) {
                walk(duck, state, "Explore?", "walks to the edge of its map and looks around there", "Explore") { model.mapStep(MapTrip.explore, duck) }
            }
            if (wandering) Action("Stop wandering", "stop.fill", true, Modifier.weight(1f), on = true) { model.wander(false, duck) }
            else Action("Wander", "figure.walk.motion", able && duck.live.locomotion != "roller", Modifier.weight(1f)) {
                state.question = MapQuestion("Let ${duck.name} wander?", "${duck.name} will roam and map the room without you until you stop it. Is the floor clear, with no stairs or edges?", "Wander") { model.wander(true, duck) }
            }
        }
    }
}
@Composable
private fun Action(title: String, sign: String, able: Boolean, modifier: Modifier, on: Boolean = false, act: () -> Unit) =
    Floating(modifier, RoundedCornerShape(20.dp), if (on) Theme.green else Theme.pane, act, able) {
        LimitedText {
            Column(Modifier.fillMaxWidth().heightIn(min = 62.dp).padding(horizontal = 4.dp, vertical = 9.dp), Arrangement.spacedBy(4.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                val color = if (on) Theme.onGreen else Theme.ink
                Icon(symbol(sign), null, Modifier.size(22.dp), tint = color)
                Text(title, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = color, textAlign = TextAlign.Center)
            }
        }
    }

/** How long a metre is now. */
@Composable
fun MapRuler(state: MapState, modifier: Modifier = Modifier) {
    val metres by remember(state) { derivedStateOf { state.camera.ruler(96.0).metres } }
    val ink = Theme.ink
    Column(modifier.padding(start = 4.dp).clearAndSetSemantics {}, Arrangement.spacedBy(3.dp)) {
        LimitedText { Text(MapLength.ruler(metres), style = MaterialTheme.typography.labelSmall.monospacedDigit(), fontWeight = FontWeight.SemiBold) }
        Canvas(Modifier.size(100.dp, 7.dp)) {
            val edge = 1.dp.toPx(); val right = edge + state.camera.ruler(96.0).points.toFloat() * density; val low = size.height - edge
            val line = Path().apply { moveTo(edge, edge); lineTo(edge, low); lineTo(right, low); lineTo(right, edge) }
            drawPath(line, ink, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}
