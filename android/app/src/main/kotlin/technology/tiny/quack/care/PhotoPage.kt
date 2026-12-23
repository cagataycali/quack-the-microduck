package technology.tiny.quack.care

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import androidx.compose.animation.core.animate
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.LocalPath
import technology.tiny.quack.app.Page
import technology.tiny.quack.kit.CarePhoto
import technology.tiny.quack.kit.CareTopic
import technology.tiny.quack.kit.CareWords
import technology.tiny.quack.kit.QuackError
import technology.tiny.quack.kit.json
import technology.tiny.quack.kit.photo
import technology.tiny.quack.kit.words
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

/** Makes a picture of what the robot sent, away from the main thread. Null when it is none. A huge one is made smaller: the screen could not show more. */
internal suspend fun ByteArray.picture(): ImageBitmap? = withContext(Dispatchers.Default) {
    try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(this@picture))) { decoder, info, _ ->
            val most = max(info.size.width, info.size.height)
            if (most > 4096) decoder.setTargetSampleSize((most + 4095) / 4096)
        }.also(Bitmap::prepareToDraw).asImageBitmap()
    } catch (_: IOException) { null }
}

/** One picture: the small one at once, then the full one. */
@Composable
internal fun PhotoPage(care: Care, photo: CarePhoto) {
    CareOpen(care, CareTopic.photos)
    val path = LocalPath.current; val context = LocalContext.current
    val sure = rememberSure()
    var picture by retain { mutableStateOf(PhotoShelf.of(care, photo)) }
    var full by retain { mutableStateOf<ByteArray?>(null) }
    var trouble by remember { mutableStateOf<String?>(null) }
    var round by remember { mutableIntStateOf(0) }
    LaunchedEffect(round) {
        if (full != null) return@LaunchedEffect
        trouble = null
        try {
            if (picture == null) picture = PhotoShelf.fetch(care, photo)
            val data = care.desk.flock.api.photo(care.id, photo.id, small = false)
            picture = data.picture() ?: throw QuackError.Refused("The robot sent a picture that cannot be opened.")
            full = data
        } catch (e: CancellationException) { throw e } catch (e: Exception) { trouble = e.words }
    }
    val name = fileName(photo.id, ".jpg")
    Page("Photo", wide = true, actions = {
        full?.let { data ->
            if (canSave) IconButton({ AppModel.shared.attempt { context.savePicture(data, name); "Saved to your gallery" } }) { Icon(symbol("square.and.arrow.down"), "Save to your gallery") }
            IconButton({ AppModel.shared.attempt(quiet = true) { context.shareFile(data, name, "image/jpeg"); "" } }) { Icon(symbol("square.and.arrow.up"), "Share") }
        }
        IconButton({
            sure.value = Sure("Delete this photo?", "It is deleted from the robot and cannot be brought back.", "Delete", "trash.fill") {
                care.run("Deleting", on = CareTopic.photos) {
                    care.ask("photo.delete", json("name" to photo.id))
                    care.look("photo.list")
                    "The photo is deleted"
                }
                path.back()
            }
        }) { Icon(symbol("trash"), "Delete") }
    }) { room ->
        Column(Modifier.fillMaxSize().padding(room)) {
            Box(Modifier.weight(1f).fillMaxWidth().clipToBounds(), Alignment.Center) {
                val shown = picture
                if (shown != null) Zoomed(shown, photo.said) else if (trouble == null) CircularProgressIndicator()
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp), Arrangement.spacedBy(2.dp), Alignment.CenterHorizontally) {
                val said = trouble ?: if (full != null) "${CareWords.day(photo.date, long = true)} · ${CareWords.size(photo.bytes)}"
                    else if (care.isBluetooth) "Loading the full picture. Over Bluetooth this takes a while." else "Loading the full picture…"
                Text(said, style = MaterialTheme.typography.bodyMedium, color = if (trouble == null) Theme.sub else Theme.ink, textAlign = TextAlign.Center)
                if (trouble != null) TextButton({ round += 1 }) { Text("Try again") }
            }
        }
    }
    SureSheet(sure)
}

/** Pinch, drag and double-tap, the way a gallery does it. */
@Composable
private fun Zoomed(image: ImageBitmap, label: String) {
    val scope = rememberCoroutineScope()
    var room by remember { mutableStateOf(Size.Zero) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var shift by remember { mutableStateOf(Offset.Zero) }
    var gliding by remember { mutableStateOf<Job?>(null) }
    // The small and the full picture have the same shape, so the zoom stays when the full one arrives.
    val shape = image.width.toFloat() / image.height
    /** The picture never leaves the middle of the page empty. */
    fun held(at: Offset, scale: Float): Offset {
        val wide = min(room.width, room.height * shape); val high = min(room.height, room.width / shape)
        val x = max(0f, (wide * scale - room.width) / 2); val y = max(0f, (high * scale - room.height) / 2)
        return Offset(at.x.coerceIn(-x, x), at.y.coerceIn(-y, y))
    }
    /** What lies under the fingers stays there. */
    fun zoom(to: Float, around: Offset, pan: Offset = Offset.Zero) { val spot = around - room.center; shift = held(spot - (spot - shift) * (to / zoom) + pan, to); zoom = to }
    Image(
        image, label, contentScale = ContentScale.Fit,
        modifier = Modifier.fillMaxSize().onSizeChanged { room = it.toSize(); shift = held(shift, zoom) }
            .pointerInput(shape) { detectTapGestures(onDoubleTap = { at -> gliding = scope.launch { animate(zoom, if (zoom > 1.01f) 1f else 2.5f) { now, _ -> zoom(now, at) } } }) }
            .pointerInput(shape) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.changes.none { it.pressed }) break
                        val around = event.calculateCentroid(useCurrent = false)
                        if (!around.isSpecified) continue
                        gliding?.cancel()
                        zoom((zoom * event.calculateZoom()).coerceIn(1f, 5f), around, event.calculatePan())
                        if (event.changes.size > 1) event.changes.forEach { it.consume() }
                    }
                }
            }
            .graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = shift.x; translationY = shift.y },
    )
}
