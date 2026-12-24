package technology.tiny.quack.camera

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import technology.tiny.quack.kit.Depth
import technology.tiny.quack.kit.DepthField
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.MapLength
import technology.tiny.quack.kit.Sense
import technology.tiny.quack.kit.VideoFeed
import technology.tiny.quack.kit.field
import technology.tiny.quack.kit.settled
import technology.tiny.quack.look.hex
import technology.tiny.quack.look.monospacedDigit

/** How far away the things in the camera's picture are. That comes fifteen times a second, so it is worked out away from the screen. */
@Stable
internal class CameraDepth {
    class Shown(val field: DepthField, val parts: List<DepthField.Part>, val wash: ImageBitmap)
    var shown by mutableStateOf<Shown?>(null); private set
    /** Why there is nothing to draw. */
    var trouble by mutableStateOf<String?>(null); private set

    /** For somebody who does not see the picture. */
    val sentence: String get() = shown?.let { " The nearest thing in the picture is ${words(it.parts.minOf { part -> part.mm })} away." } ?: ""
    /** Goes behind the name of a thing in a box. */
    fun behind(box: List<Double>): String = shown?.field?.inBox(box)?.let { " · " + words(it) } ?: ""

    /** Asks for a duck's distances until it is cancelled. `shape` is the picture's width divided by its height. */
    suspend fun follow(flock: Flock, id: String, shape: () -> Double?) {
        // Two of these may be there for a moment, while one screen makes room for the next.
        val place = "camera depth ${System.identityHashCode(this)}"
        var last: Depth? = null
        flock.watch(place, Sense.depth)
        try {
            snapshotFlow { flock.duck(id)?.live?.depth to shape() }.collect { (sensor, aspect) ->
                val seen = sensor?.seen?.settled(last)
                last = seen
                val next = if (seen == null || aspect == null) null else withContext(Dispatchers.Default) { seen.field(aspect)?.let { Shown(it, it.ninths(), wash(it)) } }
                shown = next
                trouble = if (next != null) null else sensor?.trouble ?: if (seen?.at == null) "Measuring…" else "Nothing in reach"
            }
        } finally { flock.watch(place, null); shown = null; trouble = null }
    }

    companion object {
        fun words(mm: Double): String = MapLength.words(mm / 1000)
        /** So small that stretching it also makes it soft. */
        private const val WIDE = 48
        private fun wash(field: DepthField): ImageBitmap {
            val tall = (WIDE / field.aspect).roundToInt().coerceIn(1, 2 * WIDE)
            return Bitmap.createBitmap(field.wash(WIDE, tall), WIDE, tall, Bitmap.Config.ARGB_8888).asImageBitmap()
        }
    }
}

/**
 * A soft blue over the picture that grows stronger the nearer things are, and up to nine distances on it. It is read while
 * drawing and takes no presses.
 *
 * @param tags the tags are marked too, and say their distance themselves
 * @param free the part of the picture that is seen, in its own pixels
 */
@Composable
internal fun CameraDepthLayer(depth: CameraDepth, feed: VideoFeed, tags: Boolean, free: Rect, modifier: Modifier = Modifier) {
    val words = rememberTextMeasurer(cacheSize = 32)
    var at by remember { mutableStateOf(Offset.Zero) }
    Canvas(modifier.onGloballyPositioned { at = it.positionInWindow() }.graphicsLayer()) {
        val now = depth.shown ?: return@Canvas
        drawImage(now.wash, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()), filterQuality = FilterQuality.Low)
        // Too small a picture for words: the colour alone still helps.
        if (size.width < 220.dp.toPx()) return@Canvas
        // Like the other words over a picture, these do not grow as far as those on a page.
        val sp = 1.sp.toPx() * minOf(1f, 1.6f / fontScale)
        val font = (size.width / 44).coerceIn(12 * sp, 16 * sp)
        val style = letters.copy(fontSize = font.toSp())
        val spots = now.parts.map { Offset((it.x / now.field.aspect * size.width).toFloat(), (it.y * size.height).toFloat()) }
        val first = now.parts.indices.minBy { now.parts[it].mm }
        val marks = feed.frame?.tags?.takeIf { tags }?.let { tagMarks(it, size, words, far = true) }.orEmpty()
        val taken = marks.map { it.covered } + CameraCovers.places.map { it.translate(-at) }
        for ((i, spot) in DepthWords.places(spots, first, font, taken, free).asReversed()) {
            val text = words.measure(CameraDepth.words(now.parts[i].mm) + DepthWords.arrow(spots[i] - spot, font), style, maxLines = 1, softWrap = false)
            val pill = Size(text.size.width + font * 0.9f, font * 1.64f)
            drawRoundRect(if (i == first) nearest else other, spot - Offset(pill.width / 2, pill.height / 2), pill, CornerRadius(pill.height / 2))
            drawText(text, topLeft = spot - Offset(text.size.width / 2f, text.size.height / 2f))
        }
    }
}
private val nearest = hex(0x1C4DFF)
private val other = hex(0x101312).copy(alpha = 0.62f)
private val letters = TextStyle(Color.White, fontWeight = FontWeight.SemiBold).monospacedDigit()

/** Where the distances stand in the picture. Only numbers here, so that tests can check them. */
internal object DepthWords {
    /** Ways to go when a place is taken, in heights of the letters: first all that are near, then further up or down, and only then anywhere. */
    private val beside = ways(0..2, 2) + ways(3..14, 1) + ways(0..14, 9)
    private fun ways(rows: IntRange, sides: Int) = rows.flatMap { row -> (-sides..sides).flatMap { side -> listOf(Offset(side * 1.8f, row * -1.8f), Offset(side * 1.8f, row * 1.8f)) } }.sortedBy { it.getDistance() }

    /** Points to where a number belongs that had to go far from there, or it would seem to be about something else. */
    fun arrow(way: Offset, font: Float): String = when {
        way.getDistance() <= font * 5.2f -> ""
        abs(way.y) >= abs(way.x) -> if (way.y > 0) " ↓" else " ↑"
        else -> if (way.x > 0) " →" else " ←"
    }

    /**
     * Which of the numbers are shown, and where. The `first` one always is, if need be beside its spot. The others are left
     * out where they would lie on something that is `taken`, under the controls or on each other.
     */
    fun places(spots: List<Offset>, first: Int, font: Float, taken: List<Rect>, free: Rect): List<Pair<Int, Offset>> {
        val room = Rect(free.left + font * 2, free.top + font, free.right - font * 2, free.bottom - font)
        fun open(at: Offset, half: Float = font * 1.9f) = at.x >= room.left && at.x <= room.right && at.y >= room.top && at.y <= room.bottom &&
            taken.none { at.x > it.left - half && at.x < it.right + half && at.y > it.top - font * 0.8f && at.y < it.bottom + font * 0.8f }
        val own = spots[first].run { Offset(x.coerceIn(room.left, maxOf(room.left, room.right)), y.coerceIn(room.top, maxOf(room.top, room.bottom))) }
        val way = beside.firstOrNull { open(own + it * font, font * if (arrow(it * font, font).isEmpty()) 1.9f else 2.6f) } ?: Offset.Zero
        val shown = mutableListOf(first to own + way * font)
        for ((i, spot) in spots.withIndex())
            if (i != first && open(spot) && shown.none { (_, at) -> abs(at.x - spot.x) < font * 3.8f && abs(at.y - spot.y) < font * 1.7f }) shown += i to spot
        return shown
    }
}
