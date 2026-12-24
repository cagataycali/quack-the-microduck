package technology.tiny.quack.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FoundTests {
    private fun box(label: String, x: Double = 0.2, wide: Double = 0.2) = Seen(label, listOf(x, 0.2, x + wide, 0.4))
    private val cat = Seen("cat", listOf(0.1, 0.1, 0.2, 0.2), 0.8)

    @Test fun readsWhatTheDashboardSends() {
        val live = JSON.parse("""{"away": true, "sees": [{"label": "cat", "box": [0.1, 0.1, 0.2, 0.2], "score": 0.8}],
            "found": {"words": ["sock"], "state": "ok", "boxes": [{"label": "sock", "box": [0.2, 0.2, 0.4, 0.4]}], "age_ms": 700, "moved": false}}""")!!.read(Live)!!
        assertTrue(live.away && live.sees == listOf(cat))
        assertEquals(Found(listOf("sock"), Found.State.ok, listOf(box("sock"))), live.found)
        val old = json("online" to true).read(Live)!!
        assertTrue(!old.away && old.found == null)
    }
    @Test fun drawsItsBoxesAsLongAsItAnswers() {
        fun shown(found: Found?) = Live(sees = listOf(cat), found = found).shownBoxes
        assertEquals(listOf(cat), shown(null))
        assertEquals(listOf(cat), shown(Found(state = Found.State.unavailable, boxes = listOf(box("sock")))))
        assertEquals(listOf(box("sock")), shown(Found(boxes = listOf(box("sock")))))
        assertEquals(emptyList<Seen>(), shown(Found(boxes = listOf(box("sock")), moved = true)))
        assertEquals(emptyList<Seen>(), shown(Found(state = Found.State.looking)))
    }
    @Test fun saysWhatItFound() {
        fun words(vararg labels: String, asked: Boolean = true, state: Found.State = Found.State.ok, moved: Boolean = false) = Found(if (asked) listOf("sock") else emptyList(), state, labels.map(::box), moved).finding
        assertEquals("No answer. These are the usual boxes.", words("sock", state = Found.State.unavailable))
        assertEquals("Looking…", words("sock", state = Found.State.looking, moved = true))
        assertEquals("Looking again…", words("sock", moved = true))
        assertEquals("Not in the picture", words())
        assertEquals("Nothing it knows", words(asked = false))
        assertEquals("2 × sock, cat", words("sock", "cat", "sock"))
    }
    @Test fun wordsAreBetweenCommas() {
        assertEquals(listOf("sock", "red ball"), Found.words(" sock, red ball ,, "))
        assertEquals(emptyList<String>(), Found.words("  "))
    }
    /** `calm` must not change with every look, or whole screens would be drawn again. */
    @Test fun aCalmDuckKeepsOnlyTheWords() {
        val calm = Live(found = Found(listOf("sock"), Found.State.looking, listOf(box("sock")), true)).calmed
        assertEquals(Found(listOf("sock")), calm.found)
        assertNull(Live().calmed.found)
    }

    @Test fun aBoxGlidesToItsNewPlace() {
        val first = Followed.follow(emptyList(), listOf(box("sock"), box("sock", 0.7)), 10.0)
        val next = Followed.follow(first, listOf(box("sock", 0.72), box("sock", 0.22), box("cat", 0.21)), 10.1)
        assertEquals(listOf(first[1].key, first[0].key), next.take(2).map { it.key })
        assertTrue(next.size == 3 && next[2].key !in first.map { it.key } && next.none { it.late })
    }
    @Test fun aMissedBoxStaysAMoment() {
        val first = Followed.follow(emptyList(), listOf(box("sock")), 10.0)
        val missed = Followed.follow(first, emptyList(), 10.5)
        assertEquals(listOf(first[0].key to true), missed.map { it.key to it.late })
        assertEquals(emptyList<Followed>(), Followed.follow(missed, emptyList(), 11.3))
        // Something else stands there now.
        assertEquals(listOf("shoe"), Followed.follow(first, listOf(box("shoe")), 10.5).map { it.seen.label })
        assertEquals(listOf("shoe", "sock"), Followed.follow(first, listOf(box("shoe", 0.8)), 10.5).map { it.seen.label })
    }
}
