package technology.tiny.quack.moves

import android.content.Context
import android.graphics.ImageDecoder
import android.util.LruCache
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import technology.tiny.quack.kit.Clip
import technology.tiny.quack.kit.GalleryMedia
import technology.tiny.quack.kit.Shell
import technology.tiny.quack.look.PixelDuck
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.color

/** Which cards of a screen play: those well in view, once the list rests, and only a few at a time. */
@Stable
class FilmStage(private val scope: CoroutineScope) {
    private var playing by mutableStateOf<Set<String>>(emptySet())
    private val inView = LinkedHashSet<String>()
    private var soon: Job? = null
    /** False while another page or another app covers the screen. */
    var open = true
        set(value) { if (field != value) { field = value; arrange(0) } }

    fun plays(id: String): Boolean = id in playing
    fun see(id: String, visible: Boolean) {
        // The one that came last waits longest for its turn.
        if (!inView.remove(id) && !visible) return
        if (visible) inView += id
        arrange(300)
    }
    private fun arrange(wait: Long) {
        soon?.cancel()
        soon = scope.launch {
            delay(wait)
            playing = if (open) inView.take(MOST).toSet() else emptySet()
        }
    }
    private companion object { const val MOST = 5 }
}

/** Whether the card with this name plays now. The card puts [onStage] on what it shows. */
@Composable
fun FilmStage.follow(id: String): Boolean {
    DisposableEffect(this, id) { onDispose { see(id, false) } }
    val now by remember(this, id) { derivedStateOf { plays(id) } }
    return now
}
fun Modifier.onStage(stage: FilmStage, id: String): Modifier = onVisibilityChanged(minFractionVisible = 0.6f) { stage.see(id, it) }

/**
 * A move's poster, and its film while it `plays`.
 *
 * @param width pixels across, for a poster no larger than needed
 * @param name gives a move without a film a colour of its own
 * @param wanted a person asked for this film, so it comes although films save data now
 */
@Composable
fun FilmView(clip: Clip?, plays: Boolean, modifier: Modifier = Modifier, width: Int = 600, name: String = "", wanted: Boolean = false) {
    val address = clip?.poster
    var poster by remember(address, width) { mutableStateOf(address?.let { Posters.kept(it, width) }) }
    LaunchedEffect(address, width) { if (poster == null && address != null) poster = Posters.load(address, width) }

    var file by remember(clip?.video) { mutableStateOf<File?>(null) }
    var rolling by remember(clip?.video) { mutableStateOf(false) }
    LaunchedEffect(clip?.video, plays) {
        if (!plays) rolling = false else if (file == null) clip?.video?.let { url ->
            file = try { GalleryMedia.shared.file(url, wanted) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        }
    }
    val film = file.takeIf { plays }
    val shows = film != null && rolling
    // The poster lies over the film until its first picture is there: a film that nobody sees yet is never drawn at all.
    val veil by animateFloatAsState(if (shows) 0f else 1f, if (shows) tween(250) else snap(), label = "veil")
    val arrived by animateFloatAsState(if (poster == null) 0f else 1f, if (address?.let { Posters.kept(it, width) } == null) tween(250) else snap(), label = "poster")
    Box(modifier.clipToBounds().clearAndSetSemantics {}) {
        if (film != null) LoopingFilm(film, Modifier.fillMaxSize()) { rolling = it }
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (shows) veil else 1f }) {
            if (poster == null || arrived < 1f) NoFilm(Modifier.fillMaxSize(), name, quiet = clip != null)
            poster?.let { Image(it, null, Modifier.fillMaxSize().alpha(arrived), contentScale = ContentScale.Crop) }
        }
    }
}

/** Stands in where nobody filmed the move, or while its poster is on the way. */
@Composable
fun NoFilm(modifier: Modifier = Modifier, name: String = "", quiet: Boolean = false) {
    val tints = listOf(Theme.mint, Theme.cream, Shell.sky.color.copy(alpha = 0.35f), Shell.lavender.color.copy(alpha = 0.35f))
    val tint = tints[name.encodeToByteArray().fold(0) { all, one -> (all * 31 + (one.toInt() and 0xFF)) and 0xFFFF } % tints.size]
    Box(modifier.background(Theme.stage).background(Brush.linearGradient(listOf(tint, tint.copy(alpha = tint.alpha * 0.25f)))), Alignment.Center) {
        if (!quiet) PixelDuck(Modifier.padding(10.dp).sizeIn(maxWidth = 72.dp, maxHeight = 72.dp).alpha(0.9f))
    }
}

/** Pictures of the films, in the size they are shown. */
object Posters {
    private val cache = object : LruCache<String, ImageBitmap>((Runtime.getRuntime().maxMemory() / 8).coerceAtMost(60L shl 20).toInt()) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
    }
    private val work = Dispatchers.IO.limitedParallelism(3)
    private fun key(url: HttpUrl, width: Int) = "$width $url"
    fun kept(url: HttpUrl, width: Int): ImageBitmap? = cache[key(url, width)]
    suspend fun load(url: HttpUrl, width: Int): ImageBitmap? {
        kept(url, width)?.let { return it }
        return try {
            val file = GalleryMedia.shared.file(url)
            withContext(work) {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
                    val share = width.toFloat() / maxOf(info.size.width, info.size.height)
                    if (share < 1) decoder.setTargetSize(maxOf(1, (info.size.width * share).toInt()), maxOf(1, (info.size.height * share).toInt()))
                }.asImageBitmap()
            }.also { cache.put(key(url, width), it) }
        } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
    }
}

/** Films may play by themselves here. */
@Composable
fun filmsPlay(still: Boolean): Boolean {
    val context: Context = LocalContext.current
    remember(context) { FilmRules.watch(context); true }
    return !still && FilmRules.saving == null
}
