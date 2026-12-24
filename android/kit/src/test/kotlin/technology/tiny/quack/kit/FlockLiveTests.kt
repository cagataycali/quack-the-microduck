package technology.tiny.quack.kit

import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Everything the Flock tab reads and sends, against the real dashboard. The preview that scripts/kit.sh starts has one
 * duck for everybody and refuses to add more, so each test here runs a deployed one of its own. See [OwnDashboard].
 */
class FlockLiveTests {
    private suspend fun CoroutineScope.linked(api: API, body: suspend (Flock) -> Unit) {
        val flock = Flock(api, this)
        flock.start()
        try {
            until("the link is open", 20.0, { flock.connection }) { flock.connection == Flock.Connection.open && flock.about.isNotEmpty() }
            body(flock)
        } finally { flock.stop() }
    }
    /** Everybody rests and may move. Each one's rest begins with a Stop for all, so the first ones take their controls again. */
    private suspend fun Flock.rested(ids: List<String>) {
        for (id in ids) rested(id)
        for (id in ids.dropLast(1)) again { Remote.takeControls(id, this); "" }
    }
    /**
     * A state may say "ready" a moment before the dashboard is done with the action before. Then it answers "Wait …", and a
     * person taps again. Returns every answer on the way.
     */
    private suspend fun Flock.again(tap: suspend () -> String): String {
        val limit = Clock.now() + 30
        var said = ""
        while (true) {
            try { return said + tap() } catch (e: QuackError.Refused) {
                if ("Wait " !in e.words && "Controls changed" !in e.words || Clock.now() > limit) throw e
                said += e.words + " "
            }
            nextState()
        }
    }
    /** One of several may have taken the command while another said "Wait …". `to` keeps it from getting the same one twice. */
    private suspend fun Flock.tell(action: String, params: Map<String, Any?>, ids: List<String>? = null, to: (Duck) -> Boolean): String = again {
        until("somebody can take \"$action\"", 30.0, { ducks.map { "${it.name} ${it.seat} ${it.control}" } }) { ducks.any { (ids == null || it.id in ids) && to(it) } }
        send(action, params, ids, to)
    }

    @Test
    fun aPhoneRunsTheFlock() = alone {
        OwnDashboard.open { place ->
            val phone = place.pair("Test phone")
            assertEquals("Test phone" to "Sky", phone.name to phone.dashboard)
            val api = API(phone)

            // Ducks: add, change, refuse, remove.
            var book = api.duckBook()
            assertEquals(listOf("Sky"), book.ducks.map { it.name })
            assertFalse(book.bluetooth)
            val next = DuckForm.suggested(book.ducks)
            val id = api.addDuck(next)
            book = api.duckBook()
            assertTrue(book.ducks.any { it.id == id && it.name == next.name && it.mode == Mode.sim })
            val form = DuckForm(book.ducks.first { it.id == id }).copy(name = "Waddles", color = Shell.graphite)
            assertTrue(api.change(id, form).any { it.id == id && it.name == "Waddles" && it.color == Shell.graphite })
            // The app says the same as the server before it even asks.
            for (bad in listOf(DuckForm("sky"), DuckForm("Kit", mode = Mode.robot), DuckForm("Kit", mode = Mode.robot, host = "kit.local"), DuckForm("Kit", mode = Mode.robot, host = "a..b")))
                assertEquals(QuackError.Refused(bad.problem(book)!!), failure { api.addDuck(bad) })

            // The live link with a phone's key, and who is meant.
            linked(api) { flock ->
                until("both ducks are here", 20.0, { flock.ducks.map { it.name to it.online } }) { flock.about.size == 2 && flock.ducks.all { it.online } }
                assertEquals(2, flock.targets.size)
                assertTrue(flock.ducks.none { it.versionsDiffer })
                flock.rested(listOf("duck", id))
                flock.mean(setOf(id))
                assertEquals("Waddles", flock.focus?.name)
                flock.mean(setOf("duck", id))
                assertTrue("Waddles" in flock.tell("sound", mapOf("name" to "chirp"), to = Duck::ready))
                flock.halt(listOf(id), release = true)
                until("only one is paused", 20.0) { flock.duck(id)?.control?.paused == true }
                assertEquals(false, flock.duck("duck")?.control?.paused)
                flock.again { flock.enable(ids = listOf(id)) }
                until("it is ready again", 20.0, { flock.duck(id)?.control }) { flock.duck(id)?.ready == true }
            }
            assertEquals(listOf("duck"), api.remove(id).map { it.id })
            assertTrue(failure { api.remove("duck") } is QuackError)
        }
    }

