package technology.tiny.quack.care

import android.text.format.DateFormat
import androidx.collection.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import technology.tiny.quack.app.LocalPath
import technology.tiny.quack.app.Page
import technology.tiny.quack.app.windowSize
import technology.tiny.quack.app.Unavailable
import technology.tiny.quack.kit.CarePhoto
import technology.tiny.quack.kit.CareTopic
import technology.tiny.quack.kit.CareWords
import technology.tiny.quack.kit.photo
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

/** The pictures it keeps. They stay on the robot until somebody deletes them there. */
@Composable
fun PhotosPage(care: Care) {
    CareOpen(care, CareTopic.photos)
    val path = LocalPath.current
    val again = remember { Again() }
    val photos = care.last("photo.list")?.let(CarePhoto::list)
    Page(CareTopic.photos.title, wide = true) { room ->
        Pulling(again.pulled, again::pull, room) {
            LazyVerticalGrid(
                GridCells.Adaptive(if (windowSize().width >= 600.dp) 220.dp else 156.dp), Modifier.fillMaxSize(), contentPadding = room.with(side = 16.dp, top = 8.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item("head", { GridItemSpan(maxLineSpan) }) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        CompositionLocalProvider(LocalAgain provides again) { Reading(care, "photo.list") {} }
                        JobNote(care, CareTopic.photos)
                    }
                }
                items(photos.orEmpty(), { it.id }) { photo -> PhotoTile(care, photo, Modifier.animateItem()) { path.push("photo ${photo.id}") { PhotoPage(care, photo) } } }
                if (photos?.isEmpty() == true) item("none", { GridItemSpan(maxLineSpan) }) {
                    Unavailable("No photos", "photo.on.rectangle.angled", Modifier.aspectRatio(1f), "Take a photo from Play: the duck poses, and the picture is kept on the robot.")
                }
                if (care.near.isNotEmpty()) item("near", { GridItemSpan(maxLineSpan) }) { Text(care.near, Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall, color = Theme.sub, textAlign = TextAlign.Center) }
            }
        }
    }
}

/** Small pictures already fetched, so scrolling and coming back do not ask the robot again. */
internal object PhotoShelf {
    private val small = LruCache<String, ImageBitmap>(80)
    fun of(care: Care, photo: CarePhoto): ImageBitmap? = small["${care.id} ${photo.id}"]
    suspend fun fetch(care: Care, photo: CarePhoto): ImageBitmap? =
        of(care, photo) ?: care.desk.flock.api.photo(care.id, photo.id, small = true).picture()?.also { small.put("${care.id} ${photo.id}", it) }
}
internal val CarePhoto.said: String get() = "Photo from ${CareWords.day(date, long = true)}"
/** "22 Dec, 09:41": on a small tile the year is too much. */
private val CarePhoto.brief: String
    get() {
        val locale = Locale.Builder().setLanguage("en").setRegion(Locale.getDefault().country).build()
        return DateFormat.format(DateFormat.getBestDateTimePattern(locale, if (CareWords.hours24 == false) "dMMMhmm" else "dMMMHHmm"), Date.from(date)).toString()
    }

@Composable
private fun PhotoTile(care: Care, photo: CarePhoto, modifier: Modifier, open: () -> Unit) {
    var picture by remember { mutableStateOf(PhotoShelf.of(care, photo)) }
    var missing by remember { mutableStateOf(false) }
    // Bluetooth carries one small picture in many seconds: only the ones somebody opens.
    val slow = care.isBluetooth
    LaunchedEffect(slow) {
        if (picture != null || slow) return@LaunchedEffect
        picture = try { PhotoShelf.fetch(care, photo) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        missing = picture == null
    }
    Box(
        modifier.aspectRatio(4 / 3f).clip(RoundedCornerShape(Theme.radius)).background(Theme.paper).clickable(onClick = open)
            .clearAndSetSemantics { contentDescription = photo.said; role = Role.Button; onClick { open(); true } },
        Alignment.Center,
    ) {
        val shown = picture
        if (shown != null) Image(shown, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else if (missing) Icon(symbol("photo.badge.exclamationmark"), null, tint = Theme.sub)
        else if (slow) Icon(symbol("photo"), null, tint = Theme.sub)
        // Above the date, also when the letters are large.
        else CircularProgressIndicator(Modifier.align(Alignment.TopCenter).padding(top = 22.dp).size(32.dp))
        Text(photo.brief, Modifier.align(Alignment.BottomStart).padding(8.dp).background(Theme.pane, CircleShape).padding(horizontal = 9.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium)
    }
}
