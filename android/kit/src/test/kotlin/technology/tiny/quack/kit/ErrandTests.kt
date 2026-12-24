package technology.tiny.quack.kit

import java.util.concurrent.Executors
import kotlin.coroutines.CoroutineContext
import kotlin.math.abs
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ErrandTests {
    @Test fun walksStayShort() {
        assertEquals("walk forward 2", Steps.walk("forward", speed = 0.4))
        assertEquals("walk forward 10", Steps.walk("forward", seconds = 120.0, speed = 0.4))
        assertEquals("walk left 0.5", Steps.walk("left", seconds = 0.0, speed = 0.4))
        // One metre: 2.5 s ahead, longer when it goes back or sideways.
        assertEquals("walk forward 2.5", Steps.walk("forward", seconds = 9.0, metres = 1.0, speed = 0.4))
        assertEquals("walk backward 3.3", Steps.walk("backward", metres = 1.0, speed = 0.4))
        assertEquals("walk forward 2", Steps.walk("forward", metres = Double.POSITIVE_INFINITY, speed = 0.0))
        assertTrue(abs(Steps.reach("forward", speed = 0.4) - 4) < 0.001)
    }
    @Test fun turnsAndLooks() {
        assertEquals("turn left 90 degrees", Steps.turn("left"))
        assertEquals("turn right 360 degrees", Steps.turn("right", 900.0))
        assertEquals("look down", Steps.look("down"))
        assertEquals("look left 20 degrees", Steps.look("left", 20.0))
        assertEquals("look ahead", Steps.look("ahead", 20.0))
    }
    @Test fun placesByNameOrSpot() {
        assertEquals("go to front door", Steps.go(Place("Front door", 1.0, 2.0)))
        assertEquals("go to 1.00 -2.13", Steps.go(Place("Mia's bed", 1.0, -2.128)))
        assertEquals("go to 0.00 0.00", Steps.go(Place("Left", 0.0, 0.0)))
        assertEquals("go to 0.50 0.00", Steps.go(Place("Küche", 0.5, 0.0)))
    }
    @Test fun splitsWhatPeopleSay() {
        assertEquals(listOf("Walk forward 2", "look left", "chirp"), Steps.split("Walk forward 2, look left and then chirp."))
        assertTrue(Steps.split("  ,; ").isEmpty())
        assertEquals(listOf("stand"), Steps.split("stand"))
    }
    @Test fun tellsHowItWent() = alone {
        fun row(kind: String, text: String, actor: String = "operator", duck: String = "Pip") = Row(1, 0.0, kind, actor, text, duck = duck)
        assertEquals("Turned 88° of 90°", Remote.outcome(listOf(row("combo", "turn left 90°"), row("drive", "Walking in a combo"), row("drive", "Turned 88° of 90°")), "Pip"))
        assertEquals("", Remote.outcome(listOf(row("drive", "Walking in a combo")), "Pip"))
        val fell = row("warning", "Stopped at walk forward 2 s. It fell.", actor = "system")
        assertEquals(QuackError.Refused("Stopped at walk forward 2 s. It fell."), failure { Remote.outcome(listOf(fell), "Pip") })
        // Another duck's trouble is not ours.
        assertEquals("", Remote.outcome(listOf(fell.copy(duck = "Dot")), "Pip"))
    }
    /**
     * The phone's main thread goes on with whoever waited in the middle of the work that woke them. A walk then looked as
     * if it were over before it had begun: its card with Stop went away, and leaving Quack ended the walk.
     */
    @Test fun aWalkLastsUntilItsStepsAreDone() = alone {
        val main = MainThread()
        try {
            withContext(main) {
                val s = ScriptedFlock.make(this)
                try {
                    Remote.shared = s.flock
                    s.socket.onSend = { socket, line ->
                        val packet = JSON.parse(line)
                        if (packet?.get("action")?.string == "combo") {
                            socket.say(json("type" to "ack", "id" to packet["id"], "message" to "Combo started"))
                            s.ducks = mapOf("duck" to json("online" to true, "control" to mapOf("epoch" to 1, "stamp" to 1, "armed" to true, "combo" to mapOf("steps" to listOf("walk forward 6"), "at" to 0))))
                        }
                    }
                    val walk = async { Remote.run(listOf("walk forward 6")) }
                    until("it walks") { s.flock.duck("duck")?.live?.control?.combo != null }
                    s.pass(5)
                    assertTrue("The walk goes on", walk.isActive)
                    s.ducks = mapOf("duck" to ScriptedFlock.duck())
                    assertTrue(walk.await().finished)
                } finally { Remote.shared = null; s.stop() }
            }
        } finally { main.close() }
    }
    @Test fun namesWhatItSees() {
        fun seen(vararg labels: String) = labels.map { Seen(it, emptyList(), 1.0) }
        assertEquals("I see a person and an orange.", Remote.seen(seen("person", "orange", "person")))
        assertTrue("do not recognise" in Remote.seen(emptyList()))
    }
    @Test fun aBigFlockStillFitsInOneMessage() {
        val moves = List(100) {
            Move("a_move_from_a_policy_$it", "A move from a policy $it", 2.5, about = "long ".repeat(80), source = "https://example.com/some/policy", travel = 0.123, height = 0.045)
        }
        val all = Catalog(List(3) { Catalog.Entry(Duck(About("duck$it", "Duck $it", moves = moves))) })
        assertTrue("${all.light.json.line.length}", all.light.json.line.length < 64_000)
        assertEquals(all.light, Catalog.read(JSON.parse(all.light.json.line)!!))
    }
    @Test fun catalogKnowsWhoIsMeant() {
        fun duck(id: String, vararg moves: String) = Catalog.Entry(Duck(About(id, id, expressions = listOf("yes"), moves = moves.map { Move(it, it) })))
        val c = Catalog(listOf(duck("a"), duck("b", "hop"), duck("c", "hop", "bow")))
        assertTrue(c.moves.map { it.name } == listOf("hop", "bow") && c.expressions == listOf("yes"))
        assertEquals("a", c.duck(null, last = "a")?.id)
        assertEquals("b", c.duck(null, last = "a") { duck -> duck.moves.any { it.name == "hop" } }?.id)
        assertEquals("c", c.duck("c", last = "a")?.id)
        assertNull(c.duck("x", last = "a"))
    }
}

