package technology.tiny.quack.camera

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.delay
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.VideoFeed
import technology.tiny.quack.look.PixelDuck
import technology.tiny.quack.look.monospacedDigit
import technology.tiny.quack.look.symbol

/** What to say when there is no picture, or only an old one. */
internal enum class CameraMessage {
    none, waiting, gone, old;
    companion object {
        fun of(feed: VideoFeed): CameraMessage? = when {
            feed.frame != null -> if (feed.state == VideoFeed.State.fresh) null else old
            feed.state == VideoFeed.State.gone -> gone
            else -> waiting
        }
        /** Whole seconds since the picture was taken. */
        fun age(feed: VideoFeed): Int = feed.frame?.let { maxOf(1, Duration.between(it.date, Instant.now()).seconds.toInt()) } ?: 1
    }
}

@Composable
internal fun CameraMessage(kind: CameraMessage, duck: Duck, feed: VideoFeed, room: PaddingValues, width: Dp, height: Dp) {
    val small = width < 210.dp || height < 150.dp
    BoxWithConstraints(Modifier.fillMaxSize().padding(room), Alignment.Center) {
        // The words matter more than the sign above them.
        val tight = !small && maxHeight < 152.dp * LocalDensity.current.fontScale
        if (kind == CameraMessage.old) Age(feed, small)
        // An offline duck does not come back in a moment.
        else Words(if (kind == CameraMessage.waiting && !duck.live.online) CameraMessage.gone else kind, duck, small, tight)
    }
}
@Composable
private fun Age(feed: VideoFeed, small: Boolean) {
    var age by remember { mutableIntStateOf(CameraMessage.age(feed)) }
    LaunchedEffect(feed) { while (true) { age = CameraMessage.age(feed); delay(250) } }
    Row(Modifier.background(Color.Black.copy(alpha = 0.6f), CircleShape).padding(horizontal = if (small) 8.dp else 14.dp, vertical = if (small) 4.dp else 9.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Icon(symbol("clock.badge.exclamationmark"), null, Modifier.size(if (small) 14.dp else 20.dp), tint = Color.White)
        Text(if (small) "$age s old" else "Picture is $age s old", style = (if (small) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelLarge).monospacedDigit(), color = Color.White)
    }
}
@Composable
private fun Words(kind: CameraMessage, duck: Duck, small: Boolean, tight: Boolean) {
    Column(Modifier.padding(if (small || tight) 6.dp else 24.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(if (small) 4.dp else 10.dp), Alignment.CenterHorizontally) {
        if (!tight) when (kind) {
            CameraMessage.none -> PixelDuck(Modifier.size(if (small) 28.dp else 72.dp))
            CameraMessage.waiting -> CircularProgressIndicator(Modifier.size(if (small) 18.dp else 40.dp), Color.White, if (small) 2.dp else 4.dp)
            else -> Icon(symbol("video.slash.fill"), null, Modifier.size(if (small) 20.dp else 40.dp), tint = Color.White.copy(alpha = 0.8f))
        }
        if (!small || kind == CameraMessage.none) Text(
            when (kind) {
                CameraMessage.none -> if (small) "No camera" else "A simulated duck has no camera"
                CameraMessage.waiting -> "Waiting for the camera"
                else -> if (duck.live.online) "No picture" else "${duck.name} is offline"
            },
            style = if (small) MaterialTheme.typography.labelSmall else MaterialTheme.typography.titleMedium, color = Color.White, textAlign = TextAlign.Center,
        )
        if (!small) Text(
            when (kind) {
                CameraMessage.none -> "Its 3D twin shows everything it does."
                CameraMessage.waiting -> "The picture starts in a moment."
                else -> if (duck.live.online) "The duck sends no pictures now. Quack keeps trying." else "The picture comes back when the duck does."
            },
            Modifier.widthIn(max = 300.dp), style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.75f), textAlign = TextAlign.Center,
        )
    }
}
