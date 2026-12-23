package technology.tiny.quack.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Args
import technology.tiny.quack.app.LocalPath
import technology.tiny.quack.app.Screen
import technology.tiny.quack.kit.Dashboard
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.Mode
import technology.tiny.quack.kit.PairingLink
import technology.tiny.quack.kit.Shell
import technology.tiny.quack.onboarding.PairingFlow.Step
import technology.tiny.quack.settings.Haptic

/**
 * The first screen, and the way back in: pair this phone with a dashboard, or try the demo flock.
 * The app shows it while no dashboard is paired and while `model.pairing` holds a link.
 *
 * @param inside opened from inside the app to pair another dashboard: straight to the camera
 */
@Composable
fun OnboardingScreen(inside: Boolean = false) {
    var typing by remember { mutableStateOf(!inside && Args.string("onboarding") == "link") }
    if (inside) {
        val path = LocalPath.current
        // The page is closed first: after pairing the app should not open with the camera.
        val found = { link: PairingLink -> path.back(); AppModel.shared.pairing = link }
        ScanStep(path::back, { typing = true }, found, paused = typing)
        if (typing) LinkSheet({ typing = false }, found)
    } else Welcome(typing) { typing = it }
}

@Composable
private fun Welcome(typing: Boolean, type: (Boolean) -> Unit) {
    val model = AppModel.shared
    val flow = remember { PairingFlow().apply { debugStart(this) } }
    var quacks by remember { mutableIntStateOf(0) }

    // The dashboard that pairing would replace. The demo, or a key that no longer works, is no loss.
    val old = model.dashboard.takeUnless { it?.isDemo == true || model.flock?.connection == Flock.Connection.signedOut }
    fun start(link: PairingLink) = flow.pair(link, model)
    fun cancel() {
        flow.show(Step.Welcome)
        // With a dashboard this leads back to the app.
        model.pairing = null
    }
    fun finish() { model.tab = Screen.duck; model.pairing = null }
    /** The person scanned or typed this just now, so it needs no question unless it replaces a dashboard. */
    fun found(link: PairingLink) { if (old != null) { flow.show(Step.Ask(link)); model.pairing = link } else start(link) }

    LaunchedEffect(model.pairing) {
        // A link from the camera app, a message or another screen; not the one this screen is working on.
        val link = model.pairing ?: return@LaunchedEffect
        if (flow.isBusyWith(link)) return@LaunchedEffect
        type(false)
        flow.show(Step.Ask(link))
    }
    Haptic(HapticFeedbackType.ContextClick, quacks)
    Haptic(HapticFeedbackType.Confirm, flow.pairedCount)
    Haptic(HapticFeedbackType.Reject, flow.failedCount)
    BackHandler(flow.step != Step.Welcome) {
        when (flow.step) {
            Step.Paired -> finish()
            Step.Shortcuts -> flow.show(Step.Paired)
            Step.Controls -> flow.show(Step.Shortcuts)
            else -> cancel()
        }
    }

    Crossfade(flow.step == Step.Scan, animationSpec = tween(260), label = "camera") { scans ->
        if (scans) ScanStep(::cancel, { type(true) }, ::found, paused = typing)
        else Stage(shells(flow.step, model.flock), quacks, { quacks += 1 }, named = flow.step == Step.Welcome || flow.step == Step.Scan) {
            AnimatedContent(
                flow.step, contentKey = { it::class }, label = "card",
                transitionSpec = { (fadeIn(tween(220, 90)) + scaleIn(tween(220, 90), 0.97f)) togetherWith fadeOut(tween(90)) using SizeTransform(clip = false) },
            ) { step ->
                when (step) {
                    Step.Welcome, Step.Scan -> WelcomeStep({ flow.show(Step.Scan) }, { type(true) }) { model.pairing = null; model.connect(Dashboard.demo) }
                    is Step.Ask -> AskStep(step.link, old, { start(step.link) }, ::cancel)
                    is Step.Working -> WorkingStep(step.link, ::cancel)
                    is Step.Failed -> FailedStep(step.problem, { flow.show(Step.Scan) }, { start(step.link) }, ::cancel)
                    Step.Paired -> model.flock?.let { flock -> model.dashboard?.let { PairedStep(flock, it) { flow.show(Step.Shortcuts) } } } ?: Lost(flow)
                    Step.Shortcuts -> ShortcutsStep { if (model.flock.hasReal) flow.show(Step.Controls) else finish() }
                    Step.Controls -> model.flock?.let { ControlsStep(it, ::finish) } ?: Lost(flow)
                }
            }
        }
    }
    if (typing) LinkSheet({ type(false) }, ::found)
}

/** These pages are about a dashboard. Without one the only way is back to the start, never an empty card. */
@Composable
private fun Lost(flow: PairingFlow) { Spacer(Modifier); LaunchedEffect(Unit) { flow.show(Step.Welcome) } }

private val Flock?.hasReal: Boolean get() = this?.about.orEmpty().any { it.mode == Mode.robot }
private fun PairingFlow.isBusyWith(link: PairingLink): Boolean = when (val now = step) {
    is Step.Ask -> now.link == link
    is Step.Working -> now.link == link
    is Step.Failed -> now.link == link
    Step.Paired, Step.Shortcuts, Step.Controls -> link == paired || paired == null
    Step.Welcome, Step.Scan -> false
}
/** The ducks on the stage: the logo first, and the real flock's colours once it is here. */
private fun shells(step: Step, flock: Flock?): List<Shell> {
    val own = flock?.about.orEmpty().map { it.color }
    return when (step) {
        Step.Paired -> own
        Step.Shortcuts, Step.Controls -> own.ifEmpty { listOf(Shell.cream) }
        else -> listOf(Shell.cream, Shell.sky, Shell.lavender)
    }
}
/** `--es onboarding scan | link | shortcuts | controls | <a pairing link>`, for pictures. The last three also over a flock. */
private fun debugStart(flow: PairingFlow) {
    when (Args.string("onboarding")) {
        "scan" -> flow.show(Step.Scan)
        "shortcuts" -> flow.show(Step.Shortcuts)
        "controls" -> flow.show(Step.Controls)
    }
}
