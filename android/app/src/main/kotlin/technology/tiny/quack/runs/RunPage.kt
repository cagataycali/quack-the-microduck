package technology.tiny.quack.runs

import android.text.format.DateUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import java.util.Locale
import kotlinx.coroutines.CancellationException
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Args
import technology.tiny.quack.app.Card
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.LocalPath
import technology.tiny.quack.app.Loading
import technology.tiny.quack.app.Page
import technology.tiny.quack.app.Question
import technology.tiny.quack.app.Unavailable
import technology.tiny.quack.app.windowSize
import technology.tiny.quack.kit.CareWords
import technology.tiny.quack.kit.Replay
import technology.tiny.quack.kit.Run
import technology.tiny.quack.kit.RunShelf
import technology.tiny.quack.kit.Shell
import technology.tiny.quack.kit.detail
import technology.tiny.quack.kit.words
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.monospacedDigit
import technology.tiny.quack.look.symbol
import technology.tiny.quack.moves.SoftButton
import technology.tiny.quack.moves.sliderColors
import technology.tiny.quack.settings.Haptic
import technology.tiny.quack.talk.MarkdownText
import technology.tiny.quack.twin.TwinView

/** What the page shows. It stays while another tab is open. */
private class RunLook(first: Run) {
    var run by mutableStateOf(first)
    var player by mutableStateOf<RunPlayer?>(null)
    var trouble by mutableStateOf<String?>(null)
}

/** One run: look at it again, see why it went as it did, and say how it was. */
@Composable
fun RunPage(shelf: RunShelf, first: Run) {
    val context = LocalContext.current
    val path = LocalPath.current
    val work = rememberCoroutineScope()
    val look = retain { RunLook(first) }
    val run = look.run
    val player = look.player
    var round by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var syncing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()

    LaunchedEffect(run.id, round) {
        if (look.player?.detail?.run?.id == run.id) return@LaunchedEffect
        look.player = null; look.trouble = null
        try { look.player = RunPlayer(shelf.api.detail(run = run.id), shelf.api).also(::picture) } catch (e: CancellationException) { throw e } catch (e: Exception) { look.trouble = e.words }
        scroll.scrollTo(0)
    }
    DisposableEffect(player) { player?.enter(context, work); onDispose { player?.leave() } }
    LifecycleStartEffect(player) { onStopOrDispose { player?.pause() } }

    Page(DateUtils.formatDateTime(context, run.date.toEpochMilli(), DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_ALL), actions = {
        Box {
            IconButton({ menu = true }) { Icon(symbol("ellipsis"), "More") }
            DropdownMenu(menu, { menu = false }, shape = RoundedCornerShape(16.dp), containerColor = Theme.paper) {
                DropdownMenuItem({ Text("Export this run") }, { menu = false; exporting = true }, leadingIcon = { Icon(symbol("square.and.arrow.up"), null) })
                if (shelf.info?.canSync == true) DropdownMenuItem({ Text("Send to Hugging Face") }, { menu = false; syncing = true }, leadingIcon = { Icon(symbol("arrow.triangle.2.circlepath"), null) })
                HorizontalDivider(color = Theme.line)
                val red = MaterialTheme.colorScheme.error
                DropdownMenuItem({ Text("Delete run", color = red) }, { menu = false; deleting = true }, leadingIcon = { Icon(symbol("trash"), null, tint = red) })
            }
        }
    }) { room ->
        when {
            player != null -> Box(Modifier.fillMaxSize().verticalScroll(scroll).padding(room).padding(horizontal = Theme.edge).padding(top = 4.dp, bottom = 28.dp), Alignment.TopCenter) {
                val stage: @Composable () -> Unit = { RunStage(player); RunNow(player) }
                val review: @Composable () -> Unit = { RunReview(shelf, run, { look.run = it }, shelf.next(after = run.id)?.let { next -> { look.run = next } }) }
                if (windowSize().width >= 840.dp) Row(Modifier.widthIn(max = 1200.dp), Arrangement.spacedBy(20.dp)) {
                    Column(Modifier.weight(1.2f), Arrangement.spacedBy(16.dp)) { stage(); RunCharts(player) }
                    Column(Modifier.weight(1f), Arrangement.spacedBy(16.dp)) { About(run); review(); RunSteps(player) }
                } else Column(Modifier.widthIn(max = 640.dp), Arrangement.spacedBy(16.dp)) { About(run); stage(); review(); RunSteps(player); RunCharts(player) }
            }
            look.trouble != null -> Unavailable("This run did not open", "film.stack", text = look.trouble!!, room = room) { SoftButton("Try again") { round += 1 } }
            else -> Loading("Opening the run…", Modifier.padding(room))
        }
    }
    if (exporting) ExportSheet(shelf.api, RunScope(run)) { exporting = false }
    if (syncing) SyncSheet(shelf.api, RunScope(run)) { syncing = false }
    if (deleting) Question("Delete this run?", "It is deleted from the dashboard with its pictures, video and sound. It cannot be brought back.", "Delete", { deleting = false }, danger = true) {
        AppModel.shared.attempt { shelf.delete(run.id); path.back(); "The run is deleted" }
    }
}
/** For pictures: `--es runAt <seconds>` and `runLook twin|camera|video`. */
private fun picture(player: RunPlayer) {
    Args.string("runAt")?.toDoubleOrNull()?.let(player::seek)
    Args.string("runLook")?.let { name -> RunPlayer.Look.entries.firstOrNull { it.name == name } }?.let(player::show)
}

