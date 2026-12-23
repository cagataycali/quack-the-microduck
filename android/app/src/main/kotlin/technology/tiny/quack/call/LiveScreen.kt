package technology.tiny.quack.call

import android.Manifest
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.CancellationException
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Args
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.LocalPath
import technology.tiny.quack.app.Page
import technology.tiny.quack.app.Screen
import technology.tiny.quack.app.Section
import technology.tiny.quack.app.Unavailable
import technology.tiny.quack.call.LiveSession.State
import technology.tiny.quack.drive.ControlsNotice
import technology.tiny.quack.flock.DuckPicker
import technology.tiny.quack.kit.AgentsInfo
import technology.tiny.quack.kit.DriveNotice
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.LiveSessionNeed
import technology.tiny.quack.kit.LiveSessionNeed.Permission
import technology.tiny.quack.kit.LiveSessionNeed.Way
import technology.tiny.quack.kit.LiveSessionStart
import technology.tiny.quack.kit.words
import technology.tiny.quack.look.Theme
import technology.tiny.quack.onboarding.NextButton
import technology.tiny.quack.settings.Haptic
import technology.tiny.quack.settings.Kept

/** Seconds between two looks. */
private var pace by Kept("livePace", 6, String::toIntOrNull, Int::toString)

/** Lies above the Talk tab. The session goes on while other screens of the app are open. */
@Composable
fun LiveScreen() {
    val flock = LocalFlock.current
    val model = AppModel.shared
    val live = model.session
    var info by retain { mutableStateOf<AgentsInfo?>(null) }
    var trouble by retain { mutableStateOf("") }
    val calm = flock.calm
    val duck = if (live.isOn) calm.duck(live.duck) else calm.focus ?: calm.ducks.singleOrNull()
    val needs = if (duck == null || live.isOn) emptyList() else needs(flock, duck, info, trouble)
    val window = LocalActivity.current?.window
    val beside = sideways
    val start: (@Composable () -> Unit)? = if (duck == null || needs.isNotEmpty()) null else ({ NextButton("Start", icon = "eye.fill") { live.start(duck.id, pace, window) } })

    Page(
        if (live.isOn) duck?.name ?: "" else "Live session", actions = { if (!live.isOn && flock.about.size > 1) DuckPicker() },
        bottom = {
            // While something is missing, the way to it matters, and a dead button would only cover it.
            if (!live.isOn && !beside && start != null) BottomAction { start() }
        },
    ) { room ->
        AnimatedContent(if (duck == null) null else live.isOn, label = "live") { on ->
            when {
                on == null || duck == null -> Choose(room)
                on -> LiveStage(duck, room)
                else -> LiveStart(duck, needs, info, room, start) { info = it }
            }
        }
    }
    PhoneReasonView()

    Haptic(HapticFeedbackType.Confirm, live.state) { live.state == State.On }
    Haptic(HapticFeedbackType.Reject, live.state) { live.state is State.Ended }
    Haptic(HapticFeedbackType.ContextClick, live.reactions.lastOrNull()) { live.isOn }
    DisposableEffect(Unit) { live.isShown = true; onDispose { live.isShown = false } }
    if (!live.isOn) Again(flock) {
        try {
            info = flock.api.agents(); trouble = ""
            val new = try { flock.api.settings() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
            if (new != null && model.settings != new) model.settings = new
        } catch (e: CancellationException) { throw e } catch (e: Exception) { trouble = e.words }
    }
    if (Args.bool("live") && duck != null) LaunchedEffect(needs.isEmpty()) { if (needs.isEmpty() && live.state == State.Off) live.start(duck.id, pace, window) }
}

/** What is still missing. Read again when somebody comes back from the phone's Settings. */
@Composable
private fun needs(flock: Flock, duck: Duck, info: AgentsInfo?, trouble: String): List<LiveSessionNeed> {
    val activity = LocalActivity.current
    var visits by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { visits += 1; onPauseOrDispose {} }
    val (microphone, camera) = remember(visits, AppModel.shared.session.state) {
        if (activity == null) Permission.askable to Permission.askable
        else PhoneReason.state(activity, Manifest.permission.RECORD_AUDIO) to if (PhoneCamera.exists(activity)) PhoneReason.state(activity, Manifest.permission.CAMERA) else Permission.missing
    }
    if (flock.connection != Flock.Connection.open) return listOf(LiveSessionNeed("offline", "Waiting for the dashboard.", Way.none))
    if (info == null && trouble.isNotEmpty()) return listOf(LiveSessionNeed("loading", trouble, Way.none))
    return LiveSessionNeed.missing(info, duck, AppModel.shared.settings, flock.whyNot, microphone, camera)
}

@Composable
private fun Choose(room: PaddingValues) {
    val flock = LocalFlock.current
    Unavailable("Choose one duck", "eye.fill", text = "A live session is with one duck at a time.", room = room) {
        for (duck in flock.about) FilledTonalButton({ AppModel.shared.show(duck.id) }) { Text(duck.name) }
    }
}

@Composable
private fun LiveStart(duck: Duck, needs: List<LiveSessionNeed>, info: AgentsInfo?, room: PaddingValues, start: (@Composable () -> Unit)?, changed: (AgentsInfo) -> Unit) {
    val live = AppModel.shared.session
    val here = "this $device"
    val senses = if (!duck.isReal) "It sees and hears through $here." else {
        val hearsItself = info?.voice?.devices?.firstOrNull { it.slug == duck.id }?.connected == true
        "It sees through its own camera and hears through ${if (hearsItself) "its own microphone" else here}."
    }
    StartPage(duck.id, if (needs.isEmpty()) 170.dp else 120.dp, room, start?.let { { it() } }) {
        StartWords("Let ${duck.name} look around", "$senses It answers with an expression and a line, and never walks.")
        (live.state as? State.Ended)?.let { if (live.duck == duck.id) Ending(it.reason, "eye.slash.fill", live.denied) }
        if (needs.isNotEmpty()) Missing(duck, needs, info, changed)
        // On a preview no choice helps, so none is offered.
        if (needs.none { it.id == "locked" }) {
            Section {
                choice("Looks", pace, LiveSessionStart.paces, { if (it == 60) "Every minute" else "Every $it seconds" }) { pace = it }
                if (!duck.isReal) choice("Camera", live.front, listOf(true, false), { if (it) "Front" else "Back" }) { live.front = it }
            }
            Small(
                if (LocalFlock.current.api.dashboard.isDemo) "The demo only pretends to look and listen. Pictures and sound stay on this device, and nothing is billed."
                else "Every look costs money. At this pace that is up to ${LiveSessionStart.turns(pace)} a minute. Each sends a 4-second clip to OpenAI and can take several requests billed to your account. It runs until you end it.",
            )
        }
    }
}

@Composable
private fun Missing(duck: Duck, needs: List<LiveSessionNeed>, info: AgentsInfo?, changed: (AgentsInfo) -> Unit) {
    // The notice about the controls is a card of its own, with its own button. It has none for a duck that only finishes a
    // gesture, so that is said here.
    val notice = needs.any { it.way == Way.controls } && DriveNotice.all(LocalFlock.current.calm.targets).isNotEmpty()
    val rest = needs.filter { !notice || it.way != Way.controls }
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        if (rest.isEmpty()) Text("Before you start", Modifier.padding(start = 16.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall, color = Theme.green)
        else Section("Before you start") {
            for (need in rest) item {
                Column(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(10.dp)) {
                    Text(need.text, style = MaterialTheme.typography.bodyLarge)
                    Help(need.way, duck, info, changed)
                }
            }
        }
        if (notice) ControlsNotice()
    }
}
@Composable
private fun Help(way: Way, duck: Duck, info: AgentsInfo?, changed: (AgentsInfo) -> Unit) {
    val path = LocalPath.current
    val context = LocalContext.current
    val flock = LocalFlock.current
    var allowing by remember { mutableStateOf(false) }
    when (way) {
        Way.none, Way.controls -> {}
        Way.allowGestures -> FilledTonalButton({
            val now = info?.thinkers?.get(duck.id)?.settings ?: return@FilledTonalButton
            allowing = true
            AppModel.shared.attempt(quiet = true) {
                try { changed(flock.api.set(thinker = now.copy(gestures = true), duck = duck.id)) } finally { allowing = false }
                ""
            }
        }, enabled = !allowing) { Text("Allow gestures") }
        Way.settings -> FilledTonalButton({ path.push(Screen.settings) }) { Text("Open Settings") }
        Way.agents -> FilledTonalButton({ path.push(Screen.agents) }) { Text("Open Agents") }
        Way.microphone, Way.camera -> FilledTonalButton({ PhoneReason.openSettings(context) }) { Text("Open the phone's Settings") }
    }
}
