package technology.tiny.quack.wear

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.Text
import kotlinx.coroutines.launch
import technology.tiny.quack.kit.JSON
import technology.tiny.quack.kit.WristAction
import technology.tiny.quack.kit.WristModel
import technology.tiny.quack.kit.WristPad
import technology.tiny.quack.kit.titled
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

/** Hold and lean the pad to walk, turn the crown or the bezel to turn. It ends with the finger, the wrist or the link. */
@Composable
fun WatchDrive() {
    val model = LocalWatch.current
    val haptics = LocalHapticFeedback.current
    WatchStill(if (model.hold.active) "Walking" else "Drive") {
        if (model.canWalk) WatchPadHolder()
        else Box(Modifier.fillMaxSize().padding(start = 18.dp, end = 18.dp, top = clockHeight, bottom = stopHeight()), Alignment.Center) {
            if (model.obstacle == null && model.duck?.seat == true) WatchSeated() else WatchObstacle()
        }
    }
    LaunchedEffect(model.hold.trouble) { model.hold.trouble?.let { model.say(it, bad = true) } }
    LaunchedEffect(Unit) {
        var before = model.hold.active
        snapshotFlow { model.hold.active }.collect { now ->
            if (now != before) haptics.performHapticFeedback(if (now) HapticFeedbackType.GestureThresholdActivate else HapticFeedbackType.GestureEnd)
            before = now
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { model.hold.letGo() }
    DisposableEffect(Unit) { onDispose { model.hold.letGo() } }
}

@Composable
private fun BoxScope.WatchPadHolder() {
    val model = LocalWatch.current
    var finger by remember { mutableStateOf(WatchStage.push) }
    BoxWithConstraints(
        Modifier.fillMaxSize().padding(top = clockHeight, bottom = stopHeight() + 5.dp).crown { model.hold.crown(it) }.spoken(model), Alignment.Center,
    ) {
        val size = min(maxWidth, maxHeight)
        val px = with(LocalDensity.current) { size.toPx() }
        val edge = with(LocalDensity.current) { 14.dp.toPx() }
        fun push(at: Offset?) {
            finger = at
            model.hold.pad(at?.let { WristPad.input(it.x.toDouble(), it.y.toDouble(), (px / 2 - edge).toDouble()) })
        }
        LaunchedEffect(px) { WatchStage.push?.let { push(it * (px / 2)) } }
        WatchPad(
            { model.hold.input }, { finger }, model.duck?.bird?.color,
            Modifier.size(size).pointerInput(px) {
                val middle = Offset(px / 2, px / 2)
                // Everything the finger does here belongs to the pad: nothing may take it for a swipe back.
                try {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume(); push(down.position - middle)
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (change.changedToUpIgnoreConsumed()) { change.consume(); break }
                            push(change.position - middle); change.consume()
                        }
                        push(null)
                    }
                } finally { push(null) }
            },
        )
    }
    // The crown sits right beside this place.
    Icon(
        symbol("arrow.clockwise"), null, Modifier.align(Alignment.CenterEnd).padding(end = 9.dp, bottom = stopHeight() - clockHeight).size(18.dp),
        tint = if (model.hold.input.turn == 0.0) Theme.sub else Theme.amber,
    )
}

/** TalkBack cannot hold a pad, so it gets short walks in the dashboard's own words. */
private fun Modifier.spoken(model: WristModel) = clearAndSetSemantics {
    contentDescription = "Walking pad. Use actions for short walks"
    customActions = listOf("walk forward", "walk backward", "turn left", "turn right").map { step ->
        CustomAccessibilityAction(step.replaceFirstChar(Char::uppercase)) {
            model.scope.launch { model.run(WristAction(WristAction.Group.body, step.titled, "combo", mapOf("steps" to JSON.of(listOf(step))))) }
            true
        }
    }
}

/** A sitting duck stands up before it walks. */
@Composable
private fun WatchSeated() {
    val model = LocalWatch.current
    LaunchedEffect(Unit) { model.loadActions() }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("${model.duck?.name ?: "The duck"} is sitting", style = WatchFont.title, color = Theme.ink, textAlign = TextAlign.Center)
        val up = model.actions.firstOrNull { it.group == WristAction.Group.body }
        if (up == null) WatchBusy(Modifier.size(24.dp))
        else WatchGo(up.label, { model.scope.launch { model.run(up) } }, busy = model.busy.isNotEmpty(), enabled = model.can(up) || model.busy.isNotEmpty())
    }
}
