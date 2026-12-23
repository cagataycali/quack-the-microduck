package technology.tiny.quack.kit

import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the demo remembers of its ducks: runs of the last days, and the ones made while it is open. */
class DemoRunTests {
    /** The past is acted out by the ducks themselves, so every kind of run has to come out of it whole. */
    @Test fun thePastIsThere() = DemoPerson.opens { me ->
        val list = me.api.runs()
        assertEquals(list.runs.joinToString("\n") { "${it.title}: ${it.status}" }, 10, list.count)
        assertEquals(setOf("manual", "chat", "voice", "thinker", "telegram", "guest"), list.runs.map { it.source }.toSet())
        assertEquals(setOf("biscuit", "puddle", "plum"), list.runs.map { it.duck }.toSet())
        assertEquals(list.runs.map { it.ts }.sortedDescending(), list.runs.map { it.ts })
        for (run in list.runs) {
            assertTrue("${run.title} took ${run.seconds} s", run.seconds > 1 && run.frames > 10)
            assertEquals("${run.title} has ${run.images} pictures", run.mode == "robot", run.images > 0)
            val whole = me.api.detail(run.id)
            assertTrue(run.title, whole.samples.size == run.frames && whole.steps.isNotEmpty() && whole.charts.isNotEmpty())
            if (run.source in listOf("manual", "guest")) continue
            assertTrue(run.title, run.reply.isNotEmpty() && run.model.isNotEmpty())
            whole.steps[0].let { assertTrue("${run.title}: ${it.result}", it.thought.length > 10 && it.ok == true) }
        }
        assertEquals(1, list.runs.count { it.status == "stopped" })
    }
    @Test fun aRunHasItsPictures() = DemoPerson.opens { me ->
        val run = me.api.runs(duck = "biscuit").runs.first()
        val whole = me.api.detail(run.id)
        assertEquals(0xD8.toByte(), me.api.picture(run.id, whole.samples.last().image!!)[1])
        assertTrue(whole.samples.any { it.sees.isNotEmpty() })
    }
    /** A file that a computer can open. */
    @Test fun runsCanBeTakenAway() = DemoPerson.opens { me ->
        val run = me.api.runs().runs.first()
        // Reading a file to its end also checks its sums.
        val files = ZipInputStream(ByteArrayInputStream(me.api.data("/api/runs/export", mapOf("id" to run.id)))).use { zip -> generateSequence { zip.nextEntry }.associate { it.name.substringAfterLast('/') to zip.readBytes().decodeToString() } }
        assertEquals(setOf("run.json", "frames.jsonl", "events.jsonl"), files.keys)
        assertEquals(run.frames, files.getValue("frames.jsonl").trimEnd().lines().onEach { checkNotNull(JSON.parse(it)) }.size)
    }
    @Test fun nothingHappenedYetInAFreshDemo() = DemoPerson.opens("fresh") { me -> assertEquals(0, me.api.runs().count) }
}
