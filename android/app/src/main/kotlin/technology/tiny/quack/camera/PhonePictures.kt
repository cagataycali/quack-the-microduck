package technology.tiny.quack.camera

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import technology.tiny.quack.kit.VideoDecoder
import technology.tiny.quack.kit.VideoImage

/**
 * A camera picture in memory that serves a later picture once nobody shows it any more. Fifteen new bitmaps a second would
 * keep the phone busy with cleaning up, and driving would stutter.
 *
 * What draws `feed.frame` while composing or drawing needs nothing more. Whoever uses a picture for longer, or on another
 * thread, takes it with [keep] on the main thread and gives it back with [done].
 */
class PhonePicture internal constructor(internal val bitmap: Bitmap, private val pool: PicturePool?) : VideoImage {
    override val width = bitmap.width
    override val height = bitmap.height
    val image: ImageBitmap = bitmap.asImageBitmap()
    private var users = 1

    /** False when it is too late: the picture is a newer one by now. */
    fun keep(): Boolean = synchronized(this) { if (users == 0) false else { users += 1; true } }
    fun done() {
        val last = synchronized(this) { if (users == 0) false else { users -= 1; users == 0 } }
        if (last) pool?.rest(bitmap)
    }
    /** The feed lets go of it. */
    override fun replaced() = done()
}

/** Bitmaps between two pictures. */
internal class PicturePool(private val most: Int = 6) {
    private val resting = ArrayDeque<Bitmap>()
    /** One that a picture of this size fits into, or null. */
    fun take(width: Int, height: Int): Bitmap? = synchronized(resting) {
        // The newest ones may still be on their way to the screen.
        if (resting.size <= 2) return null
        val i = resting.indexOfFirst { it.allocationByteCount >= width * height * 4 }
        if (i in 0..resting.size - 3) resting.removeAt(i) else null
    }
    fun rest(bitmap: Bitmap) = synchronized(resting) { resting += bitmap; if (resting.size > most) resting.removeFirst() }
}

/** Decodes JPEG with Android's own means, away from the main thread. The app names it at launch: `VideoDecoder.phone = PhoneDecoder`. */
object PhoneDecoder : VideoDecoder {
    private val pictures = PicturePool()
    private val glows = PicturePool()

    override fun decode(jpeg: ByteArray, largest: Int?): VideoImage? {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, size)
        val most = maxOf(size.outWidth, size.outHeight)
        if (most <= 0) return null
        if (largest != null && largest < most) return smaller(jpeg, most, largest)
        val used = pictures.take(size.outWidth, size.outHeight)
        val made = try { read(jpeg, used) } catch (_: IllegalArgumentException) { read(jpeg, null) }
        return made?.let { PhonePicture(it, pictures) }
    }
    private fun read(jpeg: ByteArray, into: Bitmap?): Bitmap? =
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, BitmapFactory.Options().apply { inMutable = true; inBitmap = into })
    private fun smaller(jpeg: ByteArray, most: Int, largest: Int): VideoImage? {
        val rough = Integer.highestOneBit(most / largest)
        val options = BitmapFactory.Options().apply { inSampleSize = rough; inScaled = true; inDensity = most / rough; inTargetDensity = largest }
        return BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, options)?.let { PhonePicture(it, null) }
    }

    override fun soften(image: VideoImage): VideoImage? {
        val from = (image as? PhonePicture)?.bitmap ?: return null
        val glow = glows.take(GLOW, GLOW) ?: Bitmap.createBitmap(GLOW, GLOW, Bitmap.Config.ARGB_8888)
        val tiny = Bitmap.createBitmap(averages(from), CELLS, CELLS, Bitmap.Config.ARGB_8888)
        Canvas(glow).drawBitmap(tiny, null, Rect(0, 0, GLOW, GLOW), Paint(Paint.FILTER_BITMAP_FLAG))
        return PhonePicture(glow, glows)
    }
    /** The mean colour of each part of the picture, from some of its rows: shrinking it in one step would flicker. */
    private fun averages(from: Bitmap): IntArray {
        val sums = IntArray(CELLS * CELLS * 3)
        val row = IntArray(from.width)
        for (y in 0 until CELLS * SAMPLES) {
            from.getPixels(row, 0, from.width, 0, (2 * y + 1) * from.height / (2 * CELLS * SAMPLES), from.width, 1)
            for (x in 0 until CELLS * SAMPLES) {
                val c = row[(2 * x + 1) * from.width / (2 * CELLS * SAMPLES)]
                val at = (y / SAMPLES * CELLS + x / SAMPLES) * 3
                sums[at] += c shr 16 and 255; sums[at + 1] += c shr 8 and 255; sums[at + 2] += c and 255
            }
        }
        val n = SAMPLES * SAMPLES
        return IntArray(CELLS * CELLS) { i -> (255 shl 24) or (sums[i * 3] / n shl 16) or (sums[i * 3 + 1] / n shl 8) or (sums[i * 3 + 2] / n) }
    }
    private const val GLOW = 64
    private const val CELLS = 8
    private const val SAMPLES = 6
}
