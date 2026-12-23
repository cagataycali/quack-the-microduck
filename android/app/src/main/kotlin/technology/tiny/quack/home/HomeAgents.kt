package technology.tiny.quack.home

import android.text.format.DateFormat
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Heading
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.Screen
import technology.tiny.quack.call.VoiceSession
import technology.tiny.quack.flock.bigText
import technology.tiny.quack.kit.AgentsInfo
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.SharedKind
import technology.tiny.quack.kit.ThinkerInfo
import technology.tiny.quack.kit.unasked
import technology.tiny.quack.kit.words
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.reduceMotion
import technology.tiny.quack.look.symbol
import technology.tiny.quack.twin.StageMeter

/** What the dashboard says about its agents, kept while other tabs are open. */
private class HomeMinds {
    var info by mutableStateOf<AgentsInfo?>(null); private set
    var trouble by mutableStateOf("")
    var busy by mutableStateOf(false)
    fun take(found: AgentsInfo) { info = found; trouble = ""; GlanceKeeper.shared.agents = found }
    suspend fun load(flock: Flock) {
        try { take(flock.api.agents()) } catch (e: CancellationException) { throw e } catch (e: Exception) { if (info == null) trouble = e.words }
    }
}

/** Voice and the Thinker: whether they are on, and the switch. */
@Composable
internal fun HomeAgents(id: String, modifier: Modifier = Modifier) {
    StageMeter.count("agents")
    val flock = LocalFlock.current
    val model = AppModel.shared
    val minds = retain(flock) { HomeMinds() }
    var asks by remember { mutableStateOf(false) }
    val name = flock.about.firstOrNull { it.id == id }?.name ?: "The duck"
    val info = minds.info
    val thinker = info?.thinkers?.get(id)
    val costs = costs(flock, thinker)
    // Agents change when somebody works or the conversation moves; a slow look catches the rest.
    LaunchedEffect(id, flock.working, flock.connection == Flock.Connection.open) {
        while (true) { minds.load(flock); delay(if (minds.trouble.isEmpty()) 20_000 else 6000) }
    }
    fun turn(on: Boolean) {
        val wish = thinker?.settings?.copy(on = on) ?: return
        minds.busy = true
        // In the app's own scope, so that a change that was sent is finished also when another tab opens.
        model.scope.launch {
            try { minds.take(model.sharing { flock.api.set(wish, id) }) } catch (_: CancellationException) {} catch (e: Exception) { model.say(e.words, bad = true) }
            minds.busy = false
        }
    }
    /** The first time, the question about the AI service also says what it costs, so there is one question and not two. */
    fun wantThinker() = model.scope.launch {
        try {
            val sharing = flock.api.unasked(SharedKind.thinker)
            if (sharing == null) asks = true else if (model.allows(sharing, note = costs)) turn(true)
        } catch (e: CancellationException) { throw e } catch (e: Exception) { model.say(e.words, bad = true) }
    }

    Column(modifier, Arrangement.spacedBy(8.dp)) {
        Heading("Agents") { TextButton({ model.go(Screen.agents) }) { Text("All agents"); Icon(symbol("chevron.right"), null, Modifier.size(18.dp)) } }
        val voice = model.voice
        val both: @Composable (Modifier) -> Unit = { each ->
            Tile("Voice", "waveform", voiceText(voice, info, minds.trouble, id, name), each, voice.isOn, voice.state == VoiceSession.State.On, voice.isOn || info?.locked == false && info.voice.ready, Screen.call) { on ->
                if (on) { voice.start(); model.go(Screen.call) } else voice.stop()
            }
            Tile(
                "Thinker", "brain", thinkerText(info, thinker, minds.trouble), each, thinker?.on == true, thinker?.thinking == true,
                !minds.busy && thinker != null && !info.locked && (info.model || thinker.on), Screen.agents,
            ) { on -> if (on) wantThinker() else turn(false) }
        }
        if (bigText) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { both(Modifier.fillMaxWidth()) }
        else Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(12.dp)) { both(Modifier.weight(1f).fillMaxHeight()) }
    }
    if (asks) AlertDialog(
        { asks = false }, containerColor = Theme.paper, titleContentColor = Theme.ink, textContentColor = Theme.sub,
        title = { Text("Let $name think for itself?", style = MaterialTheme.typography.titleLarge) }, text = { Text(costs, style = MaterialTheme.typography.bodyLarge) },
        confirmButton = { Button({ asks = false; turn(true) }) { Text("Turn the Thinker on") } },
        dismissButton = {
            TextButton({ asks = false }) { Text("Cancel") }
            TextButton({ asks = false; model.go(Screen.agents) }) { Text("Choose its settings first") }
        },
    )
}

