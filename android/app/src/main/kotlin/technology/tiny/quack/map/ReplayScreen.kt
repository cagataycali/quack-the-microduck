package technology.tiny.quack.map

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import technology.tiny.quack.app.Card
import technology.tiny.quack.app.Chip
import technology.tiny.quack.app.Page
import technology.tiny.quack.app.low
import technology.tiny.quack.app.windowSize
import technology.tiny.quack.kit.About
import technology.tiny.quack.kit.MapArea
import technology.tiny.quack.kit.MapCamera
import technology.tiny.quack.kit.MapLength
import technology.tiny.quack.kit.MapSize
import technology.tiny.quack.kit.MapViewport
import technology.tiny.quack.kit.Replay
import technology.tiny.quack.kit.near
import technology.tiny.quack.kit.titled
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.monospacedDigit
import technology.tiny.quack.look.symbol
import technology.tiny.quack.twin.TwinView

/** The clock of a replay. Only what shows the time reads it, so that the page around it stays as it is. */
@Stable
private class Player(val length: Double) {
    var time by mutableDoubleStateOf(0.0)
    var playing by mutableStateOf(true)
    fun turn() { if (!playing && time >= length) time = 0.0; playing = !playing }
    suspend fun run() {
        var last = withFrameNanos { it }
        while (playing) withFrameNanos { now ->
            // As often as the recording has a new frame to show.
            if (now - last < 30_000_000) return@withFrameNanos
            time = min(length, time + (now - last) / 1e9); last = now
            if (time >= length) playing = false
        }
    }
}

/** A recording on the 3D duck, with the way it went and what it did. */
@Composable
fun ReplayScreen(replay: Replay, about: About) = Page(replay.take.moment(LocalContext.current)) { room ->
    val player = retain { Player(replay.length) }
    LaunchedEffect(player.playing) { if (player.playing) player.run() }
    if (windowSize().low) Row(Modifier.fillMaxSize().padding(room).padding(start = 16.dp, end = 16.dp, bottom = 10.dp), Arrangement.spacedBy(16.dp)) {
        Stage(replay, about, player, Modifier.weight(1f).fillMaxHeight())
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(14.dp)) { Controls(player); Story(replay, about, player) }
    } else Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(room), Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 680.dp).padding(16.dp), Arrangement.spacedBy(18.dp)) {
            Stage(replay, about, player, Modifier.fillMaxWidth().height(320.dp)); Controls(player); Story(replay, about, player)
        }
    }
}
@Composable
private fun Stage(replay: Replay, about: About, player: Player, modifier: Modifier) = Box(modifier.clip(RoundedCornerShape(28.dp)).background(Theme.paper)) {
    TwinView(replay.duck(about, player.time), Modifier.fillMaxSize())
    Chip("Recording", Modifier.padding(12.dp), color = Theme.pane)
    if (replay.walked > 0.1) Trail(replay, player, Modifier.align(Alignment.BottomEnd).padding(12.dp).size(96.dp))
}
@Composable
private fun Controls(player: Player) = Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
    FilledIconButton(player::turn, Modifier.size(56.dp)) { Icon(symbol(if (player.playing) "pause.fill" else "play.fill"), if (player.playing) "Pause" else "Play", Modifier.size(28.dp)) }
    Column(Modifier.weight(1f)) {
        Slider(
            player.time.toFloat(), { player.playing = false; player.time = it.toDouble() }, Modifier.semantics { contentDescription = "Time"; stateDescription = Replay.clock(player.time) },
            valueRange = 0f..max(0.1, player.length).toFloat(),
        )
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            for (time in listOf(player.time, player.length)) Text(Replay.clock(time), style = MaterialTheme.typography.labelMedium.monospacedDigit(), color = Theme.sub)
        }
    }
}
@Composable
private fun Story(replay: Replay, about: About, player: Player) {
    val chapters by produceState(emptyList<Replay.Chapter>(), replay) { value = withContext(Dispatchers.Default) { replay.chapters { name -> about.moves.firstOrNull { it.name == name }?.label ?: name.titled } } }
    val at by remember(chapters) { derivedStateOf { chapters.indexOfFirst { player.time >= it.start && player.time < it.start + max(0.3, it.seconds) } } }
    Card(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Fact("Walked", MapLength.words(replay.walked))
            val from = replay.frames.firstOrNull()?.battery; val to = replay.frames.lastOrNull()?.battery
            if (from != null && to != null) Fact("Battery", if (from == to) "${near(from)}%" else "${near(from)}% to ${near(to)}%")
            if (chapters.size > 1) {
                Line()
                Column {
                    chapters.forEachIndexed { i, chapter ->
                        val now = i == at
                        Row(Modifier.clickable { player.time = chapter.start }.heightIn(min = 48.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                            Text(chapter.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontWeight = if (now) FontWeight.SemiBold else null, color = if (now) Theme.green else Theme.ink)
                            Text("${Replay.clock(chapter.start)} · ${String.format(Locale.ROOT, "%.1f s", chapter.seconds)}", style = MaterialTheme.typography.bodyMedium.monospacedDigit(), color = Theme.sub)
                        }
                    }
                }
            }
        }
    }
}

/** The way it went, seen from above. */
@Composable
private fun Trail(replay: Replay, player: Player, modifier: Modifier) {
    // Enough points for a thumbnail.
    val spots = remember(replay) { replay.frames.mapNotNull { it.spot }.let { all -> all.filterIndexed { i, _ -> i % max(1, all.size / 240) == 0 } } }
    val c = Theme.colors
    Canvas(modifier.background(c.paper.copy(alpha = 0.85f), RoundedCornerShape(16.dp)).semantics { contentDescription = "The way it went, seen from above" }) {
        val first = spots.firstOrNull() ?: return@Canvas
        val view = MapViewport(MapSize(size.width.toDouble(), size.height.toDouble()), 10.0 * density, 10.0 * density, 10.0 * density, 10.0 * density)
        val camera = MapCamera.fitting(spots.fold(MapArea(first, 0.15)) { all, spot -> all.including(spot, 0.05) }, view, closest = 400.0 * density)
        fun at(spot: technology.tiny.quack.kit.MapSpot) = camera.point(spot, view).let { androidx.compose.ui.geometry.Offset(it.x.toFloat(), it.y.toFloat()) }
        val way = Path()
        spots.forEachIndexed { i, spot -> at(spot).let { if (i == 0) way.moveTo(it.x, it.y) else way.lineTo(it.x, it.y) } }
        drawPath(way, c.green, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        replay.frame(player.time)?.spot?.let { here -> drawCircle(Color.White, 6.dp.toPx(), at(here)); drawCircle(c.amber, 4.5.dp.toPx(), at(here)) }
    }
}
