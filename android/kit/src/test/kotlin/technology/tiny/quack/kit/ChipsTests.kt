package technology.tiny.quack.kit

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.fold
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** The suggestions that agents set: how they are read, how they stand still under a finger, and what the demo offers. */
class ChipsTests {
    private fun read(text: String) = (Packet.parse(text) as Packet.Suggested).chips

    @Test fun arePutWhereTheyBelong() {
        val chips = read("""{"type":"chips","all":[],"ducks":{"duck":[{"label":"Battery?","say":"Battery?"},{"label":"Go home","say":"Walk back to your charger"}]}}""")
        assertEquals(listOf(Chip("Battery?"), Chip("Go home", "Walk back to your charger")), chips.suggested("duck"))
        assertTrue(chips.suggested("sky").isEmpty() && chips.suggested(null).isEmpty())
        val both = Chips(listOf(Chip("All sit")), mapOf("duck" to listOf(Chip("Go home")), "sky" to emptyList()))
        assertEquals(listOf(Chip("Go home")), both.suggested("duck"))
        for (screen in listOf("sky", null)) assertEquals(listOf(Chip("All sit")), both.suggested(screen))
    }
    /** One duck is meant when it is open, when it is the only one, and when all others are left out on the flock's screen. */
    @Test fun oneChosenDuckShowsItsOwn() {
        val flock = listOf("duck", "sky", "plum").map { About(it, it) }
        val chips = Chips(listOf(Chip("All sit")), mapOf("duck" to listOf(Chip("Go home")), "sky" to listOf(Chip("Look up"))))
        fun shown(open: String? = null, left: Set<String> = emptySet(), about: List<About> = flock) = chips.suggested(Flockmates(about, emptyMap(), open, left).chosen).single().label
        assertEquals("open", "Go home", shown(open = "duck"))
        assertEquals("open, whatever is left out", "Look up", shown(open = "sky", left = setOf("sky", "plum")))
        assertEquals("the only one that is not left out", "Go home", shown(left = setOf("sky", "plum")))
        assertEquals("the only one on the dashboard", "Go home", shown(about = flock.take(1)))
        assertEquals("all of them", "All sit", shown())
        assertEquals("two of them", "All sit", shown(left = setOf("plum")))
        assertEquals("none of them", "All sit", shown(left = setOf("duck", "sky", "plum")))
        assertEquals("the chosen one has none", "All sit", shown(left = setOf("duck", "sky")))
    }
    @Test fun oddOnesAreLeftOut() {
        val chips = read("""{"type":"chips","all":["words",4,null,{"label":""},{"label":3},{"label":"A"},{"label":"A","say":""},{"label":"A","say":"B"}],"ducks":{"duck":7}}""")
        assertEquals(listOf(Chip("A"), Chip("A", "B")), chips.all)
        assertEquals(chips.all, chips.suggested("duck"))
        for (json in listOf("""{"type":"chips"}""", """{"type":"chips","all":{},"ducks":[]}""")) assertEquals(Chips(), read(json))
    }

    // Under a finger

    private val one = listOf(Chip("One"))
    private val two = listOf(Chip("Two"))
    private val three = listOf(Chip("Three"))
    @Test fun changeWhenNobodyTouchesThem() = DemoTime().let { time ->
        time.run {
            val row = SteadyChips(this, linger = 0.02, settle = 0.06)
            assertNull(row.shown)
            row.offer(one)
            assertTrue(row.shown == one && row.isReady)
            row.offer(two)
            assertTrue("A tap on its way to the old one does not send the new one", row.shown == two && !row.isReady)
            // How long ago that was is told by the phone's clock.
            val limit = Clock.now() + 5
            while (!row.isReady && Clock.now() < limit) delay(10)
            assertTrue(row.isReady)
        }
    }
    @Test fun waitForTheFinger() = DemoTime().run {
        val row = SteadyChips(this, linger = 0.04, settle = 0.0)
        val finger = SteadyChips.Hand.finger
        val scroll = SteadyChips.Hand.scroll
        row.offer(one)
        row.hold(finger, true)
        row.offer(two); row.offer(three)
        assertEquals(one, row.shown)
        // The finger starts to scroll and lifts while the row still moves.
        row.hold(scroll, true); row.hold(finger, false)
        delay(80)
        assertEquals(one, row.shown)
        row.hold(scroll, false)
        assertEquals("The tap still finds its suggestion", one, row.shown)
        delay(120)
        assertEquals(three, row.shown)
        // It comes back before the row has changed.
        row.hold(finger, true); row.offer(one); row.hold(finger, false); row.hold(finger, true)
        delay(80)
        assertEquals(three, row.shown)
        // What was new is taken back.
        row.offer(three); row.hold(finger, false)
        delay(120)
        assertTrue(row.shown == three && row.isReady)
    }

    // The demo flock

