package technology.tiny.quack.camera

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import technology.tiny.quack.kit.QuackError

/** What only a real Android can show: JPEG in reused memory, and a clip that other apps can play. */
class PictureTests {
    private fun jpeg(color: Int, wide: Int = 640, high: Int = 480): ByteArray {
        val picture = Bitmap.createBitmap(wide, high, Bitmap.Config.ARGB_8888)
        Canvas(picture).drawColor(color)
        return ByteArrayOutputStream().also { picture.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
    }
    private fun near(a: Int, b: Int) = abs(Color.red(a) - Color.red(b)) < 14 && abs(Color.green(a) - Color.green(b)) < 14 && abs(Color.blue(a) - Color.blue(b)) < 14

    @Test fun picturesReuseMemoryAndNeverOneThatIsStillUsed() {
        val kept = PhoneDecoder.decode(jpeg(Color.RED), null) as PhonePicture
        assertTrue(kept.keep()); kept.replaced()
        val seen = HashSet<Int>()
        repeat(60) { i ->
            val next = PhoneDecoder.decode(jpeg(if (i % 2 == 0) Color.BLUE else Color.GREEN), null) as PhonePicture
            assertFalse("Not the memory of a picture somebody still uses", next.bitmap === kept.bitmap)
            assertTrue(near(next.bitmap.getPixel(300, 200), if (i % 2 == 0) Color.BLUE else Color.GREEN))
            seen += System.identityHashCode(next.bitmap)
            next.replaced()
        }
        assertTrue("60 pictures, and only ${seen.size} pieces of memory", seen.size <= 6)
        assertTrue("The kept one still shows what it did", near(kept.bitmap.getPixel(300, 200), Color.RED))
        kept.done()
        assertFalse("After the last user it cannot be taken again", kept.keep())
    }
    @Test fun anotherSizeGetsMemoryThatFits() {
        repeat(5) { (PhoneDecoder.decode(jpeg(Color.RED, 320, 240), null) as PhonePicture).replaced() }
        val large = PhoneDecoder.decode(jpeg(Color.BLUE, 1280, 720), null)!!
        assertEquals(1280, large.width); assertEquals(720, large.height)
        val small = PhoneDecoder.decode(jpeg(Color.BLUE, 1280, 720), 200)!!
        assertTrue("${small.width}", abs(small.width - 200) <= 2)
    }
    @Test fun whatIsNoPictureIsNull() { assertNull(PhoneDecoder.decode("no picture".toByteArray(), null)); assertNull(PhoneDecoder.decode(ByteArray(0), null)) }
    @Test fun theGlowHasThePicturesColours() {
        val glow = PhoneDecoder.soften(PhoneDecoder.decode(jpeg(Color.rgb(200, 120, 40)), null)!!) as PhonePicture
        assertTrue(near(glow.bitmap.getPixel(32, 32), Color.rgb(200, 120, 40)))
    }

    private fun clip(pictures: List<ByteArray>, check: (File) -> Unit) {
        val file = File.createTempFile("clip", ".mp4", InstrumentationRegistry.getInstrumentation().targetContext.cacheDir)
        val writer = ClipWriter(file)
        try {
            for (one in pictures) { writer.add((PhoneDecoder.decode(one, null) as PhonePicture).bitmap); Thread.sleep(50) }
            writer.finish(); writer.close(); check(file)
        } finally { writer.close(); file.delete() }
    }
    @Test fun aClipCanBePlayed() = clip(List(20) { jpeg(if (it < 10) Color.RED else Color.BLUE) }) { file ->
        val reader = MediaExtractor().apply { setDataSource(file.path); selectTrack(0) }
        val format = reader.getTrackFormat(0)
        assertEquals("video/avc", format.getString(MediaFormat.KEY_MIME))
        assertEquals(640, format.getInteger(MediaFormat.KEY_WIDTH)); assertEquals(480, format.getInteger(MediaFormat.KEY_HEIGHT))
        var count = 0; var last = -1L
        while (reader.sampleTime >= 0) { assertTrue("Each later than the one before", reader.sampleTime > last); last = reader.sampleTime; count += 1; reader.advance() }
        reader.release()
        assertTrue("$count pictures", count in 18..20)
        assertTrue("As long as it took: $last", last in 800_000..3_000_000)
        val look = MediaMetadataRetriever().apply { setDataSource(file.path) }
        assertTrue(near(look.getFrameAtTime(0)!!.getPixel(300, 200), Color.RED))
        assertNotNull(look.getFrameAtTime(last))
        look.release()
    }
    @Test fun aCameraThatChangesItsSizeDoesNotBreakTheClip() = clip(List(6) { jpeg(Color.RED) } + List(6) { jpeg(Color.RED, 320, 240) } + List(6) { jpeg(Color.RED) }) { file ->
        val reader = MediaExtractor().apply { setDataSource(file.path); selectTrack(0) }
        var count = 0; while (reader.sampleTime >= 0) { count += 1; reader.advance() }
        reader.release(); assertTrue("$count", count in 10..12)
    }
    @Test fun anEmptyClipSaysSo() {
        val writer = ClipWriter(File.createTempFile("clip", ".mp4", InstrumentationRegistry.getInstrumentation().targetContext.cacheDir))
        val why = runCatching { writer.finish() }.exceptionOrNull(); writer.close()
        assertEquals("The clip could not be saved.", (why as? QuackError)?.message)
    }
}
