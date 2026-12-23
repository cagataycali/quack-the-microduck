package technology.tiny.quack.talk

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.animate
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import java.io.File
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.DarkInside
import technology.tiny.quack.app.StopButton
import technology.tiny.quack.app.Unavailable
import technology.tiny.quack.kit.Picture
import technology.tiny.quack.kit.QuackError
import technology.tiny.quack.look.symbol

/** One picture, full screen, with zoom, a copy for the gallery and sharing. Stop stays in reach. */
@Composable
internal fun PictureScreen(picture: Picture, close: () -> Unit) {
    val item = remember { PictureStore.saved(picture.key) }
    val context = LocalContext.current
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            window ?: return@SideEffect
            window.setDimAmount(1f)
            WindowCompat.getInsetsController(window, window.decorView).run { isAppearanceLightStatusBars = false; isAppearanceLightNavigationBars = false }
        }
        DarkInside {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                if (item != null) ZoomImage(item, picture.label) else Unavailable("This picture is gone", "photo.badge.exclamationmark", text = "The dashboard keeps pictures for 15 minutes.")
                val shade = Modifier.background(Color.Black.copy(alpha = 0.55f))
                val edges = WindowInsets.safeDrawing
                Row(
                    Modifier.align(Alignment.TopCenter).fillMaxWidth().then(shade).windowInsetsPadding(edges.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).padding(horizontal = 8.dp, vertical = 6.dp),
                    Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
                ) {
                    IconButton(close) { Icon(symbol("xmark"), "Close", tint = Color.White) }
                    Text(picture.label, Modifier.weight(1f).semantics { heading() }, Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    StopButton()
                }
                if (item != null) Row(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().then(shade).windowInsetsPadding(edges.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(start = 20.dp, end = 8.dp).heightIn(min = 56.dp),
                    Arrangement.spacedBy(4.dp), Alignment.CenterVertically,
                ) {
                    Text(if (canSave) "The dashboard keeps it for 15 minutes. Save or share it to keep it." else "The dashboard keeps it for 15 minutes. Share it to keep it.", Modifier.weight(1f), Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall)
                    if (canSave) IconButton({ AppModel.shared.attempt { context.save(item.data, picture.label); "Saved to your gallery" } }) { Icon(symbol("square.and.arrow.down"), "Save to your gallery", tint = Color.White) }
                    IconButton({ AppModel.shared.attempt(quiet = true) { context.share(item.data, picture.label); "" } }) { Icon(symbol("square.and.arrow.up"), "Share", tint = Color.White) }
                }
            }
        }
    }
}

/** Pinch, drag and double-tap, the way a gallery does it. */
@Composable
private fun ZoomImage(item: PictureStore.Item, label: String) {
    val scope = rememberCoroutineScope()
    var room by remember { mutableStateOf(Size.Zero) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var shift by remember { mutableStateOf(Offset.Zero) }
    var gliding by remember { mutableStateOf<Job?>(null) }
    /** The picture never leaves the middle of the screen empty. */
    fun hold(at: Offset, scale: Float): Offset {
        val fit = min(room.width / item.image.width, room.height / item.image.height)
        val x = ((item.image.width * fit * scale - room.width) / 2).coerceAtLeast(0f)
        val y = ((item.image.height * fit * scale - room.height) / 2).coerceAtLeast(0f)
        return Offset(at.x.coerceIn(-x, x), at.y.coerceIn(-y, y))
    }
    Image(
        item.image.asImageBitmap(), label,
        Modifier.fillMaxSize().onSizeChanged { room = it.toSize(); shift = hold(shift, zoom) }
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { at ->
                    val from = zoom
                    val start = shift
                    val spot = at - room.center
                    gliding = scope.launch { animate(from, if (from > 1.01f) 1f else 3f) { now, _ -> zoom = now; shift = hold(spot - (spot - start) * (now / from), now) } }
                })
            }
            .pointerInput(Unit) {
                pinch { around, pan, by ->
                    gliding?.cancel()
                    val next = (zoom * by).coerceIn(1f, 6f)
                    val spot = around - room.center
                    // What lies under the fingers stays there.
                    shift = hold(spot - (spot - shift) * (next / zoom) + pan, next); zoom = next
                }
            }
            .graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = shift.x; translationY = shift.y },
        contentScale = ContentScale.Fit,
    )
}
/** Fingers that move or spread, from the first touch on, so that nothing jumps when the second one comes. */
private suspend fun PointerInputScope.pinch(move: (Offset, Offset, Float) -> Unit) = awaitEachGesture {
    awaitFirstDown(requireUnconsumed = false)
    while (true) {
        val event = awaitPointerEvent()
        if (event.changes.none { it.pressed }) break
        if (event.changes.none { it.positionChanged() }) continue
        move(event.calculateCentroid(useCurrent = false).takeIf { it != Offset.Unspecified } ?: continue, event.calculatePan(), event.calculateZoom())
        if (event.changes.size > 1) event.changes.forEach { it.consume() }
    }
}

// Keeping and sharing. Before Android 10 only sharing: a copy in the gallery would need a permission for all files.
private val canSave = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
private suspend fun Context.save(data: ByteArray, name: String) = withContext(Dispatchers.IO) { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) insert(data, name) }
@RequiresApi(Build.VERSION_CODES.Q)
private fun Context.insert(data: ByteArray, name: String) {
    val facts = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, fileName(name)); put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Quack"); put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    val place = contentResolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), facts) ?: throw QuackError.Refused("This phone did not let Quack save a picture.")
    contentResolver.openOutputStream(place)?.use { it.write(data) }
    contentResolver.update(place, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
}
private suspend fun Context.share(data: ByteArray, name: String) {
    // One place that is written over, so shared pictures do not pile up.
    val file = File(cacheDir, "shared/${fileName(name)}")
    withContext(Dispatchers.IO) { file.parentFile?.run { deleteRecursively(); mkdirs() }; file.writeBytes(data) }
    val address = FileProvider.getUriForFile(this, "$packageName.files", file)
    start(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, address).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = ClipData.newRawUri(name, address) }, name))
}
private fun fileName(name: String): String = name.filter { it.isLetterOrDigit() || it in " -_" }.trim().ifEmpty { "Quack" } + ".jpg"
