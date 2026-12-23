package technology.tiny.quack.onboarding

import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import technology.tiny.quack.kit.Dashboard
import technology.tiny.quack.kit.ScannedCode

/** Reading and drawing codes, on pictures as a camera or a gallery gives them. */
class CodeTests {
    private val link = "quack://pair?url=https%3A%2F%2Fduck.example.com&code=Zx81_-abcDEF0123456789abcDEF0123"
    private val code = CodeMaker.points(link)

    /** A picture with the code in its middle: `size` points wide, turned, on a grey wall. Brightness 0…255. */
    private fun picture(width: Int, height: Int, size: Double, degrees: Double = 0.0, dark: Int = 40, light: Int = 215, noise: Int = 0): IntArray {
        val random = Random(7)
        val a = Math.toRadians(degrees)
        val cell = size / code.size
        return IntArray(width * height) { i ->
            val x = i % width - width / 2.0
            val y = i / width - height / 2.0
            val u = ((x * cos(a) + y * sin(a) + size / 2) / cell).let { Math.floor(it).toInt() }
            val v = ((y * cos(a) - x * sin(a) + size / 2) / cell).let { Math.floor(it).toInt() }
            val ink = v in code.indices && u in code.indices && code[v][u]
            val paper = u in -4 until code.size + 4 && v in -4 until code.size + 4
            ((if (ink) dark else if (paper) light else (dark + light) / 2) + if (noise > 0) random.nextInt(-noise, noise) else 0).coerceIn(0, 255)
        }
    }
    private fun rgb(points: IntArray) = IntArray(points.size) { val l = points[it]; (255 shl 24) or (l shl 16) or (l shl 8) or l }
    private fun camera(points: IntArray, width: Int, height: Int, stride: Int): String? {
        // As CameraX hands it over: rows with room at the end, and the last one without.
        val light = ByteArray(stride * (height - 1) + width)
        for (y in 0 until height) for (x in 0 until width) light[y * stride + x] = points[y * width + x].toByte()
        return (0..2).firstNotNullOfOrNull { CodeReader.read(light, stride, width, height, turn = it) }
    }

    @Test fun readsWhatTheCameraSees() {
        for (degrees in listOf(0.0, 12.0, 45.0, 90.0, 180.0, 283.0)) assertEquals("turned by $degrees", link, camera(picture(1280, 960, 300.0, degrees, noise = 25), 1280, 960, 1344))
        assertEquals("small", link, camera(picture(1280, 960, 150.0, 5.0), 1280, 960, 1280))
        assertEquals("a pale screen", link, camera(picture(1280, 960, 400.0, 3.0, dark = 120, light = 170, noise = 8), 1280, 960, 1280))
    }
    @Test fun readsLightCodesOnDark() {
        val night = picture(1280, 960, 320.0, 8.0, dark = 225, light = 20)
        assertEquals(link, camera(night, 1280, 960, 1280))
        assertEquals(link, CodeReader.read(rgb(night), 1280, 960))
    }
    @Test fun readsPicturesOfTheGallery() {
        assertEquals("a screenshot", link, CodeReader.read(rgb(picture(540, 1200, 230.0, dark = 0, light = 255)), 540, 1200))
        assertEquals("the code alone", link, CodeReader.read(rgb(picture(250, 250, 200.0, dark = 0, light = 255)), 250, 250))
        assertNull(CodeReader.read(rgb(picture(600, 400, 0.0001, noise = 60)), 600, 400))
    }

    @Test fun anAddressAndACodeMakeTheSameLink() {
        val scanned = ScannedCode(link)
        for (address in listOf("https://duck.example.com", "https://duck.example.com/", "duck.example.com", " duck.example.com/settings ")) {
            assertEquals(address, scanned, ScannedCode(pairingText(address, "Zx81_-abcDEF0123456789abcDEF0123")))
        }
        assertEquals("the end of the link was copied", scanned, ScannedCode(pairingText("duck.example.com", " code=Zx81_-abcDEF0123456789abcDEF0123 ")))
    }
    @Test fun anotherPortIsAnotherDashboard() {
        fun link(address: String) = (ScannedCode(pairingText(address, "abc")) as ScannedCode.Link).link
        val old = Dashboard(link("192.168.1.5:8098").url, "")
        assertTrue(old.isAt(link("http://192.168.1.5:8098/settings")))
        assertFalse(old.isAt(link("192.168.1.5:8099")))
        assertEquals("192.168.1.5:8098", old.place)
        assertEquals("duck.example.com", Dashboard(link("duck.example.com").url, "").place)
    }
    @Test fun aTypedAddressKeepsTheRulesOfALink() {
        // At home without encryption, elsewhere never.
        val home = ScannedCode(pairingText("192.168.1.5:8098", "abc")) as ScannedCode.Link
        assertEquals("http://192.168.1.5:8098/", home.link.url.toString())
        assertTrue(ScannedCode(pairingText("http://duck.example.com", "abc")) is ScannedCode.Open)
        assertEquals("https://duck.example.com:8443/", (ScannedCode(pairingText("duck.example.com:8443", "a b+c&d")) as ScannedCode.Link).link.url.toString())
        assertEquals("a b+c&d", (ScannedCode(pairingText("duck.example.com:8443", "a b+c&d")) as ScannedCode.Link).link.code)
    }
}
