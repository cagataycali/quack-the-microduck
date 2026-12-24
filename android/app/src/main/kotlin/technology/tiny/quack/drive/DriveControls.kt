package technology.tiny.quack.drive

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Floating
import technology.tiny.quack.app.LocalDrive
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.RoundButton
import technology.tiny.quack.app.Screen
import technology.tiny.quack.app.StatusBar
import technology.tiny.quack.camera.CameraCovers
import technology.tiny.quack.camera.CameraTagBar
import technology.tiny.quack.camera.coversCamera
import technology.tiny.quack.flock.DuckPicker
import technology.tiny.quack.flock.Moving
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.VideoFeed
import technology.tiny.quack.settings.Haptic

/** Everything that floats over the picture. An upright phone swaps the sticks for the open drawer; wider screens have room for both. */
@Composable
internal fun DriveControls(deck: DriveDeck, wide: Boolean, low: Boolean, width: Dp, height: Dp) {
    val targets = LocalFlock.current.calm.targets
    if (low) return Sideways(deck, targets, height)
    // Several ducks are driven at once.
    val wall = LocalFlock.current.calm.focus == null && targets.isNotEmpty()
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        Row(Modifier.weight(1f), Arrangement.spacedBy(12.dp)) {
            if (wall) DriveWall(targets, Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
            val tray = if (wide) deck.tray else null
            if (tray != null) DriveTrayPanel(deck, tray, Modifier.coversCamera(CameraCovers.SMALL + " tray").width(370.dp).height(minOf(520.dp, height * 0.5f))) else Corner(deck, if (wide) 200.dp else 118.dp)
        }
        Column(Modifier.widthIn(max = 460.dp).hints(deck).coversCamera("drive hints"), Arrangement.spacedBy(8.dp)) { Notices(deck, targets) }
        if (wide) {
            // The drawers' names need more room than an upright small tablet or an open foldable has between the sticks.
            val between = width > 760.dp
            Chips(deck, Modifier.coversCamera("drive chips"))
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.Bottom) {
                Box(Modifier.coversCamera("drive walk")) { Walk(deck, targets, 180.dp) }
                Column(Modifier.weight(1f), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                    Row(Modifier.coversCamera("drive pace"), Arrangement.spacedBy(10.dp)) { DrivePace(deck, across = true); Eye(deck) }
                    if (between) DriveTrayBar(deck, Modifier.coversCamera("drive tray"))
                }
                Box(Modifier.coversCamera("drive turn")) { Turn(deck, targets, 180.dp) }
            }
            if (!between) DriveTrayBar(deck, Modifier.coversCamera("drive tray"))
        } else {
            AnimatedContent(
                deck.tray, contentKey = { it != null }, label = "tray",
                transitionSpec = { (slideInVertically { it / 3 } + fadeIn()) togetherWith (slideOutVertically { it / 3 } + fadeOut()) },
            ) { shown ->
                if (shown != null) DriveTrayPanel(deck, shown, Modifier.fillMaxWidth().height((height * 0.46f).coerceIn(200.dp, 380.dp)))
                else Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Chips(deck, Modifier.requiredWidth(width))
                    val pad = minOf(166.dp, (width - 40.dp - 64.dp) / 2)
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
                        Walk(deck, targets, pad, deck.tray == null)
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) { Eye(deck); DrivePace(deck, across = false) }
                        Turn(deck, targets, pad, deck.tray == null)
                    }
                }
            }
            DriveTrayBar(deck)
        }
    }
}

/** A phone held sideways: thumbs at both ends, the rest between them. */
@Composable
private fun Sideways(deck: DriveDeck, targets: List<Duck>, height: Dp) {
    val focus = LocalFlock.current.calm.focus
    // The lowest phones lie on their side only 320 dp high.
    val pad = minOf(138.dp, (height - 56.dp) * 0.48f)
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Row(Modifier.weight(1f)) { Floating(shape = CircleShape) { DuckPicker() } }
            StatusBar(Modifier.width(360.dp))
            Row(Modifier.weight(1f), Arrangement.spacedBy(8.dp, Alignment.End)) { DriveMotion(); if (focus != null) DriveSceneButton(deck, focus) }
        }
        Row(Modifier.weight(1f).fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.Bottom) {
            // Over the left thumb, so the middle stays free for the picture.
            Column(Modifier.coversCamera("drive left"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AnimatedVisibility(deck.tray == null) { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Eye(deck); DrivePace(deck, across = true) } }
                Walk(deck, targets, pad)
            }
            Column(Modifier.weight(1f).fillMaxHeight(), Arrangement.spacedBy(8.dp, Alignment.Bottom), Alignment.CenterHorizontally) {
                if (focus == null && targets.isNotEmpty()) DriveWall(targets, Modifier.weight(1f))
                Column(Modifier.widthIn(max = 460.dp).hints(deck).coversCamera("drive hints"), Arrangement.spacedBy(8.dp)) { Notices(deck, targets) }
                Chips(deck, Modifier.coversCamera("drive chips"), edge = 18.dp)
                DriveTrayBar(deck, Modifier.coversCamera("drive tray"), small = true)
            }
            AnimatedContent(
                deck.tray, contentKey = { it != null }, label = "tray", contentAlignment = Alignment.BottomEnd,
                transitionSpec = { (slideInHorizontally { it / 3 } + fadeIn()) togetherWith (slideOutHorizontally { it / 3 } + fadeOut()) },
            ) { shown ->
                if (shown != null) DriveTrayPanel(deck, shown, Modifier.coversCamera(CameraCovers.SMALL + " tray").width(300.dp).fillMaxHeight())
                else Column(Modifier.fillMaxHeight(), Arrangement.SpaceBetween, Alignment.End) { Corner(deck, 118.dp); Box(Modifier.coversCamera("drive turn")) { Turn(deck, targets, pad, deck.tray == null) } }
            }
        }
    }
}

