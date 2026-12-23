package technology.tiny.quack.system

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.time.Instant
import technology.tiny.quack.QuackApp

/** The last camera picture of each duck, in the app's own folder, for the answer to "What do you see?" and for the camera widget. */
object Album {
    private val folder: File get() = QuackApp.shared.filesDir.resolve("album")
    // An id comes from the dashboard; only plain characters may end up in a path.
    private fun file(duck: String): File = folder.resolve(duck.filter { it.isLetterOrDigit() || it == '-' } + ".jpg")

    fun save(duck: String, picture: ByteArray) {
        val file = file(duck)
        runCatching { folder.mkdirs(); val half = File(file.path + ".new"); half.writeBytes(picture); half.renameTo(file) }
    }
    fun date(of: String): Instant? = file(of).lastModified().takeIf { it > 0 }?.let(Instant::ofEpochMilli)
    /** Read small: Android refuses a widget whose pictures are larger than the screen. */
    fun image(of: String, side: Int = 800): Bitmap? {
        val path = file(of).path
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, size)
        if (size.outWidth <= 0) return null
        var step = 1
        while (maxOf(size.outWidth, size.outHeight) / (step * 2) >= side) step *= 2
        return BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = step })
    }
    /** The same for a widget that is drawn again and again. */
    fun kept(of: String): Bitmap? {
        val date = date(of) ?: return null
        last?.takeIf { it.first == of && it.second == date }?.let { return it.third }
        return image(of)?.also { last = Triple(of, date, it) }
    }
    @Volatile private var last: Triple<String, Instant, Bitmap>? = null
    fun clear() { last = null; folder.deleteRecursively() }
}