    /** What the "Together" row and the search send, with their own rules for who takes part. */
    @Test
    fun severalDucksTakeOneCommand() = alone(180.0) {
        OwnDashboard.open { place ->
            val api = API(place.pair("Test phone"))
            val id = api.addDuck(DuckForm("Waddles"))
            linked(api) { flock ->
                fun how() = flock.ducks.map { "${it.name} ${it.seat} ${it.control}" }
                until("both are here", 30.0, ::how) { flock.about.size == 2 && flock.ducks.all { it.online } }
                flock.rested(listOf("duck", id))
                until("both stand", 30.0, ::how) { flock.ducks.all { it.ready && it.seat == false } }
                flock.mean(setOf("duck", id))
                assertTrue("Waddles" in flock.tell("seat", mapOf("name" to "sit")) { it.ready && it.seat == false })
                until("both sit", 30.0, ::how) { flock.ducks.all { it.ready && it.seat == true } }
                // Only the one that sits stands up.
                flock.tell("seat", mapOf("name" to "stand"), listOf(id)) { it.ready && it.seat == true }
                until("one stands", 30.0, ::how) { flock.duck(id)?.run { ready && seat == false } == true }
                assertEquals(true, flock.duck("duck")?.seat)
                flock.tell("seat", mapOf("name" to "stand")) { it.ready && it.seat == true }
                until("both stand again", 30.0, ::how) { flock.ducks.all { it.free && it.seat == false } }

                val face = flock.duck(id)!!.expressions.first()
                assertTrue("Waddles" in flock.tell("express", mapOf("name" to face)) { it.free && face in it.expressions })
                until("both show it", 30.0, ::how) { flock.ducks.all { it.control.effect == face } }
                until("both are ready", 30.0, ::how) { flock.ducks.all { it.ready } }
                val move = flock.duck(id)!!.moves.first().name
                assertTrue("Waddles" in flock.tell("move", mapOf("name" to move)) { d -> d.ready && d.moves.any { it.name == move } })

                // Motion off stops everything at once, and motion on brings everyone back.
                flock.halt(listOf("duck", id), release = true)
                until("nobody is held", 30.0, ::how) { flock.ducks.all { !it.canRelease && it.control.paused } }
                until("all can be enabled", 30.0, ::how) { flock.ducks.all { it.canEnable } }
                flock.again { flock.enable(ids = listOf("duck", id)) }
                until("all are ready", 30.0, ::how) { flock.ducks.all { it.ready } }
            }
        }
    }

    /** What the tiles of the Flock tab say about friends and agents. */
    @Test
    fun friendsAndAgents() = alone {
        OwnDashboard.open { place ->
            val api = API(place.pair("Test phone"))
            assertTrue(api.friends().isEmpty())
            assertTrue("#invite=" in api.invite("Ada", listOf("duck"), control = true, supervised = true, hours = 24)!!)
            assertEquals(listOf("Ada" to false), api.friends().map { it.name to it.online })
            val agents = api.agents()
            assertFalse(agents.locked)
            assertEquals(setOf("duck"), agents.thinkers.keys)
        }
    }

    /** Then the Duck tab says "No longer paired" and offers the scanner. */
    @Test
    fun aRemovedPhoneIsSignedOut() = alone {
        OwnDashboard.open { place ->
            val phone = place.pair("Lost phone")
            linked(API(phone)) { flock ->
                // A phone may not manage phones; only the owner can.
                assertTrue(failure { API(phone).get("/api/phones", JSON) } is QuackError)
                place.owner.call("DELETE", "/api/phones/${phone.id}", JSON)
                until("the phone is signed out", 20.0, { flock.connection }) { flock.connection == Flock.Connection.signedOut }
                assertEquals(QuackError.SignedOut, failure { API(phone).settings() })
            }
        }
    }
}
