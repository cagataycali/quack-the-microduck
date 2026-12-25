package technology.tiny.quack.kit

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The dashboard with a simulated duck that scripts/kit.sh started, with the key it made for this run. */
fun localDashboard() = Dashboard(testDashboard().toHttpUrl(), System.getenv("QUACK_TEST_KEY").orEmpty())

/**
 * Every live test shares one duck and begins with this: its motion is on, and the duck does nothing any more. The
 * dashboard may be ahead of the state that arrived here, and refuses; then it is asked again.
 */
suspend fun Flock.rested(id: String) {
    show(id)
    halt()
    nextState()
    until("the duck rests", 30.0, { duck(id)?.live?.control }) { duck(id)?.live?.control?.run { epoch >= 0 && !driving && effect == null && combo == null } == true }
    val limit = Clock.now() + 30
    while (true) {
        // A real duck is switched on by a person, never by a command.
        try { if (duck(id)?.canEnable == true) enable(ids = listOf(id)); return Remote.takeControls(id, this) } catch (e: QuackError.Refused) { if (!e.words.startsWith("Wait ") && !e.words.startsWith("Controls changed") || Clock.now() > limit) throw e }
        delay(100)
    }
}

/**
 * Against a real local dashboard with a simulated duck. The demo flock takes the same tests in a class of its own that names
 * another [api], to keep it honest. It never stands in for the real one.
 */
open class LiveTests {
    open fun api(): API = API(localDashboard())

    private suspend fun CoroutineScope.connected(body: suspend (Flock) -> Unit) {
        val flock = Flock(api(), this)
        flock.start()
        until("the link is open", now = { flock.connection }) { flock.connection == Flock.Connection.open && flock.about.isNotEmpty() }
        try { flock.rested(flock.about[0].id); body(flock) } finally { flock.stop() }
    }
    @Test fun controls() = alone {
        connected { flock ->
            val id = flock.about[0].id
            flock.watch("test", Sense.map)
            assertTrue("30" in flock.send("head", mapOf("yaw" to 30, "pitch" to 0, "roll" to 0, "neck" to 0)))
            val drive = Drive(flock)
            drive.set(Drive.Input(x = 1.0), "test")
            until("the duck drives", now = { "trouble: ${drive.trouble}, active: ${drive.active}, control: ${flock.duck(id)?.live?.control}" }) { flock.duck(id)!!.live.control.driving }
            assertTrue(drive.active)
            drive.set(Drive.Input.zero, "test")
            assertTrue(!drive.active)
            until("the duck no longer drives", now = { flock.duck(id)?.live?.control }) { !flock.duck(id)!!.live.control.driving }
            until("the map arrives", now = { "connection: ${flock.connection}, maps of ${flock.grids.keys}" }) { flock.grids[id] != null }
            assertTrue(failure { flock.send("move", mapOf("name" to "nonexistent")) } is QuackError)
            val before = flock.duck(id)!!.live.control.epoch
            assertTrue("stopped" in flock.halt())
            until("the Stop shows", now = { flock.duck(id)?.live?.control }) { flock.duck(id)!!.live.control.let { it.epoch > before && !it.paused } }
        }
    }
    @Test fun siriLikeCommand() = alone {
        connected { flock ->
            Remote.shared = flock
            try {
                assertEquals("Look left, chirp", Remote.perform(listOf("look left", "chirp")))
                assertTrue("stopped" in Remote.stop())
            } finally { Remote.shared = null }
        }
    }
    @Test fun everyReadEndpoint() = alone {
        val api = api()
        val duck = api.duckRecords()[0].id
        api.settings(); api.agents(); api.history(); api.log()
        api.runs(); api.searchMoves(); api.friends(); api.recordings(duck)
        api.links(duck); api.gallery()
        assertTrue(Glance.load(api).birds.isNotEmpty())
        assertEquals(duck, api.state(duck).id)
    }
}
