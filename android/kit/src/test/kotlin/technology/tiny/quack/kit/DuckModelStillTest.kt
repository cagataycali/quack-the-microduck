package technology.tiny.quack.kit

import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DuckModelStillTest {
    @Test
    fun namesStayInTheFolder() {
        assertEquals("duck-2.sky.png", Still("duck-2", Shell.sky, false).name)
        assertEquals("___x_y.cream.away.png", Still("../x/y", Shell.cream, true).name)
    }
    @Test
    fun findsOnlyItsOwn() {
        val folder = Files.createTempDirectory("stills").toFile()
        try {
            for (name in listOf("duck.sky.png", "duck-2.sky.png")) folder.resolve(name).writeBytes(ByteArray(0))
            assertEquals(listOf("duck.sky.png"), Still.files("duck", folder).map { it.name })
            assertTrue(Still.files("pip", folder).isEmpty())
            Still.folder = folder
            assertEquals("duck-2.sky.png", Still.saved("duck-2")?.name)
            Still.forget("duck-2")
            assertNull(Still.saved("duck-2"))
            assertEquals("duck.sky.png", Still.saved("duck")?.name)
            Still.forget()
            assertNull(Still.saved("duck"))
        } finally {
            Still.folder = null
            folder.deleteRecursively()
        }
    }
}