private fun voiceText(voice: VoiceSession, info: AgentsInfo?, trouble: String, id: String, name: String): String = voice.words ?: when {
    info == null -> trouble.ifEmpty { "Looking…" }
    info.locked -> "Not available in a local preview"
    info.voice.devices.any { it.slug == id && it.active } -> "$name is in a call"
    info.voice.ready -> "Call and talk"
    else -> "Needs a voice key"
}
/** What the call says of itself. Null when there is none. */
private val VoiceSession.words: String?
    get() = when (val now = state) {
        VoiceSession.State.Connecting -> "Calling…"
        VoiceSession.State.On -> line.ifEmpty { "On a call" }
        is VoiceSession.State.Ended -> now.reason.ifEmpty { null }
        VoiceSession.State.Off -> null
    }

@Composable
private fun thinkerText(info: AgentsInfo?, thinker: ThinkerInfo?, trouble: String): String {
    val clock = DateFormat.getTimeFormat(LocalContext.current)
    return when {
        info == null || thinker == null -> trouble.ifEmpty { "Looking…" }
        info.locked -> "Not available in a local preview"
        thinker.error.isNotEmpty() -> thinker.error
        thinker.thinking -> "Thinking now"
        !thinker.on -> if (info.model) "Off" else "Needs a model"
        thinker.last.isNotEmpty() -> thinker.last
        thinker.next > 0 -> "Next look at " + clock.format(Date((thinker.next * 1000).toLong()))
        else -> "On"
    }
}
private fun costs(flock: Flock, thinker: ThinkerInfo?): String {
    if (flock.api.dashboard.isDemo) return "The demo's thoughts are written in advance. Nothing is sent or billed."
    val minutes = thinker?.minutes ?: 0
    return (if (minutes == 0) "It looks around all the time" else "It looks around every $minutes minutes") +
        ", also while Quack is closed, and each look uses your paid model key. It moves only where you allowed that."
}

@Composable
private fun Tile(title: String, sign: String, text: String, modifier: Modifier, on: Boolean, live: Boolean, enabled: Boolean, open: Screen, set: (Boolean) -> Unit) {
    val ground by animateColorAsState(if (on) Theme.mint else Theme.paper, label = "ground")
    Surface({ AppModel.shared.go(open) }, modifier, shape = RoundedCornerShape(Theme.radius), color = ground, contentColor = Theme.ink, border = if (on) null else BorderStroke(1.dp, Theme.line)) {
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Sign(sign, on, live)
                Spacer(Modifier.weight(1f))
                Switch(on, set, Modifier.semantics { contentDescription = title }, enabled = enabled)
            }
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodySmall, color = Theme.sub, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}
/** It breathes while the agent works. */
@Composable
private fun Sign(name: String, on: Boolean, live: Boolean) {
    val breath = if (!live || reduceMotion()) null else rememberInfiniteTransition(label = "live").animateFloat(1f, 0.35f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "live")
    Icon(symbol(name), null, Modifier.size(26.dp).graphicsLayer { alpha = breath?.value ?: 1f }, tint = if (on) Theme.green else Theme.sub)
}
