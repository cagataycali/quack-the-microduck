package technology.tiny.quack.map

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.camera.CameraView
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol
import technology.tiny.quack.twin.TwinView

/** The camera or the 3D duck beside the map. A tap makes it larger. */
@Composable
fun CornerPicture(id: String, modifier: Modifier = Modifier) {
    val flock = LocalFlock.current
    val shown = corner
    if (shown == Corner.none || shown == Corner.camera && flock.calm.duck(id)?.live?.camera != true) return
    var large by rememberSaveable { mutableStateOf(false) }
    val width by animateDpAsState(if (large) 236.dp else 128.dp, label = "corner")
    val shape = RoundedCornerShape(18.dp)
    Box(modifier.width(width).aspectRatio(4f / 3).shadow(6.dp, shape).background(Theme.stage)) {
        Picture(id, shown)
        // Over the picture, so that a tap belongs to the whole of it.
        Box(Modifier.fillMaxSize().clip(shape).border(1.dp, Color.White.copy(alpha = 0.35f), shape).clickable(onClickLabel = if (large) "Make it smaller" else "Make it larger") { large = !large })
        IconButton({ corner = Corner.none }, Modifier.align(Alignment.TopEnd).size(44.dp)) {
            Box(Modifier.size(24.dp).background(Color.Black.copy(alpha = 0.45f), CircleShape), Alignment.Center) { Icon(symbol("xmark"), "Close the small picture", Modifier.size(16.dp), tint = Color.White) }
        }
    }
}
/** By itself, because the duck changes many times a second and the frame around it does not. */
@Composable
private fun Picture(id: String, shown: Corner) {
    val duck = LocalFlock.current.duck(id) ?: return
    if (shown == Corner.twin) TwinView(duck, Modifier.fillMaxSize(), interactive = false) else CameraView(duck, Modifier.fillMaxSize())
}
