package technology.tiny.quack.talk

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import technology.tiny.quack.app.Args
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.kit.API
import technology.tiny.quack.kit.Picture
import technology.tiny.quack.kit.QuackError
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

/** Pictures in a message. The dashboard keeps them for about 15 minutes; what was loaded stays until the app ends. */
@Composable
fun Pictures(images: List<Picture>, modifier: Modifier = Modifier, atEnd: Boolean = false) {
    var shown by remember { mutableStateOf<Picture?>(null) }
    Box(modifier.fillMaxWidth(), if (atEnd) Alignment.CenterEnd else Alignment.CenterStart) {
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            for (image in images) Thumb(image, if (images.size == 1) 190.dp else 130.dp) { shown = image }
        }
    }
    shown?.let { PictureScreen(it) { shown = null } }
    // `view`: opens the last picture, for screenshots.
    if (Args.bool("view")) LaunchedEffect(Unit) { delay(3000); shown = images.last() }
}

object PictureStore {
    class Item(val data: ByteArray, val image: Bitmap)
    private val kept = object : LruCache<String, Item>(48 shl 20) { override fun sizeOf(key: String, value: Item) = value.data.size + value.image.byteCount }
    fun saved(key: String): Item? = kept.get(key)
    suspend fun load(key: String, api: API): Item {
        saved(key)?.let { return it }
        val data = api.picture(key)
        val item = withContext(Dispatchers.Default) { read(data) } ?: throw QuackError.Refused("Not a picture")
        kept.put(key, item)
        return item
    }
    private fun read(data: ByteArray): Item? = BitmapFactory.decodeByteArray(data, 0, data.size)?.let { it.prepareToDraw(); Item(data, it) }
    /** A picture that is shown once, such as what the duck sees now. */
    suspend fun decode(data: ByteArray): Bitmap? = withContext(Dispatchers.Default) { read(data)?.image }
}

private sealed interface Phase {
    data object Loading : Phase
    class Here(val image: Bitmap) : Phase
    data object Gone : Phase
    data object Failed : Phase
}

@Composable
private fun Thumb(picture: Picture, height: Dp, open: () -> Unit) {
    val api = LocalFlock.current.api
    var phase by remember(picture.key) { mutableStateOf(PictureStore.saved(picture.key)?.let { Phase.Here(it.image) } ?: Phase.Loading) }
    var tries by remember { mutableIntStateOf(0) }
    LaunchedEffect(picture.key, tries) {
        if (phase is Phase.Here) return@LaunchedEffect
        phase = Phase.Loading
        phase = try { Phase.Here(PictureStore.load(picture.key, api).image) } catch (e: CancellationException) { throw e } catch (e: Exception) {
            if (e is QuackError.Refused || e is QuackError.Unexpected) Phase.Gone else Phase.Failed
        }
    }
    val shape = RoundedCornerShape(16.dp)
    when (val now = phase) {
        is Phase.Here -> Box(
            Modifier.height(height).aspectRatio(now.image.width.toFloat() / now.image.height).clip(shape).clickable(onClickLabel = "Open it full screen", onClick = open)
                .semantics(mergeDescendants = true) { contentDescription = "Picture: ${picture.label}" },
        ) {
            Image(now.image.asImageBitmap(), null, Modifier.matchParentSize(), contentScale = ContentScale.Fit)
            Text(
                picture.label, Modifier.align(Alignment.BottomStart).padding(8.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 10.dp, vertical = 4.dp),
                color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall,
            )
        }
        Phase.Loading -> Surface(Modifier.size(height * 1.33f, height), shape, Theme.base) { Box(contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(28.dp)) } }
        Phase.Gone -> Note("photo.badge.exclamationmark", "This picture is gone. The dashboard keeps pictures for 15 minutes.")
        Phase.Failed -> Note("arrow.clockwise", "This picture did not load. Tap to try again.") { tries += 1 }
    }
}

@Composable
private fun Note(sign: String, text: String, onClick: (() -> Unit)? = null) {
    val shape = RoundedCornerShape(16.dp)
    val inside: @Composable () -> Unit = {
        // A row that scrolls sideways offers endless width, so the text needs a limit to wrap.
        Row(Modifier.widthIn(max = 300.dp).padding(horizontal = 14.dp, vertical = 12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Icon(symbol(sign), null, Modifier.size(20.dp))
            Text(text, style = MaterialTheme.typography.bodySmall)
        }
    }
    if (onClick == null) Surface(shape = shape, color = Theme.base, contentColor = Theme.sub, content = inside) else Surface(onClick, shape = shape, color = Theme.base, contentColor = Theme.sub, content = inside)
}
