package technology.tiny.quack.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What the app shows and does outside its own screens. */
class OutsideTests {
    private fun activity(kind: DuckActivity.Kind, state: DuckActivity.State) = DuckActivity(kind, "pip", "Pip", state)

    @Test fun theNotificationSaysWhatRuns() {
        assertEquals("Voice call · 86%", activity(DuckActivity.Kind.call, DuckActivity.State("Hello", 86)).about)
        assertEquals("Speaking", activity(DuckActivity.Kind.live, DuckActivity.State("Hello", speaking = true)).about)
        assertEquals("2/3", activity(DuckActivity.Kind.errand, DuckActivity.State("look down", step = 1, steps = 3)).short)
        // The dashboard may already count past the last step.
        assertEquals("3/3", activity(DuckActivity.Kind.errand, DuckActivity.State("look down", step = 3, steps = 3)).short)
        assertEquals("", activity(DuckActivity.Kind.errand, DuckActivity.State("sit", steps = 1)).short)
        assertEquals("Ended at step 1 of 3: walk forward 2.", activity(DuckActivity.Kind.errand, DuckActivity.State("Walk forward 2", step = 0, steps = 3)).over)
        assertEquals("Finished: go to door.", activity(DuckActivity.Kind.errand, DuckActivity.State("Go to door", step = 0, steps = 1)).over)
        assertEquals(DuckActivity.Kind.game, DuckActivity.Kind.named("game"))
        assertNull(DuckActivity.Kind.named(null))
    }
    @Test fun aLongAnswerShowsItsEnd() {
        assertEquals("short", DuckActivity.cut("short"))
        val long = "word ".repeat(100) + "end"
        assertEquals(180, DuckActivity.cut(long).length)
        assertEquals(true, DuckActivity.cut(long).run { startsWith("…") && endsWith("end") })
    }
    @Test fun wordsArriveOnceASecondAndTheLastOneCounts() {
        var now = 0.0
        val seldom = Seldom("a") { now }
        assertNull(seldom.want("b"))
        assertEquals(1.0, seldom.later!!, 0.001)
        now = 0.4; assertNull(seldom.want("c"))
        now = 1.0; assertEquals("c", seldom.due())
        assertNull(seldom.later)
        now = 1.5; assertNull(seldom.want("d")); assertNull(seldom.want("c"))
        // Back to what is shown: nothing waits any more.
        assertNull(seldom.later)
        now = 9.0; assertEquals("e", seldom.want("e"))
    }
}