/** Like `Dispatchers.Main.immediate`: on its own thread it runs at once instead of waiting for its turn. */
private class MainThread : CoroutineDispatcher() {
    @Volatile private var own: Thread? = null
    private val queue = Executors.newSingleThreadExecutor { job -> Thread(job, "main").also { own = it } }
    override fun isDispatchNeeded(context: CoroutineContext) = Thread.currentThread() !== own
    override fun dispatch(context: CoroutineContext, block: Runnable) = queue.execute(block)
    fun close() { queue.shutdown() }
}

/** Against a local dashboard with a simulated duck. */
class ErrandLiveTests {
    private fun linked(body: suspend CoroutineScope.(Flock) -> Unit) = alone {
        val flock = Flock(API(localDashboard()), this)
        flock.start(); Remote.shared = flock
        try {
            until("the link is open", 20.0) { flock.connection == Flock.Connection.open && flock.about.isNotEmpty() }
            flock.rested(flock.about[0].id)
            body(flock)
        } finally { flock.stop(); Remote.shared = null }
    }
    @Test fun turnsAndSaysSo() = linked {
        val seen = mutableSetOf<Int>()
        val done = Remote.run(listOf("look down", Steps.turn("left", 30.0))) { at, _ -> seen += at }
        assertTrue("$done", done.finished && done.text.startsWith("Turned"))
        assertEquals(setOf(0, 1), seen)
    }
    @Test fun saysWhyNot() = linked {
        assertTrue(failure { Remote.run(listOf("go to nowhere at all")) } is QuackError)
        assertTrue(failure { Remote.see("What do you see?") } is QuackError)
        assertTrue(failure { Remote.thinker(true) } is QuackError)
        val said = Remote.ask("Battery?", duck = null)
        assertTrue(said, "%" in said)
    }
    @Test fun runsOutOfTime() = linked {
        val late = Remote.run(listOf("wait 5"), within = 0.5)
        assertTrue("$late", !late.finished && "still busy" in late.text)
        Remote.stop()
    }
    /** Without the app's own link it opens one, and nothing goes on when it closes. */
    @Test fun worksWithoutTheApp() = linked { flock ->
        Remote.shared = null
        assertTrue("Pair" in failure { Remote.run(listOf("chirp")) }.words)
        Vault.save(localDashboard())
        try {
            assertEquals("Look left, chirp", Remote.perform(listOf("look left", "chirp")))
            val late = Remote.run(listOf("walk forward 8"), within = 1.0)
            assertTrue("$late", !late.finished && "I stopped it" in late.text)
            until("it stands") { flock.ducks[0].let { it.control.combo == null && it.move?.applied?.all { v -> abs(v) < 0.001 } != false } }
            assertTrue("%" in Remote.ask("Battery?", duck = "duck"))
        } finally { Vault.save(null) }
    }
    /** Whoever asked gives up, for example a shortcut the person closed. */
    @Test fun aCancelledErrandStopsTheDuck() = linked { flock ->
        val walk = async { Remote.run(listOf("walk forward 8")) }
        until("it walks") { flock.ducks[0].control.combo != null }
        val before = flock.ducks[0].control.epoch
        walk.cancelAndJoin()
        until("it stops") { flock.ducks[0].control.let { it.combo == null && it.epoch > before } }
    }
    /** What shortcuts send besides steps: the light, a game and its end, and the news for the widgets. */
    @Test fun lightGameAndNews() = linked { flock ->
        fun duck() = flock.ducks[0]
        // Another test may have left the light on. A colour it already has would say nothing about this command.
        val settings = flock.api.settings()
        val colour = settings.lights.first { it != duck().light?.color }
        Remote.act("light", mapOf("on" to true, "level" to 0.5, "name" to colour))
        until("the light is $colour", now = { duck().light }) { duck().light == Light(true, colour, 0.5) }
        // The dashboard takes one command to the light in 50 ms.
        delay(60)
        Remote.act("light", mapOf("on" to false))
        until("the light is off") { duck().light?.on == false }
        Remote.act("play", mapOf("name" to "ball", "on" to true, "alone" to true))
        until("the game runs") { duck().games.isNotEmpty() }
        val playing = Glance.load(flock.api)
        assertTrue("$playing", playing.birds[0].doing.isNotEmpty() && playing.birds[0].battery != null)
        playing.save()
        assertEquals(playing.birds, Glance.saved()?.birds)
        Glance.clear()
        flock.send("play", mapOf("on" to false), ids = listOf(duck().id)) { true }
        until("the game ends") { duck().games.isEmpty() && duck().ready }
        // The names offered to the assistant are steps the dashboard takes.
        val names = Catalog(flock.ducks.map { Catalog.Entry(it) }, settings.sounds, liked = listOf("sound:" + settings.sounds[0]))
        val done = Remote.run(listOf(names.expressions.first(), names.sounds.first()))
        assertTrue("$done", done.finished)
        names.save()
        assertEquals(names, Catalog.saved())
        Catalog.clear()
        assertEquals(Catalog(), Catalog.saved())
    }
    @Test fun stoppedByAPerson() = linked { flock ->
        val walk = async { runCatching { Remote.run(listOf("wait 6")) } }
        until("the step runs") { flock.ducks[0].control.combo != null }
        Remote.stop()
        val why = walk.await().exceptionOrNull()
        assertTrue("It should say that it was stopped, not $why", "Stop" in why!!.words)
    }
}