@Composable
private fun About(run: Run) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
    val facts = listOf(LocalFlock.current.called(run.duck), if (run.mode == "sim") "Simulated" else "Real", starter(run.source), Replay.clock(run.seconds))
    Text(run.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
    Text(facts.joinToString(" · "), style = MaterialTheme.typography.bodyLarge, color = Theme.sub)
    if (run.prompt.isNotEmpty() && run.prompt != run.task) Text("“${run.prompt}”", Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodyLarge, color = Theme.sub)
    if (run.reply.isNotEmpty()) Surface(Modifier.fillMaxWidth().padding(top = 4.dp), RoundedCornerShape(14.dp), Theme.mint, Theme.ink) { MarkdownText(run.reply, Modifier.padding(12.dp)) }
}

/** What the duck did and saw at the playhead, with one bar for everything. */
@Composable
private fun RunStage(player: RunPlayer) {
    val duck = LocalFlock.current.about.firstOrNull { it.id == player.detail.run.duck }
    val name = duck?.name ?: player.detail.run.duck
    Card(Modifier.fillMaxWidth(), padding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.fillMaxWidth().aspectRatio(4f / 3).clip(RoundedCornerShape(14.dp)).background(if (player.look == RunPlayer.Look.twin) Theme.stage else Color.Black), Alignment.Center) {
                when (player.look) {
                    RunPlayer.Look.twin -> Twin(player, name, duck?.color ?: Shell.cream)
                    RunPlayer.Look.camera -> player.picture?.let { Image(it, "What $name saw", Modifier.fillMaxSize(), contentScale = ContentScale.Fit) } ?: CircularProgressIndicator(color = Color.White)
                    RunPlayer.Look.video -> {
                        val video = player.video
                        if (video != null) RunVideo(video, Modifier.fillMaxSize().semantics { contentDescription = "Video of the run" })
                        else if (player.trouble == null) Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            CircularProgressIndicator(color = Color.White)
                            Text(player.loading ?: "Loading the video…", color = Color.White, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            if (player.looks.size > 1) SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                player.looks.forEachIndexed { at, one ->
                    SegmentedButton(
                        player.look == one, { player.show(one) }, SegmentedButtonDefaults.itemShape(at, player.looks.size), icon = {},
                        colors = SegmentedButtonDefaults.colors(activeContainerColor = Theme.mint, activeContentColor = Theme.green, activeBorderColor = Theme.line, inactiveContainerColor = Color.Transparent, inactiveContentColor = Theme.ink, inactiveBorderColor = Theme.line),
                    ) { Text(one.title) }
                }
            }
            player.trouble?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Theme.amberText) }
            Scrubber(player)
        }
    }
}
@Composable
private fun Twin(player: RunPlayer, name: String, color: Shell) {
    // Ten samples a second: between two of them the figure stays as it is.
    val duck by remember(player, name, color) { derivedStateOf { player.detail.duck(player.t, name, color) } }
    TwinView(duck, Modifier.fillMaxSize())
}

