package technology.tiny.quack.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Args
import technology.tiny.quack.app.DarkInside
import technology.tiny.quack.app.Floating
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.camera.CameraTagBar
import technology.tiny.quack.camera.CameraView
import technology.tiny.quack.camera.coversCamera
import technology.tiny.quack.camera.hasCamera
import technology.tiny.quack.camera.tagsArePicked
import technology.tiny.quack.flock.EnableSheet
import technology.tiny.quack.flock.Moving
import technology.tiny.quack.flock.Seeing
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.VideoFeed
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.reduceMotion
import technology.tiny.quack.look.symbol
import technology.tiny.quack.settings.Haptic
import technology.tiny.quack.twin.StageMeter
import technology.tiny.quack.twin.TwinView

/**
 * The duck in 3D and what it sees: one large, the other small in a corner. A tap on the small one swaps them.
 * What the duck does now and how it is float over both.
 *
 * @param top what the bar at the top covers
 */
@Composable
internal fun HomeHero(id: String, top: Dp, modifier: Modifier = Modifier) {
    StageMeter.count("hero")
    val model = AppModel.shared
    val flock = LocalFlock.current
    val still = reduceMotion()
    val feed = remember(flock, id) { VideoFeed.shared(id, flock) }
    val duck by remember(flock, id) { derivedStateOf { flock.calm.duck(id) } }
    val now = duck ?: return
    // Without a picture the 3D duck is the large one, whatever was chosen: a black page helps nobody.
    val shows by remember(flock, id) { derivedStateOf { flock.calm.duck(id)?.let { it.hasCamera && feed.state != VideoFeed.State.gone && (feed.frame != null || it.live.online) } ?: false } }
    val sees = now.hasCamera
    val camera = HomePlace.side == HomeSide.camera && shows
    var seen by remember { mutableStateOf(true) }
    // `asks` opens what a real duck asks for, for pictures.
    var asks by remember { mutableStateOf(Args.bool("asks")) }
    // 0 is the duck large, 1 its camera. Only the layout reads it while it moves.
    val turn = animateFloatAsState(if (camera) 1f else 0f, if (still) snap() else spring(dampingRatio = 0.86f, stiffness = 320f), label = "swap")
    fun swap() { HomePlace.side = if (HomePlace.side == HomeSide.twin) HomeSide.camera else HomeSide.twin }

    BoxWithConstraints(modifier.clipToBounds().onVisibilityChanged(minFractionVisible = 0.05f) { seen = it }) {
        val room = DpSize(maxWidth, maxHeight)
        val corner = HomePlace.corner
        HomePane(!camera, { 1 - turn.value }, HomeCorner.size(room, camera = false, seen = sees), room, top, "Show ${now.name} in 3D large", ::swap) {
            Moving(id) { TwinView(it, Modifier.fillMaxSize(), interactive = !camera, headroom = if (camera) 0.dp else top) }
            if (!camera) HomeFade(Modifier.align(Alignment.BottomCenter))
        }
        val small = HomeCorner.size(room, camera = true, seen = sees)
        HomePane(camera, { turn.value }, small, room, top, if (sees) "Show the camera large" else "Camera", { if (shows) swap() else model.say(now.blindness) }) {
            // Off the screen nobody needs the pictures, so the duck does not send them. A floating window goes on by itself.
            if (!seen) Spacer(Modifier.fillMaxSize().background(Color.Black)) else {
                // Its own button keeps clear of the bar and of the small picture.
                val clear = if (!camera) PaddingValues() else PaddingValues(top = top + 4.dp, start = if (corner == HomeCorner.topLeading) small.width + 20.dp else 0.dp)
                Seeing(id, frames = camera) { CameraView(it, Modifier.fillMaxSize(), boxes = camera, aims = camera, insets = clear, floats = camera) }
                if (camera) HomeRoof(top)
            }
        }
        // Beside the small picture, never under it.
        val other = HomeCorner.size(room, camera = !camera, seen = sees).width
        val left = corner != HomeCorner.bottomLeading
        val most = room.width - 40.dp - if (corner.isLow) other + 12.dp else 0.dp
        val side = if (left) Alignment.Start else Alignment.End
        // Over the camera it is dark, like everything there.
        DarkInside(camera) {
            Column(Modifier.zIndex(3f).align(if (left) Alignment.BottomStart else Alignment.BottomEnd).padding(horizontal = 20.dp, vertical = 14.dp).widthIn(max = max(120.dp, most)).coversCamera("home notes"), horizontalAlignment = side) {
                if (camera) CameraTagBar(now.name, Modifier.widthIn(max = 460.dp))
                // Further up the bar would lie over the next tag to pick, so it takes this place.
                if (!camera || !tagsArePicked) {
                    // The frames in the picture say what the duck sees.
                    HomeNow(id, side, Modifier.padding(bottom = 6.dp), sees = !camera)
                    HomeFacts(id) { model.drive?.release(); asks = true }
                }
            }
        }
        HomeLink(Modifier.zIndex(4f).align(Alignment.TopCenter).padding(top = top + 8.dp))
    }
    Haptic(HapticFeedbackType.ContextClick, HomePlace.side)
    if (asks) EnableSheet(listOf(id)) { asks = false }
}

private val Duck.blindness: String get() = if (!isReal) "A simulated duck has no camera." else if (live.online) "$name sends no pictures now." else "$name is offline."

/** Lets the studio's floor run out into the page. */
@Composable
internal fun HomeFade(modifier: Modifier = Modifier) = Spacer(modifier.fillMaxWidth().height(34.dp).background(Brush.verticalGradient(listOf(Theme.stage.copy(alpha = 0f), Theme.stage))))

/** Says that the link broke, once that has lasted long enough to matter. */
@Composable
internal fun HomeLink(modifier: Modifier = Modifier) {
    val lost = LocalFlock.current.connection != Flock.Connection.open
    var late by remember { mutableStateOf(false) }
    LaunchedEffect(lost) { if (lost) delay(1500); late = lost }
    AnimatedVisibility(lost && late, modifier, enter = fadeIn(), exit = fadeOut()) {
        Floating(shape = CircleShape) {
            Row(Modifier.semantics { liveRegion = LiveRegionMode.Polite }.padding(horizontal = 14.dp, vertical = 9.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Icon(symbol("wifi.exclamationmark"), null, tint = Theme.amberText)
                Text("Reconnecting. This is not live.", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
