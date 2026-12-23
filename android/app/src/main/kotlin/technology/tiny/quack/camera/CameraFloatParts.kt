package technology.tiny.quack.camera

import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.drive.DriveMenuItem
import technology.tiny.quack.drive.DrivePress
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.VideoFeed
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

/**
 * Around the whole app: when it is in the small window of Picture in Picture, only the camera shows. The app keeps its
 * size meanwhile, out of sight, so that it is back at once and exactly as it was.
 */
@Composable
fun CameraFloats(content: @Composable () -> Unit) {
    (LocalActivity.current as? ComponentActivity)?.let { activity -> DisposableEffect(activity) { val end = CameraFloat.attach(activity); onDispose(end) } }
    val id = CameraFloat.duck
    val window = LocalWindowInfo.current
    val kept = remember { Whole() }
    if (id == null) { kept.size = window.containerSize }
    val shown = remember(window) { object : WindowInfo by window { override val containerSize: IntSize get() = if (CameraFloat.duck == null) window.containerSize else kept.size } }
    Box {
        CompositionLocalProvider(LocalWindowInfo provides shown) {
            Layout(content) { things, room ->
                if (id == null) kept.room = room
                val placed = things.map { it.measure(kept.room ?: room) }
                layout(room.maxWidth, room.maxHeight) { placed.forEach { it.place(if (id == null) 0 else room.maxWidth + it.width, 0) } }
            }
        }
        if (id != null) AppModel.shared.flock?.let { flock -> CompositionLocalProvider(LocalFlock provides flock) { Small(flock, id) } }
    }
}
private class Whole { var size = IntSize.Zero; var room: Constraints? = null }

/** All of the small window. */
@Composable
private fun Small(flock: Flock, id: String) {
    val duck = flock.duck(id)
    Box(Modifier.fillMaxSize().background(cameraRoom), Alignment.Center) {
        when {
            flock.connection == Flock.Connection.signedOut -> Words("No longer paired")
            duck != null -> CameraView(duck, Modifier.fillMaxSize(), boxes = false)
        }
        // What Stop answered. It must be seen here too, above all when it failed.
        AppModel.shared.toast?.let { Box(Modifier.fillMaxSize().padding(6.dp), Alignment.BottomCenter) { Words(it.text) } }
    }
}
@Composable
private fun Words(text: String) = Text(
    text, Modifier.background(Color.Black.copy(alpha = 0.65f), MaterialTheme.shapes.medium).padding(horizontal = 10.dp, vertical = 4.dp),
    style = MaterialTheme.typography.labelMedium, color = Color.White, textAlign = TextAlign.Center, maxLines = 3,
)

/** This picture is the one that floats. The small window grows out of its place. */
internal fun Modifier.floats(duck: Duck, feed: VideoFeed): Modifier = composed {
    val view = remember { Any() }
    DisposableEffect(view) { onDispose { CameraFloat.disappear(view) } }
    onGloballyPositioned { at ->
        val place = at.boundsInWindow()
        CameraFloat.appear(view, duck, feed, at.size.width.toDouble() / maxOf(1, at.size.height), android.graphics.Rect(place.left.toInt(), place.top.toInt(), place.right.toInt(), place.bottom.toInt()))
    }
}

/** Opens the small window. Only shown where Android has one. */
@Composable
internal fun CameraFloatButton(modifier: Modifier = Modifier) {
    if (!CameraFloat.isSupported(LocalContext.current)) return
    DrivePress(CameraFloat::start, modifier, CameraFloat.possible, shape = CircleShape, color = Theme.pane, label = "Picture in Picture", menu = { CameraFloatOption() }) {
        Box(Modifier.size(48.dp), Alignment.Center) { Icon(symbol("pip"), null, Modifier.size(22.dp), tint = Theme.ink) }
    }
}
/** For a menu. */
@Composable
fun CameraFloatOption() {
    if (CameraFloat.isSupported(LocalContext.current)) DriveMenuItem("Float the camera when I leave", "pip", chosen = CameraFloat.automatic) { CameraFloat.automatic = !CameraFloat.automatic }
}
