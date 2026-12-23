package technology.tiny.quack.camera

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Permit
import technology.tiny.quack.drive.DrivePress
import technology.tiny.quack.kit.Clock
import technology.tiny.quack.kit.QuackError
import technology.tiny.quack.kit.VideoFeed
import technology.tiny.quack.kit.words
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.monospacedDigit
import technology.tiny.quack.look.symbol

/** Keeps pictures and short clips of the duck's camera in the person's gallery. */
object CameraKeeper {
    const val longest = 60.0
    /** When the clip that is being recorded began, on [Clock]. */
    var since by mutableStateOf<Double?>(null); private set
    private val one = Dispatchers.Default.limitedParallelism(1)

    fun picture(feed: VideoFeed, context: Context) {
        val jpeg = feed.frame?.jpeg
        if (feed.state != VideoFeed.State.fresh || jpeg == null) return AppModel.shared.say("There is no fresh picture to save.", bad = true)
        AppModel.shared.attempt {
            allow()
            keep(context.applicationContext, video = false) { it.write(jpeg) }
            "Picture saved to your gallery"
        }
    }
    /** Starts a clip, or ends and saves it. It also ends after a minute, with the picture, and when the app goes away. */
    fun clip(feed: VideoFeed, context: Context) {
        if (since != null) { since = null; return }
        val model = AppModel.shared
        if (feed.state != VideoFeed.State.fresh) return model.say("There is no fresh picture to record.", bad = true)
        model.scope.launch {
            try {
                allow()
                record(feed, context.applicationContext, whileShown = { model.visible })
                model.say("Clip saved to your gallery")
            } catch (e: CancellationException) { throw e } catch (e: Exception) { model.say(if (e is QuackError) e.words else "The clip could not be saved.", bad = true) }
        }
    }
    internal suspend fun record(feed: VideoFeed, context: Context, whileShown: () -> Boolean) {
        val began = Clock.now()
        since = began
        val file = File.createTempFile("duck-", ".mp4", context.cacheDir)
        val writer = ClipWriter(file)
        val hold = AppModel.shared.scope.launch { feed.hold() }
        try {
            var last = 0
            while (since == began && Clock.now() - began < longest && feed.state != VideoFeed.State.gone && whileShown()) {
                val frame = feed.frame
                val picture = frame?.image as? PhonePicture
                if (frame != null && picture != null && frame.number != last && picture.keep()) {
                    last = frame.number
                    try { withContext(one) { writer.add(picture.bitmap) } } finally { picture.done() }
                }
                delay(20)
            }
            if (since == began) since = null
            withContext(one) { writer.finish() }
            keep(context, video = true) { to -> file.inputStream().use { it.copyTo(to) } }
        } finally {
            hold.cancel()
            if (since == began) since = null
            withContext(NonCancellable + one) { writer.close(); file.delete() }
        }
    }

    /** Puts something into the gallery, where it shows up only once it is complete. */
    private suspend fun keep(context: Context, video: Boolean, write: (OutputStream) -> Unit) = withContext(Dispatchers.IO) {
        val files = context.contentResolver
        val new = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        val name = "Duck " + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm.ss"))
        val about = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name + if (video) ".mp4" else ".jpg")
            put(MediaStore.MediaColumns.MIME_TYPE, if (video) "video/mp4" else "image/jpeg")
            if (new) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, (if (video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES) + "/Quack")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }
        val place = files.insert(if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI, about) ?: throw IOException("No place in the gallery")
        try {
            files.openOutputStream(place)?.use(write) ?: throw IOException("No place in the gallery")
            if (new) files.update(place, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) { files.delete(place, null, null); throw e }
        place
    }
    /** Since Android 10 an app may add to the gallery. Android 9 wants a yes first. */
    private suspend fun allow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return
        if (!Permit.ask(Manifest.permission.WRITE_EXTERNAL_STORAGE)) throw QuackError.Refused("Quack may not add to your gallery. You can allow it in Settings → Apps → Quack.")
    }
}

/** Shown while a clip runs: how long already, and the way to end it. */
@Composable
fun CameraClipChip(feed: VideoFeed) {
    val since = CameraKeeper.since ?: return
    val context = LocalContext.current
    var seconds by remember { mutableIntStateOf(0) }
    LaunchedEffect(since) { while (true) { seconds = (Clock.now() - since).toInt(); delay(200) } }
    DrivePress({ CameraKeeper.clip(feed, context) }, shape = CircleShape, color = Theme.pane, label = "End the clip and save it") {
        Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Icon(symbol("stop.circle.fill"), null, tint = Theme.stop)
            Text("%d:%02d".format(seconds / 60, seconds % 60), style = MaterialTheme.typography.labelLarge.monospacedDigit())
        }
    }
}
