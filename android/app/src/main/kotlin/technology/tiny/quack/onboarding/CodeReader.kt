package technology.tiny.quack.onboarding

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import com.google.zxing.Binarizer
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Finds a QR code in a picture, on the phone itself. */
object CodeReader {
    private val hints = mapOf(DecodeHintType.TRY_HARDER to true)

    /** Finds the code where light and shadow change across the picture. */
    private fun uneven(source: LuminanceSource): String? = attempt(HybridBinarizer(source))
    /** Finds the code on a pale screen, in even light. */
    private fun even(source: LuminanceSource): String? = attempt(GlobalHistogramBinarizer(source))
    private fun attempt(points: Binarizer): String? = try { QRCodeReader().decode(BinaryBitmap(points), hints).text } catch (_: ReaderException) { null }

    /**
     * One picture of the camera: only its brightness, a byte for each point and `stride` bytes for each row. There is no
     * time for every way to look at each picture, so `turn` counts them, and three in a row see everything.
     */
    fun read(light: ByteArray, stride: Int, width: Int, height: Int, turn: Int): String? {
        val source = PlanarYUVLuminanceSource(light, stride, height, 0, 0, width, height, false)
        return when (turn % 3) { 0 -> uneven(source); 1 -> even(source); else -> uneven(source.invert()) }
    }
    /** A picture that stands still is worth a longer look: smaller, where noise disappears, and light on dark. */
    fun read(points: IntArray, width: Int, height: Int): String? {
        val source = RGBLuminanceSource(width, height, points)
        for (one in listOf(source, source.invert())) (uneven(one) ?: even(one))?.let { return it }
        return null
    }

    /** What the code in a picture of the person's gallery says, or null when none is found. */
    suspend fun read(picture: Uri, context: Context): String? = withContext(Dispatchers.Default) {
        for (most in listOf(1200, 2400, 600)) {
            val bitmap = try { load(picture, context, most) } catch (_: Exception) { return@withContext null }
            val points = IntArray(bitmap.width * bitmap.height).also { bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height) }
            read(points, bitmap.width, bitmap.height)?.let { return@withContext it }
        }
        null
    }
    private fun load(picture: Uri, context: Context, most: Int): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, picture)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val shrink = most.toFloat() / max(info.size.width, info.size.height)
            if (shrink < 1) decoder.setTargetSize((info.size.width * shrink).toInt().coerceAtLeast(1), (info.size.height * shrink).toInt().coerceAtLeast(1))
        }
}

/** Black squares on white, one point each; whoever shows it scales it up sharp. */
object CodeMaker {
    fun points(text: String): Array<BooleanArray> {
        val code = Encoder.encode(text, ErrorCorrectionLevel.M).matrix
        return Array(code.height) { y -> BooleanArray(code.width) { x -> code[x, y].toInt() == 1 } }
    }
    fun image(text: String): Bitmap {
        val points = points(text)
        val colors = IntArray(points.size * points.size) { if (points[it / points.size][it % points.size]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        return Bitmap.createBitmap(colors, points.size, points.size, Bitmap.Config.ARGB_8888)
    }
}
