package technology.tiny.quack.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** NFC tags: the last one that a duck saw, and whether it answers them. */
class ScannedTests {
    private fun live(scanned: String) = JSON.parse("""{"online": true, "scanned": $scanned}""")!!.read(Live)!!.scanned
    private val known = mapOf("duck:sit" to "Sit down")

    @Test fun saysWhatIsOnTheTag() {
        val one = live("""{"uid": "04A1B2C3", "place": "head", "kind": "robot", "records": [{"type": "text", "value": "duck:sit"}, {"type": "text", "value": "hello"}], "at": 1766530000.5}""")!!
        assertEquals("Sit down, hello", one.words(known))
        assertEquals("duck:sit, hello", one.words())
        assertEquals(1766530000.5, one.at, 0.0)
    }
    @Test fun aTagThatSaysNothingHasANumber() {
        for (kind in listOf("empty", "unreadable")) assertEquals("04A1B2C3", live("""{"uid": "04A1B2C3", "place": "beak", "kind": "$kind", "records": [], "at": 5}""")!!.words(known))
    }
    @Test fun noTagIsNoTrouble() {
        for (nothing in listOf("null", "{}", """{"uid": "04A1B2C3"}""", "7")) assertNull(nothing, live(nothing))
        assertNull("An older dashboard", JSON.parse("""{"online": true}""")!!.read(Live)!!.scanned)
    }

    /** An older dashboard refuses a field that it does not know. */
    @Test fun answeringTagsIsOnlySentWhenItIsKnown() {
        val old = JSON.parse("""{"name": "Quack", "personality": "Calm", "agent_camera": true}""")!!.read(Settings)!!
        assertTrue(old.agentTags == null && Preferences(old).json["agent_tags"].isNull && Preferences(old).json["agent_camera"].bool == true)
        val new = JSON.parse("""{"name": "Quack", "agent_tags": false}""")!!.read(Settings)!!
        assertEquals(false, Preferences(new).json["agent_tags"].bool)
        assertEquals(true, Preferences(new.copy(agentTags = true)).json["agent_tags"].bool)
    }
}
