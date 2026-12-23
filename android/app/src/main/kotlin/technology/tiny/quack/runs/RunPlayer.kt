package technology.tiny.quack.runs

import android.content.Context
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.LruCache
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import technology.tiny.quack.kit.API
import technology.tiny.quack.kit.RunDetail
import technology.tiny.quack.kit.picture
import technology.tiny.quack.kit.save
import technology.tiny.quack.kit.words
import technology.tiny.quack.moves.picturePlayer
import technology.tiny.quack.moves.shape

/**
 * One playhead for everything a run has: the figure, the pictures, the video, the sound, the charts and the steps.
 * It keeps its place while another tab is shown; [enter] and [leave] say when somebody looks.
 */
@Stable
class RunPlayer(val detail: RunDetail, private val api: API) {
    enum class Look(val title: String) { twin("3D"), camera("Camera"), video("Video") }

    var t by mutableDoubleStateOf(0.0); private set
    var playing by mutableStateOf(false); private set
    /** The step under the playhead. Kept apart from `t`, so the list is drawn again only when it changes. */
    var step by mutableStateOf<Int?>(null); private set
    var look by mutableStateOf(if (detail.run.images > 0) Look.camera else Look.twin); private set
    var picture by mutableStateOf<ImageBitmap?>(null); private set
    var video by mutableStateOf<ExoPlayer?>(null); private set
    var sound by mutableStateOf<ExoPlayer?>(null); private set
    /** Something large that is being fetched, and why it did not come. */
    var loading by mutableStateOf<String?>(null); private set
    var trouble by mutableStateOf<String?>(null); private set

    private var context: Context? = null
    private var scope: CoroutineScope? = null
    private var clock: Job? = null
    private var fetching: Job? = null
    private var wanted: Int? = null
    private var film: File? = null
    private var tape: File? = null
    private var hears = false
    // Unpacked, one picture can take four megabytes.
    private val pictures = object : LruCache<Int, ImageBitmap>(48 shl 20) { override fun sizeOf(key: Int, value: ImageBitmap): Int = value.width * value.height * 4 }

    val end: Double get() = detail.seconds
    val looks: List<Look> = Look.entries.filter { it == Look.twin || if (it == Look.camera) detail.run.images > 0 else detail.video != null }
    val canHear: Boolean get() = detail.sound != null

    fun enter(context: Context, scope: CoroutineScope) {
        this.context = context.applicationContext; this.scope = scope
        move(t)
        if (look == Look.video) loadVideo()
        if (hears) loadSound()
    }
    fun leave() {
        pause()
        fetching?.cancel(); fetching = null
        video?.release(); video = null
        sound?.release(); sound = null
        scope = null; context = null
    }

    fun show(new: Look) { look = new; trouble = null; if (new == Look.video) loadVideo() }
    fun toggle() { if (playing) pause() else play() }
    fun play() {
        if (end <= 0 || playing) return
        if (t >= end - 0.05) move(0.0)
        playing = true
        align()
        clock = scope?.launch {
            var last = System.nanoTime()
            while (isActive) {
                delay(50)
                val now = System.nanoTime()
                move(t + (now - last) / 1e9); last = now
                keepTogether()
                if (t >= end) pause()
            }
        }
    }
    fun pause() { playing = false; clock?.cancel(); clock = null; video?.pause(); sound?.pause() }
    /** The playhead was moved by a finger or a step. */
    fun seek(to: Double) { move(to); align() }

    private fun move(to: Double) {
        t = to.coerceIn(0.0, end)
        val now = detail.step(t)?.id
        if (now != step) step = now
        want(detail.sample(t)?.image)
    }

    // Pictures

