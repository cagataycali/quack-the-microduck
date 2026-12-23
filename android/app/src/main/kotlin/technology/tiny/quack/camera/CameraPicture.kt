package technology.tiny.quack.camera

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import technology.tiny.quack.kit.VideoImage

/**
 * Draws a decoded picture. It is read only while drawing, so a new one costs no layout and builds nothing around it again.
 * `old` is 0 for a live picture and 1 for an old one, which is grey and dark: it must never pass for a live one.
 * `soft` fills its room and is stretched: for the tiny picture around the real one.
 */
@Composable
fun CameraPicture(modifier: Modifier = Modifier, soft: Boolean = false, old: () -> Float = { 0f }, image: () -> VideoImage?) {
    Spacer(
        modifier.clipToBounds().graphicsLayer().drawBehind {
            val picture = image() as? PhonePicture ?: return@drawBehind
            val age = old()
            val scale = if (soft) max(size.width / picture.width, size.height / picture.height) else 0f
            val wide = if (soft) picture.width * scale else size.width
            val high = if (soft) picture.height * scale else size.height
            drawImage(
                picture.image, dstOffset = IntOffset(((size.width - wide) / 2).roundToInt(), ((size.height - high) / 2).roundToInt()),
                dstSize = IntSize(wide.roundToInt(), high.roundToInt()), filterQuality = FilterQuality.Low,
                colorFilter = if (age > 0) ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(1 - 0.85f * age) }) else null,
            )
            if (soft || age > 0) drawRect(Color.Black.copy(alpha = max(if (soft) 0.45f else 0f, 0.45f * age)))
        },
    )
}

/** Room that controls take at the edges of a picture, in pixels. */
data class CameraRoom(val left: Float = 0f, val top: Float = 0f, val right: Float = 0f, val bottom: Float = 0f)

/** Where a picture goes in a view. It fills the view when that hides little of it; otherwise all of it stays visible. */
object CameraPlace {
    fun rect(aspect: Float, size: Size, room: CameraRoom = CameraRoom()): Rect {
        if (aspect <= 0 || size.width <= 0 || size.height <= 0) return Rect(0f, 0f, size.width, size.height)
        val shape = size.width / size.height
        if (1 - min(shape / aspect, aspect / shape) < 0.27f) {
            val high = max(size.width / aspect, size.height)
            return around(size.width / 2, size.height / 2, high * aspect, high)
        }
        val wide = max(1f, size.width - room.left - room.right)
        val tall = max(1f, size.height - room.top - room.bottom)
        val high = min(wide / aspect, tall)
        return around(room.left + wide / 2, room.top + tall / 2, high * aspect, high)
    }
    private fun around(x: Float, y: Float, wide: Float, high: Float) = Rect(x - wide / 2, y - high / 2, x + wide / 2, y + high / 2)
}
