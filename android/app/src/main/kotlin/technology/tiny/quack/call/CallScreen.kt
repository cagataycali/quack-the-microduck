package technology.tiny.quack.call

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Args
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.LocalPath
import technology.tiny.quack.app.Page
import technology.tiny.quack.app.RowLine
import technology.tiny.quack.app.Screen
import technology.tiny.quack.app.Section
import technology.tiny.quack.app.SectionScope
import technology.tiny.quack.call.VoiceSession.State
import technology.tiny.quack.call.VoiceSession.Through
import technology.tiny.quack.drive.ControlsNotice
import technology.tiny.quack.kit.AgentsInfo
import technology.tiny.quack.kit.DuckAudio
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.words
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol
import technology.tiny.quack.onboarding.NextButton
import technology.tiny.quack.settings.Haptic

/** Lies above the Talk tab. The call goes on when this screen closes. */
@Composable
fun CallScreen() {
    val flock = LocalFlock.current
    val voice = AppModel.shared.voice
    var info by retain { mutableStateOf<AgentsInfo?>(null) }
    var trouble by retain { mutableStateOf("") }
    val plan = CallPlan(flock, info, trouble, voice.through)
    val beside = sideways

    Page(if (voice.isOn) "" else "Voice call", bottom = { if (!voice.isOn && !beside) BottomAction { CallAction(plan) } }) { room ->
        AnimatedContent(voice.isOn, label = "call") { on -> if (on) CallStage(room) else CallStart(plan, room) }
    }
    PhoneReasonView()

    Haptic(HapticFeedbackType.Confirm, voice.state) { voice.state == State.On }
    Haptic(HapticFeedbackType.Reject, voice.state) { voice.state is State.Ended }
    DisposableEffect(Unit) { voice.isShown = true; onDispose { voice.isShown = false } }
    if (!voice.isOn) Again(flock) {
        try { info = flock.api.agents(); trouble = "" } catch (e: CancellationException) { throw e } catch (e: Exception) { trouble = e.words }
    }
    // `--es call YES` calls through this phone, `--es call duck` through the duck's own microphone.
    val way = Args.string("call") ?: return
    LaunchedEffect(Unit) { delay(1000); voice.start(if (way == "duck") flock.about.firstOrNull()?.let { Through.Duck(it.id) } ?: Through.Phone else Through.Phone) }
}

/** With whose microphone the next call would go, and what is in its way. */
private class CallPlan(private val flock: Flock, val info: AgentsInfo?, private val trouble: String, private val chosen: Through) {
    val devices: List<DuckAudio> = info?.voice?.devices ?: emptyList()
    /** The chosen way, or this phone when that duck cannot be called any more. */
    val way: Through = if (chosen is Through.Duck && info != null && devices.none { it.slug == chosen.id }) Through.Phone else chosen
    val name: String get() = if (way is Through.Duck) flock.calm.duck(way.id)?.name ?: "your duck" else flock.calm.focus?.name ?: "your ducks"
    val isLoading: Boolean get() = info == null && trouble.isEmpty()

    /** Why no call can start now. `help` is the screen that helps. */
    class Blocked(val text: String, val help: Screen? = null)
    val blocked: Blocked? get() {
        if (flock.connection != Flock.Connection.open) return Blocked("Waiting for the dashboard.")
        if (info == null) return Blocked(trouble.ifEmpty { "Checking the voice." })
        if (info.locked) return Blocked("This is a local preview. It has no voice.")
        if (!info.voice.ready) return Blocked("Choose a voice and add its key first.", Screen.agents)
        if (way !is Through.Duck) return if (info.voice.active) Blocked("Voice is in use on another screen. End that call first.") else null
        val device = devices.firstOrNull { it.slug == way.id } ?: return null
        return when {
            device.active -> Blocked("${device.name} is in a call already.")
            device.connected -> null
            device.paired -> Blocked("${device.name}'s microphone is not connected. Start its audio bridge.")
            else -> Blocked("Pair ${device.name}'s microphone on the dashboard, under Agents, Voice.")
        }
    }
}

@Composable
private fun CallStart(plan: CallPlan, room: PaddingValues) {
    val flock = LocalFlock.current
    val voice = AppModel.shared.voice
    StartPage((flock.calm.focus ?: flock.calm.targets.firstOrNull())?.id, if (plan.devices.isEmpty()) 210.dp else 120.dp, room, { CallAction(plan) }) {
        StartWords("Talk with ${plan.name}", "Speak as you would to a person. Interrupt whenever you like.")
        (voice.state as? State.Ended)?.let { Ending(it.reason, "phone.down.fill", voice.denied) }
        if (plan.devices.isNotEmpty()) Ways(plan)
        if (plan.info?.voice?.ready == true) {
            // Talking works without the controls; moving does not.
            if (flock.whyNot != null) ControlsNotice()
            Note(plan)
        }
    }
}

@Composable
private fun Ways(plan: CallPlan) {
    val here = device
    Section("Microphone and speaker") {
        way(plan, Through.Phone, "This $here", "You can lock it and keep talking", "iphone.gen3")
        for (duck in plan.devices) {
            val detail = if (duck.connected) "Its own microphone and speaker" else if (duck.paired) "Its microphone is not connected" else "Its microphone is not paired"
            way(plan, Through.Duck(duck.slug), duck.name, detail, "bird.fill")
        }
    }
}
private fun SectionScope.way(plan: CallPlan, to: Through, title: String, detail: String, sign: String) = item({ AppModel.shared.voice.through = to }) {
    val on = plan.way == to
    RowLine(title, detail, leading = { Icon(symbol(sign), null, tint = Theme.green) }, modifier = Modifier.semantics { selected = on }) {
        // Its place stays when it goes, so that the words do not move.
        Box(Modifier.size(24.dp)) { if (on) Icon(symbol("checkmark"), null, tint = Theme.green) }
    }
}

@Composable
private fun Note(plan: CallPlan) {
    val voice = plan.info?.voice ?: return
    val provider = voice.options.firstOrNull { it.id == voice.provider }?.label ?: "the voice provider"
    Column(Modifier.padding(horizontal = if (sideways) 0.dp else 12.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
        Small(
            if (LocalFlock.current.api.dashboard.isDemo) "The demo plays an example call. Your voice stays on this device, and nothing is billed."
            else "Sound goes to $provider while the call runs, and is billed to your account.",
        )
        if (plan.way != Through.Phone) Small("Keep Quack open during the call. Anyone near ${plan.name} can talk to it.")
    }
}
/** The small print of a start screen. It begins where the other words begin. */
@Composable
internal fun Small(text: String) = Text(text, if (sideways) Modifier.fillMaxWidth() else Modifier, style = MaterialTheme.typography.bodySmall, color = Theme.sub, textAlign = if (sideways) TextAlign.Start else TextAlign.Center)

@Composable
private fun CallAction(plan: CallPlan) {
    val path = LocalPath.current
    val voice = AppModel.shared.voice
    val blocked = plan.blocked
    if (blocked != null) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (plan.isLoading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        Text(blocked.text, style = MaterialTheme.typography.bodyMedium, color = Theme.amberText, textAlign = TextAlign.Center)
    }
    val help = blocked?.help
    if (help != null) NextButton("Open Agents") { path.push(help) }
    else NextButton(if (voice.state is State.Ended) "Call again" else "Call", icon = "phone.fill", enabled = blocked == null) { voice.start(plan.way) }
}