    /** Only the newest wish counts: on a slow link the pictures get fewer, never late. */
    private fun want(image: Int?) {
        wanted = image
        if (image == null) return
        pictures[image]?.let { if (picture !== it) picture = it; return }
        if (fetching?.isActive == true) return
        fetching = scope?.launch {
            while (true) {
                val next = wanted?.takeIf { pictures[it] == null } ?: break
                val ready = try {
                    val raw = api.picture(detail.run.id, next)
                    withContext(Dispatchers.Default) { ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(raw))).asImageBitmap() }
                } catch (e: CancellationException) { throw e } catch (_: Exception) { break }
                pictures.put(next, ready); picture = ready
            }
        }
    }

    // Video and sound

    private fun loadVideo() {
        if (video != null || detail.video == null || loading != null) return
        load("video", "mp4", film, { film = it }) { context, file ->
            video = picturePlayer(context).apply { setMediaItem(MediaItem.fromUri(Uri.fromFile(file))); prepare() }
        }
    }
    fun toggleSound() {
        hears = sound == null
        if (hears) loadSound() else { sound?.release(); sound = null }
    }
    private fun loadSound() = load("sound", "wav", tape, { tape = it }) { context, file ->
        // It asks for no attention of its own: music and a voice call go on.
        val kind = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build()
        sound = ExoPlayer.Builder(context).setAudioAttributes(kind, false).build().apply { setMediaItem(MediaItem.fromUri(Uri.fromFile(file))); prepare() }
    }
    private fun load(kind: String, ending: String, have: File?, keep: (File) -> Unit, ready: (Context, File) -> Unit) {
        scope?.launch {
            trouble = null
            try {
                val file = have?.takeIf { it.exists() } ?: run {
                    loading = "Loading the $kind…"
                    api.save("/api/runs/${detail.run.id}/$kind", name = "${detail.run.id}.$ending").also(keep)
                }
                context?.let { ready(it, file) }
                align()
            } catch (e: CancellationException) { throw e } catch (e: Exception) { trouble = "The $kind did not load. ${e.words}" } finally { loading = null }
        }
    }
    /** Puts video and sound where the playhead is. They began a little after the run, each at its own moment. */
    private fun align() {
        video?.follow(t - (detail.video?.start ?: 0.0))
        sound?.follow(t - (detail.sound?.start ?: 0.0))
    }
    private fun ExoPlayer.follow(at: Double) {
        seekTo((maxOf(at, 0.0) * 1000).toLong())
        playWhenReady = playing && at >= 0 && (duration == C.TIME_UNSET || at * 1000 < duration)
    }
    private fun keepTogether() {
        if (look == Look.video) video?.let { if (it.strays(t - (detail.video?.start ?: 0.0), 400)) it.follow(t - (detail.video?.start ?: 0.0)) }
        sound?.let { if (it.strays(t - (detail.sound?.start ?: 0.0), 300)) it.follow(t - (detail.sound?.start ?: 0.0)) }
    }
    /** It is not where the playhead is. While it still gets ready, another jump would only make it later. */
    private fun ExoPlayer.strays(at: Double, most: Int): Boolean =
        at >= 0 && playbackState == Player.STATE_READY && at * 1000 < duration - 100 && (!playWhenReady || abs(currentPosition - at * 1000) > most)
}

/** The video without controls of its own: the run's playhead moves it. */
@Composable
internal fun RunVideo(player: ExoPlayer, modifier: Modifier = Modifier) {
    AndroidView({ VideoScreen(it) }, modifier, onRelease = { it.show(null) }) { it.show(player) }
}
@OptIn(UnstableApi::class)
private class VideoScreen(context: Context) : TextureView(context), Player.Listener {
    private var player: ExoPlayer? = null
    fun show(new: ExoPlayer?) {
        if (new === player) return
        player?.run { removeListener(this@VideoScreen); clearVideoTextureView(this@VideoScreen) }
        player = new
        new?.run { addListener(this@VideoScreen); setVideoTextureView(this@VideoScreen); shape(videoSize, fill = false) }
    }
    override fun onVideoSizeChanged(size: VideoSize) = shape(size, fill = false)
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { super.onSizeChanged(w, h, oldw, oldh); player?.let { shape(it.videoSize, fill = false) } }
}