    /** A flock with the link open, showing `duck` or all of them. */
    private fun demo(duck: String?, vararg scenes: String, body: suspend (Flock, suspend (String) -> List<Part.Tool>) -> Unit) = DemoPerson.opens(*scenes) { me ->
        val flock = Flock(me.api, this, open = duck)
        flock.start()
        me.until("the link is open") { flock.connection == Flock.Connection.open }
        // The dashboard has to hear which ducks this screen shows.
        me.until("the screen is known") { me.world.peers[flock.peer]?.selected == flock.targets.map { it.id } }
        body(flock) { text ->
            val parts = me.api.ask(text, flock.peer).fold(emptyList<Part>()) { all, part -> Part.add(part, all) }
            me.until("the link tells the same") { flock.chips == Chips.read(me.world.chipsJSON()) }
            parts.filterIsInstance<Part.Tool>()
        }
        flock.stop()
        assertEquals("Another link has to say it again", Chips(), flock.chips)
    }
    @Test fun changeWithTheTalk() = demo("puddle") { flock, say ->
        assertEquals("The usual ones stand there until the agent has said something", Chips(), flock.chips)
        val tool = say("Where are you?").last()
        assertTrue("$tool", tool.name == "set_chips" && tool.ok == true)
        val places = flock.chips.suggested("puddle")
        assertTrue("$places", places.any { it.label != it.say && it.say.startsWith("Go to the ") } && flock.chips.all.isEmpty())
        say("Find moves hop")
        val moves = flock.chips.suggested("puddle")
        assertNotEquals(places, moves)
        assertTrue("$moves", moves[0].label.startsWith("Learn "))
        // Taken ones are used up, and a person can clear the rest.
        flock.api.clearChips("puddle"); flock.nextState(); flock.nextState()
        assertEquals(Chips(), flock.chips)
        assertTrue(failure { flock.api.clearChips("nobody") } is QuackError.Refused)
    }
    @Test fun theFlockHasItsOwn() = demo(null) { flock, say ->
        say("Hello")
        assertTrue(flock.chips.all.isNotEmpty() && flock.chips.ducks.isEmpty())
        say("Puddle, where are you?")
        assertTrue("${flock.chips.all}", flock.chips.all.any { it.say.startsWith("Puddle, go to the ") })
    }
    /** Biscuit is real and its controls are off, so nothing is offered that it would refuse. */
    @Test fun offersWhatADuckCanDo() {
        demo("biscuit") { flock, say ->
            for (text in listOf("Hello", "Where are you?", "Battery?")) {
                say(text)
                val all = flock.chips.suggested("biscuit")
                assertTrue("$text: $all", all.isNotEmpty() && all.none { it.say.startsWith("Go to") })
            }
        }
        demo("biscuit", "fallen") { flock, say ->
            say("Battery?")
            assertEquals(Chip("Get up"), flock.chips.suggested("biscuit").first())
        }
    }
    /** Whatever it suggests, it understands. */
    @Test fun understandsWhatItSuggests() = DemoPerson.opens { me ->
        val world = me.world
        val topics = world.content.json["chips"].fields.orEmpty()
        assertEquals(10, topics.size)
        for (words in topics.values.flatMap { it.strings.orEmpty() } + world.ducks[0].places.map { "Go to the ${it.name}" }) assertNotEquals(words, DemoMind.Wish.Lost, world.mind(words).wish)
        world.chips = mapOf("" to DemoOffer(world.now, listOf(Chip("Battery?"), Chip("Home", "Go to the start"))), "plum" to DemoOffer(world.now - CHIP_SECONDS, listOf(Chip("Old"))), "gone" to DemoOffer(world.now, listOf(Chip("Who?"))))
        assertEquals(Chips(listOf(Chip("Battery?"), Chip("Home", "Go to the start"))), Chips.read(world.chipsJSON()))
        world.take(chip = "Go to the start")
        assertEquals(listOf(Chip("Battery?")), Chips.read(world.chipsJSON()).all)
    }
}

/** The same with the real dashboard. */
class ChipsLiveTests {
    private suspend fun CoroutineScope.opened(api: API, duck: String? = null): Flock = Flock(api, this, open = duck).also { flock ->
        flock.start()
        until("the link is open") { flock.connection == Flock.Connection.open && flock.about.isNotEmpty() && flock.peer.isNotEmpty() }
    }
    /** A dashboard from before the suggestions says nothing of them, and then the app shows its own. */
    @Test fun suggestions() = alone {
        val api = API(localDashboard())
        val flock = opened(api)
        val id = flock.about[0].id
        suspend fun say(text: String) = api.ask(text, flock.peer).collect {}
        try {
            flock.rested(id)
            val knows = try { api.clearChips(id); true } catch (_: QuackError) { false }
            if (!knows) {
                say("suggest Battery? | Go home = Walk back to your charger"); flock.nextState()
                assertTrue(flock.chips == Chips() && flock.connection == Flock.Connection.open)
            }
            assumeTrue("This dashboard knows no suggestions", knows)
            until("a clean start") { flock.chips == Chips() }
            say("suggest Battery? | Go home = Walk back to your charger")
            until("both suggestions") { flock.chips.suggested(id) == listOf(Chip("Battery?"), Chip("Go home", "Walk back to your charger")) }
            assertTrue(flock.chips.all.isEmpty())
            // Another screen has them before its first state, and one that was taken is gone everywhere.
            val other = opened(api, id)
            assertEquals(flock.chips, other.chips)
            say("Battery?")
            for (screen in listOf(flock, other)) until("the one that was not taken") { screen.chips.suggested(id).map { it.label } == listOf("Go home") }
            other.stop()
            api.clearChips(id)
            until("none") { flock.chips == Chips() }
            assertTrue(failure { api.clearChips("nobody") } is QuackError.Refused)
        } finally { flock.stop() }
    }
}
