package technology.tiny.quack.kit

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The words on the watch face and the tile. */
class WristFaceTests {
    private val now = Instant.parse("2026-12-22T09:41:00Z")
    private fun face(ago: Long = 10, change: (Glance.Bird) -> Glance.Bird = { it }) = WristFace(change(WristFace.sample.bird!!), now.minusSeconds(ago), now = now)

    @Test fun aDuckThatIsWell() {
        val face = face()
        assertEquals("Duck 86% Ready", face.line)
        assertEquals("Duck 86%", face.short)
        assertEquals("Duck, Ready, battery 86 percent", face.spoken)
        assertEquals("Wave", face { it.copy(doing = "Wave") }.mood)
        assertTrue(face { it.copy(warn = true) }.needsHelp)
    }
    @Test fun anOldNumberIsNeverShownAsNew() {
        val face = face(ago = 4 * 3600)
        assertTrue(face.dim)
        assertNull(face.battery)
        assertEquals("Duck not seen", face.short)
        assertEquals("Duck, Seen 4 hr. ago", face.spoken)
        assertFalse(face(ago = 4 * 3600) { it.copy(warn = true) }.needsHelp)
        assertEquals("Not seen yet", WristFace(face.bird, null, now = now).mood)
    }
    @Test fun aDuckThatIsAwayOrMissing() {
        val away = face { it.copy(online = false, mood = "Offline", doing = "Wave") }
        assertEquals("Duck offline", away.line)
        assertEquals("Duck, Offline", away.spoken)
        assertEquals("No ducks yet", WristFace(null, now, now = now).line)
        assertEquals("Open Quack on your phone", WristFace(null, null, paired = false, now = now).spoken)
    }
}
