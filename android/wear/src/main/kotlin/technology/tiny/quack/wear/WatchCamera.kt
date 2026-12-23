package technology.tiny.quack.wear

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.wear.compose.foundation.AmbientMode
import androidx.wear.compose.foundation.LocalAmbientModeManager
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.Text
import java.io.IOException
import java.nio.ByteBuffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import technology.tiny.quack.kit.Clock
import technology.tiny.quack.kit.QuackError
import technology.tiny.quack.kit.WristModel.Route
import technology.tiny.quack.kit.words
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

/** What the duck sees, about twice a second, over plain HTTPS. With the phone near, a tap looks there and the crown turns the head. */
@Composable
fun WatchCamera() {
    val model = LocalWatch.current
    val life = LocalLifecycleOwner.current
    val dim = LocalAmbientModeManager.current?.currentAmbientMode is AmbientMode.Ambient
    val duck = model.duck
    var picture by remember(duck?.id) { mutableStateOf<Bitmap?>(null) }
    var taken by remember { mutableDoubleStateOf(Clock.now()) }
    var trouble by remember(duck?.id) { mutableStateOf<String?>(null) }
    var yaw by remember(duck?.id) { mutableStateOf<Double?>(null) }
    // The head may move: the phone is near and no game runs.
    val steers = model.route == Route.phone && duck?.free == true
    val real = duck?.bird?.isReal != false

    LaunchedEffect(duck?.id, dim, real) {
        if (duck == null || !real || dim) return@LaunchedEffect
        life.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                try { picture = small(model.picture()); taken = Clock.now(); trouble = null } catch (e: CancellationException) { throw e } catch (e: Exception) { trouble = e.words }
                delay(if (trouble == null) 400 else 1500)
            }
        }
    }
    WatchStill(if (picture == null) "Camera" else null) {
        Box(
            Modifier.fillMaxSize().padding(bottom = stopHeight()).crown { turns ->
                if (!steers) return@crown
                // One turn of the crown is a quarter turn of the head.
                val range = model.reach.head("yaw")
                val next = ((yaw ?: duck?.yaw ?: 0.0) + turns * 90).coerceIn(range.start, range.endInclusive)
                yaw = next; model.look(next)
            },
            Alignment.Center,
        ) {
            val shown = picture
            val why = trouble
            if (!real) WatchMessage("cube.transparent", "A simulated duck has no camera. Its 3D twin is on your phone.")
            else if (shown != null) {
                WatchPicture(shown, if (why == null) null else taken) { x, y, aspect -> if (steers) { yaw = null; model.scope.launch { model.aim(x, y, aspect) } } }
                if (why == null && model.route == Route.alone) WatchNote("To look around, keep your phone nearby.")
                if (steers) Box(
                    Modifier.align(Alignment.CenterEnd).padding(end = 6.dp).size(44.dp).clip(CircleShape).clickable(role = Role.Button) { yaw = 0.0; model.scope.launch { model.lookAhead() } }
                        .semantics { contentDescription = "Look ahead" },
                    Alignment.Center,
                ) {
                    Box(Modifier.size(34.dp).background(Color.Black.copy(alpha = 0.55f), CircleShape), Alignment.Center) { Icon(symbol("arrow.up.to.line"), null, Modifier.size(18.dp), tint = Color.White) }
                }
            } else if (why != null) WatchMessage("video.slash.fill", why)
            else if (duck == null && model.obstacle != null) WatchObstacle(Modifier.padding(horizontal = 18.dp))
            else WatchBusy(Modifier.size(28.dp))
        }
    }
}

/** `stale` is when the picture was taken, if no newer one arrives. A tap gives its place, −1…1 from the middle. */
@Composable
private fun BoxScope.WatchPicture(picture: Bitmap, stale: Double?, tapped: (Double, Double, Double) -> Unit) {
    val aspect = picture.width.toFloat() / picture.height
    var mark by remember { mutableStateOf<Offset?>(null) }
    LaunchedEffect(mark) { if (mark != null) { delay(700); mark = null } }
    // As wide as the round screen. Its corners lie behind the edge, which is what a round window does.
    Box(
        Modifier.aspectRatio(aspect).pointerInput(aspect) {
            detectTapGestures { at -> mark = at; tapped(at.x / size.width * 2.0 - 1, at.y / size.height * 2.0 - 1, aspect.toDouble()) }
        },
    ) {
        Image(
            picture.asImageBitmap(), if (stale == null) "Camera picture" else "Old camera picture", Modifier.fillMaxSize().alpha(if (stale == null) 1f else 0.6f),
            colorFilter = if (stale == null) null else ColorFilter.colorMatrix(remember { ColorMatrix().apply { setToSaturation(0.2f) } }),
        )
        mark?.let { at ->
            val half = with(LocalDensity.current) { 16.dp.toPx() }
            Icon(symbol("scope"), null, Modifier.size(32.dp).offset { IntOffset((at.x - half).toInt(), (at.y - half).toInt()) }, tint = Theme.amber)
        }
    }
    if (stale != null) {
        var now by remember { mutableDoubleStateOf(Clock.now()) }
        LaunchedEffect(Unit) { while (true) { delay(1000); now = Clock.now() } }
        val age = (now - stale).toInt().coerceAtLeast(1)
        WatchNote("Picture from ${if (age < 60) "$age sec" else "${age / 60} min"} ago")
    }
}
@Composable
private fun BoxScope.WatchNote(text: String) = Text(
    text, Modifier.align(Alignment.BottomCenter).padding(horizontal = 34.dp, vertical = 5.dp).background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
    Color.White, textAlign = TextAlign.Center, style = WatchFont.small, maxLines = 2,
)
/** A sign and a sentence in the middle of a screen. */
@Composable
fun WatchMessage(symbol: String, text: String) = Column(
    Modifier.padding(start = 24.dp, end = 24.dp, top = clockHeight).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally,
) {
    Icon(symbol(symbol), null, Modifier.size(30.dp), tint = Theme.sub)
    Text(text, color = Theme.ink, textAlign = TextAlign.Center, style = WatchFont.label)
}

/** Decoded away from the main thread and no larger than the screen, because the camera's picture is far bigger. */
private suspend fun small(data: ByteArray): Bitmap = withContext(Dispatchers.Default) {
    try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(data))) { decoder, info, _ ->
            val most = maxOf(info.size.width, info.size.height)
            if (most > 520) decoder.setTargetSize((info.size.width * 520 / most).coerceAtLeast(1), (info.size.height * 520 / most).coerceAtLeast(1))
        }
    } catch (_: IOException) { throw QuackError.Refused("This picture cannot be shown.") }
}
