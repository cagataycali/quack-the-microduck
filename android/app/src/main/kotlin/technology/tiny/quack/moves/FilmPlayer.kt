package technology.tiny.quack.moves

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Matrix
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import java.io.File
import technology.tiny.quack.kit.GalleryMedia

/** Whether films may play by themselves: not with Battery Saver, not with Data Saver, not on a hot phone. */
object FilmRules {
    /** Why they do not. */
    var saving by mutableStateOf<String?>(null); private set
    @Volatile private var data = false
    private var watching = false

    /** Follows the phone from the first film on, for as long as the app lives. Call it on the main thread. */
    fun watch(context: Context) {
        if (watching) return
        watching = true
        val app = context.applicationContext
        val power = app.getSystemService(PowerManager::class.java)
        val net = app.getSystemService(ConnectivityManager::class.java)
        fun look() {
            data = net.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED && net.isActiveNetworkMetered
            saving = when {
                data -> "Data Saver is on"
                power.isPowerSaveMode -> "Battery Saver is on"
                Build.VERSION.SDK_INT >= 29 && power.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE -> "The phone is hot"
                else -> null
            }
        }
        val told = object : BroadcastReceiver() { override fun onReceive(context: Context, intent: Intent) = look() }
        val news = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED).apply { addAction(ConnectivityManager.ACTION_RESTRICT_BACKGROUND_CHANGED) }
        ContextCompat.registerReceiver(app, told, news, ContextCompat.RECEIVER_NOT_EXPORTED)
        if (Build.VERSION.SDK_INT >= 29) power.addThermalStatusListener(app.mainExecutor) { look() }
        net.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, now: NetworkCapabilities) = look()
        }, Handler(Looper.getMainLooper()))
        GalleryMedia.shared.saving = { data }
        look()
    }
}

/**
 * The players of the films. Making one costs a moment, so a few of them are handed on from card to card. One that waits
 * holds no decoder, and when nothing has played for a while they are all gone.
 */
@OptIn(UnstableApi::class)
private object FilmPlayers {
    private val waiting = ArrayDeque<ExoPlayer>()
    private val main = Handler(Looper.getMainLooper())
    private val clear = Runnable { waiting.forEach(ExoPlayer::release); waiting.clear() }

    fun take(context: Context): ExoPlayer { main.removeCallbacks(clear); return waiting.removeLastOrNull() ?: made(context.applicationContext) }
    fun give(player: ExoPlayer) {
        player.stop(); player.clearMediaItems()
        if (waiting.size < 5) waiting += player else player.release()
        main.removeCallbacks(clear); main.postDelayed(clear, 8000)
    }
    private fun made(context: Context): ExoPlayer = picturePlayer(context).apply { repeatMode = Player.REPEAT_MODE_ONE }
}
/** Plays only pictures: without anything that plays sound, music from another app goes on. */
@OptIn(UnstableApi::class)
internal fun picturePlayer(context: Context): ExoPlayer {
    val pictures = RenderersFactory { handler, video, _, _, _ ->
        arrayOf<Renderer>(
            MediaCodecVideoRenderer.Builder(context).setMediaCodecSelector(MediaCodecSelector.DEFAULT).setEnableDecoderFallback(true)
                .setEventHandler(handler).setEventListener(video).build(),
        )
    }
    return ExoPlayer.Builder(context, pictures).build()
}

/** Plays a film over and over without sound, and says when its first picture is there. */
@Composable
internal fun LoopingFilm(file: File, modifier: Modifier = Modifier, rolling: (Boolean) -> Unit) {
    val tell by rememberUpdatedState(rolling)
    AndroidView({ FilmScreen(it, file) { on -> tell(on) } }, modifier, onRelease = FilmScreen::leave)
}

@SuppressLint("ViewConstructor")
private class FilmScreen(context: Context, file: File, private val rolling: (Boolean) -> Unit) : TextureView(context), Player.Listener {
    private val player = FilmPlayers.take(context)
    private var film = VideoSize.UNKNOWN

    init {
        player.addListener(this)
        player.setVideoTextureView(this)
        player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
        player.prepare()
        player.play()
    }
    fun leave() { player.removeListener(this); player.clearVideoTextureView(this); FilmPlayers.give(player) }

    override fun onRenderedFirstFrame() = rolling(true)
    // The poster comes back. Another try would fail the same way.
    override fun onPlayerError(error: PlaybackException) = rolling(false)
    override fun onVideoSizeChanged(size: VideoSize) { film = size; shape(film, fill = true) }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { super.onSizeChanged(w, h, oldw, oldh); shape(film, fill = true) }
}

/** A TextureView stretches its picture over all of itself. This gives it back its shape: over all of it, or whole inside it. */
internal fun TextureView.shape(film: VideoSize, fill: Boolean) {
    val across = film.width * film.pixelWidthHeightRatio; val down = film.height.toFloat()
    if (across <= 0 || down <= 0 || width == 0 || height == 0) return
    val scale = if (fill) maxOf(width / across, height / down) else minOf(width / across, height / down)
    setTransform(Matrix().apply { setScale(across * scale / width, down * scale / height, width / 2f, height / 2f) })
}
