package technology.tiny.quack.system

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import technology.tiny.quack.kit.Catalog
import technology.tiny.quack.kit.Shell
import technology.tiny.quack.kit.Still
import technology.tiny.quack.look.DuckPixels

/** A duck's picture for the places where Android draws and the app cannot: small, and never read twice. */
object Portrait {
    private class Kept(val file: String, val square: Bitmap, val whole: Bitmap)
    private val squares = ConcurrentHashMap<String, Kept>()

    /** What is at hand now: the 3D picture once [load] has read it, else the duck of the app's icon in its own colour. */
    fun square(duck: String): Bitmap = squares[duck]?.square ?: drawn(color(duck))
    /** The whole duck for a widget. The same picture each time, so that a widget with several sizes sends it once. */
    fun whole(duck: String?, color: Shell): Bitmap = duck?.let { squares[it]?.whole } ?: busts.getOrPut(color) { DuckPixels.bust.bitmap(12, color) }
    private val busts = ConcurrentHashMap<Shell, Bitmap>()
    private val drawings = ConcurrentHashMap<Shell, Bitmap>()
    private fun drawn(shell: Shell) = drawings.getOrPut(shell) { squared(DuckPixels.bust.bitmap(8, shell), top = false) }
    private fun color(duck: String): Shell = Catalog.saved().ducks.firstOrNull { it.id == duck }?.color ?: Shell.cream

    /** Reads the picture the app drew. True when there is a new one. */
    suspend fun load(duck: String): Boolean = withContext(Dispatchers.IO) {
        val file = Still.saved(duck) ?: return@withContext squares.remove(duck) != null
        if (squares[duck]?.file == file.path) return@withContext false
        val read = BitmapFactory.decodeFile(file.path) ?: return@withContext false
        // A widget may carry only so many pixels, and a flock can be large.
        val scale = minOf(1f, TALL / read.height)
        val whole = if (scale < 1) Bitmap.createScaledBitmap(read, (read.width * scale).toInt().coerceAtLeast(1), TALL.toInt(), true) else read
        squares[duck] = Kept(file.path, squared(read, top = true), whole)
        true
    }
    private const val SIDE = 192
    private const val TALL = 400f
    /** The whole duck in the middle, or as much of its upper half as fits. */
    private fun squared(from: Bitmap, top: Boolean): Bitmap {
        val picture = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)
        val paint = Paint(if (top) Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG else 0)
        val scale = SIDE.toFloat() / if (top) minOf(from.width, from.height) else maxOf(from.width, from.height)
        val width = (from.width * scale).toInt()
        val height = (from.height * scale).toInt()
        val x = (SIDE - width) / 2
        val y = if (top) 0 else (SIDE - height) / 2
        Canvas(picture).drawBitmap(from, null, Rect(x, y, x + width, y + height), paint)
        return picture
    }
}