/** The person would drive by a picture that is not there. */
@Composable
private fun isBlind(): Boolean {
    val flock = LocalFlock.current
    val drive = LocalDrive.current
    val blind by remember(flock, drive) { derivedStateOf { drive.camera && flock.calm.focus?.let { VideoFeed.shared(it.id, flock).state != VideoFeed.State.fresh } ?: false } }
    return blind
}
/** The tab that was left is still seen for a moment while it fades. Nothing in it may drive. */
private val isShown: Boolean get() = AppModel.shared.let { it.tab == Screen.drive && it.path(Screen.drive).pages.isEmpty() }

@Composable
private fun Walk(deck: DriveDeck, targets: List<Duck>, size: Dp, here: Boolean = true) {
    val flock = LocalFlock.current
    val drive = LocalDrive.current
    DriveStickView(DriveStickKind.walk, size, here && isShown && !isBlind() && targets.any { it.canWalk }, { flock.focus?.walks(drive.speed) }, deck::left, deck::step)
}
@Composable
private fun Turn(deck: DriveDeck, targets: List<Duck>, size: Dp, here: Boolean = true) {
    val flock = LocalFlock.current
    val looking = deck.looking
    val able = if (looking) targets.any { it.free } else !isBlind() && targets.any { it.canWalk }
    // Another stick, not the same one with another job: a finger that turned must not go on as one that looks.
    key(looking) { DriveStickView(if (looking) DriveStickKind.look else DriveStickKind.turn, size, here && isShown && able, { if (looking) null else flock.focus?.turns }, deck::right, deck::step) }
}
@Composable
private fun Corner(deck: DriveDeck, width: Dp) = Moving(LocalFlock.current.calm.focus?.id) { DriveCorner(deck, it, width) }

/** The favourites. While it walks, how fast it really goes is what matters. */
@Composable
private fun Chips(deck: DriveDeck, modifier: Modifier = Modifier, edge: Dp = 20.dp) {
    val duck = LocalFlock.current.calm.focus
    val drive = LocalDrive.current
    AnimatedContent(duck != null && (drive.active || duck.control.driving), modifier.fillMaxWidth(), transitionSpec = { fadeIn() togetherWith fadeOut() }, contentAlignment = Alignment.Center, label = "chips") { going ->
        Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), Alignment.Center) {
            if (going) Moving(duck?.id) { DriveReadout(it) } else DriveFavourites(deck, edge)
        }
    }
}
/** What the right stick does. */
@Composable
private fun Eye(deck: DriveDeck) {
    RoundButton("eye", "Look around with the right stick", on = deck.looking) { deck.looking = !deck.looking }
    Haptic(HapticFeedbackType.SegmentTick, deck.looking)
}

/** Tells where they begin, so that what the picture says itself stays above them. */
private fun Modifier.hints(deck: DriveDeck) = onGloballyPositioned { deck.hints = if (it.size.height > 0) it.positionInWindow().y else null }

@Composable
private fun ColumnScope.Notices(deck: DriveDeck, targets: List<Duck>) {
    val duck = LocalFlock.current.calm.focus
    if (duck != null && deck.main(duck) == DriveDeck.Scene.camera) CameraTagBar(duck.name)
    ControlsNotice()
    if (targets.isNotEmpty() && targets.all { it.ready && it.live.seat == true }) {
        // It sits, so it cannot walk.
        DriveHint("It sits. It must stand up before it can walk.", "chair.fill") {
            Button({ deck.model.send("seat", mapOf("name" to "stand")) { it.free && it.live.seat == true } }) { Text("Stand up") }
        }
    } else if (isBlind() && targets.any { it.canWalk }) {
        // Without a fresh picture nobody should drive by it. With the duck in sight, the twin does as well.
        DriveHint("Driving waits for the picture", "video.slash.fill") { FilledTonalButton({ deck.show(DriveDeck.Scene.twin) }) { Text("Use 3D") } }
    }
}
