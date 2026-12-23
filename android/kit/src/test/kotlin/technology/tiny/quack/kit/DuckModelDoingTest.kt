package technology.tiny.quack.kit

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DuckModelDoingTest {
    private fun duck(text: String, name: String = "Pip") = Duck(About("pip", name), Live.read(JSON.parse(text)!!)!!)

    @Test
    fun comboGameAndWalk() {
        val d = duck("""{"online": true, "control": {"combo": {"steps": ["look left", "curious", "chirp"], "at": 1}}, "games": ["solo"], "move": {"applied": [0.2, 0, 0], "requested": [0.2, 0, 0], "limited_by": []}, "sees": [{"label": "person", "box": [0,0,1,1], "score": 1}, {"label": "cup", "box": [0,0,1,1], "score": 1}, {"label": "person", "box": [0,0,1,1], "score": 1}]}""")
        val all = d.doings()
        assertEquals(listOf(Doing.Kind.combo, Doing.Kind.game, Doing.Kind.walk, Doing.Kind.sees), all.map { it.kind })
        assertTrue(all[0].title == "Curious" && all[0].detail == "2 of 3" && abs(all[0].progress!! - 2 / 3.0) < 1e-9)
        assertTrue(all[2].detail == "0.20 m/s" && all[3].title == "Sees cup, person")
    }
    @Test
    fun agentsByName() {
        val d = duck("""{"online": true}""")
        assertEquals(listOf(Doing.Kind.call, Doing.Kind.work), d.doings("Sky, Pip", "Sky · Thinker · Chat").map { it.kind })
        assertTrue(d.doings(working = "Sky · Thinker").isEmpty())
        assertEquals("Thinking", d.doings(working = "Sky · Thinker · Pip · Thinker").first().title)
        // A name that is only part of another one is somebody else.
        assertTrue(d.doings("Pippa").isEmpty())
    }
    @Test
    fun offlineSaysNothingOfItself() {
        assertTrue(duck("""{"online": false, "games": ["solo"], "recording": 4}""").doings().isEmpty())
        assertTrue(duck("""{"online": true}""").doings().isEmpty())
    }
    @Test
    fun recordingAndNeighbours() {
        val all = duck("""{"online": true, "recording": 4.9, "nearby": [{"id": 1, "age": 2, "singing": true}, {"id": 2, "age": 20, "singing": false}]}""").doings()
        assertEquals(listOf("Recording" to "4 s", "A duck is near" to "singing"), all.map { it.title to it.detail })
    }
}