@Composable
private fun Scrubber(player: RunPlayer) {
    Haptic(HapticFeedbackType.ContextClick, player.playing)
    Column {
        val whole = maxOf(player.end, 0.1).toFloat()
        Slider(
            player.t.toFloat(), { player.pause(); player.seek(it.toDouble()) },
            Modifier.fillMaxWidth().semantics { contentDescription = "Position"; stateDescription = "${Math.round(player.t)} of ${Math.round(player.end)} seconds" }, valueRange = 0f..whole, colors = sliderColors(),
        )
        val small = MaterialTheme.typography.bodySmall.monospacedDigit()
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text(Replay.clock(player.t), style = small, color = Theme.sub)
            Text(Replay.clock(player.end), style = small, color = Theme.sub)
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(24.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            IconButton({ player.seek(player.t - 5) }) { Icon(symbol("gobackward.5"), "Back five seconds", Modifier.size(28.dp), tint = Theme.sub) }
            Surface({ player.toggle() }, Modifier.size(60.dp), shape = CircleShape, color = Theme.green, contentColor = Theme.onGreen) {
                Box(contentAlignment = Alignment.Center) { Icon(symbol(if (player.playing) "pause.fill" else "play.fill"), if (player.playing) "Pause" else "Play", Modifier.size(32.dp)) }
            }
            if (player.canHear) IconButton({ player.toggleSound() }) {
                val on = player.sound != null
                Icon(symbol(if (on) "speaker.wave.2.fill" else "speaker.slash.fill"), if (on) "Sound off" else "Play the recorded sound", Modifier.size(28.dp), tint = if (on) Theme.green else Theme.sub)
            } else Spacer(Modifier.size(48.dp))
        }
    }
}

/** What it was doing at the playhead, in words. */
@Composable
private fun RunNow(player: RunPlayer) {
    val now by remember(player) { derivedStateOf { player.detail.sample(player.t) } }
    val s = now ?: return
    Card(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(CareWords.spoken(s.effect ?: s.policy ?: "Idle"), style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Forward" to "m/s", "Left" to "m/s", "Turn" to "rad/s").forEachIndexed { i, (name, unit) ->
                    Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                        Text(s.applied.getOrNull(i)?.let { String.format(Locale.getDefault(), "%.2f", it) } ?: "—", style = MaterialTheme.typography.titleMedium.monospacedDigit())
                        Text("$name, $unit", style = MaterialTheme.typography.bodySmall, color = Theme.sub)
                    }
                }
            }
            fun words(all: List<String>) = all.joinToString(", ", transform = CareWords::spoken).lowercase()
            val said = listOfNotNull(if (s.fallen) "It has fallen" else null, if (s.held) "Somebody holds it" else null, if (s.limits.isEmpty()) null else "Held back by ${words(s.limits)}")
            for (one in said) Fact("exclamationmark.triangle.fill", one, Theme.amberText)
            if (s.sees.isNotEmpty()) Fact("eye.fill", "Sees ${words(s.sees)}", Theme.sub)
        }
    }
}
@Composable
private fun Fact(sign: String, text: String, color: Color) = Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    Icon(symbol(sign), null, Modifier.size(20.dp), tint = color)
    Text(text, style = MaterialTheme.typography.bodyMedium, color = color)
}
