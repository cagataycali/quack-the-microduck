package technology.tiny.quack.drive

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.DarkInside
import technology.tiny.quack.app.Floating
import technology.tiny.quack.app.LocalDrive
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.LocalRoom
import technology.tiny.quack.app.Page
import technology.tiny.quack.app.Question
import technology.tiny.quack.app.Screen
import technology.tiny.quack.app.StopBar
import technology.tiny.quack.app.SystemBars
import technology.tiny.quack.app.TabStack
import technology.tiny.quack.app.low
import technology.tiny.quack.app.windowSize
import technology.tiny.quack.flock.DuckPicker
import technology.tiny.quack.kit.VideoFeed
import technology.tiny.quack.look.Theme

/** Drives the duck: its camera or its 3D twin fills the screen, two sticks float over it, and Stop is always there. */
@Composable
fun DriveScreen() = TabStack(Screen.drive) { DriveRoom() }

@Composable
private fun DriveRoom() {
    val model = AppModel.shared
    val flock = LocalFlock.current
    val drive = LocalDrive.current
    val deck = retain(flock, drive) { DriveDeck(model, flock, drive) }
    val focus = flock.calm.focus
    val onCamera = focus != null && deck.main(focus) == DriveDeck.Scene.camera
    val window = windowSize()
    // On a phone held sideways the bars would take a third of the screen. The controls then carry Stop themselves.
    val low = StopBar.isInside(Screen.drive, window.low)

    DriveWatch(deck)
    // Whoever drives by the picture stops with it.
    DisposableEffect(drive, focus?.id, onCamera) {
        drive.camera = onCamera
        drive.feeds = if (onCamera) listOf(VideoFeed.shared(focus.id, flock)) else emptyList()
        onDispose { drive.camera = false; drive.feeds = emptyList() }
    }
    // Folded, unfolded or turned: the person looks elsewhere for a moment and the sticks move away from the thumbs.
    DisposableEffect(deck, window) { onDispose { deck.rest() } }

    // Only the colours change with the scene. What is open and held on the screen stays.
    val inside = remember(deck) { movableContentOf<Boolean> { DriveInside(deck, it) } }
    DarkInside(onCamera) { inside(low) }
}

@Composable
private fun DriveInside(deck: DriveDeck, low: Boolean) {
    val focus = LocalFlock.current.calm.focus
    SystemBars(hidden = low, lightSigns = Theme.isDark)
    // The same picture goes on when the phone is turned, though it then lies in another place.
    val stage = remember(deck) { movableContentOf<Boolean, Boolean, Dp> { wide, isLow, height -> DriveStage(deck, wide, isLow, height) } }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val all = maxWidth
        val high = maxHeight
        if (low) { stage(true, true, high); Within(deck, LocalRoom.current, all, true) } else Page(
            leading = { Floating(shape = CircleShape) { DuckPicker() } }, actions = { DriveMotion(Modifier.padding(end = 8.dp)); if (focus != null) DriveSceneButton(deck, focus, Modifier.padding(end = 12.dp)) },
            over = true, background = Color.Transparent,
        ) { room ->
            // Inside the page and not below it: a page takes every touch for itself, and hides from TalkBack what lies below.
            stage(all > 620.dp, false, high)
            Within(deck, room, all, false)
        }
    }
    deck.question?.let { asked -> Question(asked.title, asked.message, asked.yes, { deck.question = null }, act = asked.job) }
}
/** The controls, in the room that the bars leave. */
@Composable
private fun Within(deck: DriveDeck, room: PaddingValues, all: Dp, low: Boolean) {
    val side = LocalLayoutDirection.current
    val wide = low || all - room.calculateStartPadding(side) - room.calculateEndPadding(side) > 620.dp
    BoxWithConstraints(Modifier.fillMaxSize().padding(room)) { DriveControls(deck, wide, low, maxWidth, maxHeight) }
}

/** Runs beside the screen while it is in front: the gamepad, the keys, the speed, and what is said when a drive ends by itself. */
@Composable
private fun DriveWatch(deck: DriveDeck) {
    val drive = LocalDrive.current
    val view = LocalView.current
    val activity = LocalActivity.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val hands = remember(deck, view) { DriveHands(deck, drive, view, activity, lifecycle, scope) }
    LifecycleResumeEffect(hands) {
        hands.start()
        view.keepScreenOn = true
        onPauseOrDispose { hands.stop(); view.keepScreenOn = false }
    }
    LaunchedEffect(deck) { snapshotFlow { deck.speed(deck.pace) }.collect { drive.speed = it } }
    LaunchedEffect(drive) { snapshotFlow { drive.trouble }.drop(1).filterNotNull().collect { deck.model.say(it, bad = true) } }
    LaunchedEffect(deck) { DriveDebug.start(deck) }
}
