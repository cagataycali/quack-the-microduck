package technology.tiny.quack.kit

import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Commands from widgets, tiles, shortcuts and other apps, and what those say. */
class OrderTests {
    private fun entry(id: String, real: Boolean = true, sits: Boolean = true) = Catalog.Entry(
        id, id.titled, Shell.cream, real, sits, listOf("angry", "curious", "sleepy"),
        listOf(Move("hop", "Hop", trusted = true), Move("backflip", "Backflip", trusted = false)), listOf(Place("Kitchen", 1.0, 2.0)),
    )
    private fun catalog(vararg ducks: Catalog.Entry, liked: List<String>? = null) =
        Catalog(ducks.toList(), sounds = listOf("chirp", "honk"), lights = listOf("red"), withPosture = listOf("sleepy"), speed = 0.4, liked = liked)
    private fun refusal(job: () -> Unit): String = try { job(); throw AssertionError("It should have failed") } catch (e: QuackError.Refused) { e.text }

    // Actions

    @Test fun aButtonOffersNothingThatWouldHaveToAsk() {
        val all = ActionEntity.all(catalog(entry("pip"))).map { it.id }
        assertTrue("express:curious" in all && "move:hop" in all && "sound:chirp" in all && "step:sit" in all)
        assertFalse("express:sleepy" in all || "move:backflip" in all)
        assertFalse("step:sit" in ActionEntity.all(catalog(entry("pip", sits = false))).map { it.id })
        assertTrue(ActionEntity.all(Catalog()).isEmpty())
    }
    @Test fun aButtonHasAGoodGuess() {
        val c = catalog(entry("pip"))
        assertEquals(listOf("sound:chirp", "step:look up", "step:look ahead", null), (0..3).map { ActionEntity.usual(it, c)?.id })
        // What the person pinned comes first, but not what would have to ask.
        val pinned = catalog(entry("pip"), liked = listOf("move:backflip", "express:curious", "sound:chirp"))
        assertEquals(listOf("express:curious", "sound:chirp", "step:look up"), (0..2).map { ActionEntity.usual(it, pinned)?.id })
        assertNull(ActionEntity.usual(0, Catalog()))
    }
    @Test fun anActionKnowsItsName() {
        val c = catalog(entry("pip"))
        assertEquals("Turn around", ActionEntity("step:turn left 180 degrees").label(c))
        assertEquals("Hop", ActionEntity("move:hop").label(c))
        assertEquals("A gone move", ActionEntity("move:a_gone_move").label(c))
        assertTrue(ActionEntity("step:look up").isCalm && ActionEntity("sound:chirp").isCalm)
        assertFalse(ActionEntity("step:sit").isCalm || ActionEntity("express:curious").isCalm)
    }

    // Orders

    @Test fun anOrderCanBeKept() {
        val order = Order(Order.Kind.walk, "pip", "forward", 1.5, on = false)
        assertEquals(order, Order.read(order.json.line))
        assertEquals(Order(Order.Kind.stop), Order.read(Order(Order.Kind.stop).json.line))
        assertNull(Order.read("""{"kind":"fly"}""")); assertNull(Order.read(null as String?)); assertNull(Order.read("no json"))
    }
    @Test fun aRealDuckAsksBeforeItGoesByItself() {
        val c = catalog(entry("pip"), entry("dot", real = false))
        fun asks(order: Order) = order.question(c)
        assertEquals("Pip will walk to Kitchen by itself.", asks(Order(Order.Kind.send, "pip", "Kitchen"))?.text)
        assertNull(asks(Order(Order.Kind.send, "dot", "Kitchen")))
        // One this phone has not heard of may be real.
        assertNotNull(asks(Order(Order.Kind.play, "new", "solo"))); assertNotNull(asks(Order(Order.Kind.wake, "new")))
        // A trip to a place nobody knows does not begin, so it asks nothing.
        assertNull(asks(Order(Order.Kind.send, "pip", "Attic")))
        assertNotNull(asks(Order(Order.Kind.combo, "pip", "look up, go to kitchen")))
        assertNull(asks(Order(Order.Kind.combo, "pip", "look up, walk forward 2")))
        assertNotNull(asks(Order(Order.Kind.make, "pip", "move:backflip"))); assertNull(asks(Order(Order.Kind.make, "pip", "move:hop")))
        assertNotNull(asks(Order(Order.Kind.make, "pip", "express:sleepy"))); assertNull(asks(Order(Order.Kind.make, "pip", "express:curious")))
        assertTrue(asks(Order(Order.Kind.wake, "pip", on = true))!!.text.startsWith("It stands up")); assertTrue(asks(Order(Order.Kind.wake, "pip", on = false))!!.text.startsWith("It sits down"))
        assertNull(asks(Order(Order.Kind.wake, "dot")))
        assertNotNull(asks(Order(Order.Kind.play, "pip", "solo"))); assertNull(asks(Order(Order.Kind.play, "pip", "theremin")))
        for (kind in listOf(Order.Kind.stop, Order.Kind.endGame, Order.Kind.check, Order.Kind.look)) assertNull(asks(Order(kind, "pip", "up")))
    }
    /** The duck last shown may not be the one that walks. */
    @Test fun stopWithoutANameIsForEveryDuck() {
        val c = catalog(entry("pip"), entry("dot"))
        assertNull(Order(Order.Kind.stop).meant(c)); assertNull(Order(Order.Kind.stop, "").meant(c))
        assertEquals("pip", Order(Order.Kind.look, what = "up").meant(c)?.id)
    }
    @Test fun aNameIsAsGoodAsAnId() {
        val c = catalog(entry("a1").copy(name = "Pip"), entry("b2").copy(name = "Dot", moves = listOf(Move("bow", "Bow"))))
        assertEquals("b2", Order(Order.Kind.stop, "dot").meant(c)?.id)
        assertEquals("a1", Order(Order.Kind.stop, "a1").meant(c)?.id)
        assertNull(Order(Order.Kind.stop, "nobody").meant(c))
        // Nobody was named: one that can do it.
        assertEquals("b2", Order(Order.Kind.make, what = "move:bow").meant(c)?.id)
    }
    @Test fun whatWorksBehindALock() {
        val free = Order.Kind.entries.filter { Order(it, what = "x").isFree }
        assertEquals(setOf(Order.Kind.stop, Order.Kind.look, Order.Kind.light, Order.Kind.check, Order.Kind.endGame), free.toSet())
        assertTrue(Order(Order.Kind.make, what = "sound:chirp").isFree); assertFalse(Order(Order.Kind.make, what = "step:sit").isFree)
        // Whatever is free moves nothing but the head.
        assertTrue(Order.Kind.entries.map { Order(it, what = "x") }.none { it.isFree && it.stirs })
    }

    // Other apps

    @Test fun anotherAppNeedsTheSwitchTheKeyAndLeaveToWalk() {
        val real = entry("pip"); val sim = entry("dot", real = false)
        val off = Outside(key = "secret"); val on = Outside(on = true, key = "secret"); val all = on.copy(walks = true)
        val stop = Order(Order.Kind.stop); val walk = Order(Order.Kind.walk, what = "forward"); val look = Order(Order.Kind.look, what = "up")
        assertNotNull(off.refusal(stop, "secret", real)); assertNull(on.refusal(stop, null, real))
        assertNotNull(on.refusal(look, null, real)); assertNotNull(on.refusal(look, "Secret", real)); assertNull(on.refusal(look, "secret", real))
        assertTrue(on.refusal(walk, "secret", real)!!.contains("may not move Pip")); assertNotNull(on.refusal(walk, "secret", null)); assertNull(on.refusal(walk, "secret", sim))
        assertNull(all.refusal(walk, "secret", real)); assertNotNull(all.refusal(walk, "no", real))
        // The agent and the Thinker can move it as well.
        assertNotNull(on.refusal(Order(Order.Kind.tell, what = "walk to me"), "secret", real)); assertNotNull(on.refusal(Order(Order.Kind.thinker), "secret", real))
        assertNull(on.refusal(Order(Order.Kind.thinker, on = false), "secret", real))
        // Without a key nothing is right.
        assertNotNull(Outside(on = true).refusal(look, "", real))
        val keys = List(50) { Outside.newKey() }
        assertTrue(keys.toSet().size == 50 && keys.all { it.length == 16 })
        assertEquals(all, Outside.read(JSON.parse(all.json.line)!!))
    }
    @Test fun readsWhatAnotherAppSends() {
        fun order(name: String, vararg extras: Pair<String, String>) = Outside.order(Outside.PREFIX + name, mapOf(*extras)::get)
        assertEquals(Order(Order.Kind.walk, "Pip", "backward", 0.5), order("WALK", "direction" to " Backward ", "metres" to "0,5", "duck" to "Pip"))
        assertEquals(Order(Order.Kind.walk, what = "forward"), order("WALK"))
        assertEquals(Order(Order.Kind.light, what = "red", amount = 40.0, on = true), order("LIGHT", "color" to "red", "percent" to "40"))
        assertEquals(Order(Order.Kind.light, on = false), order("LIGHT", "on" to "off"))
        assertEquals(Order(Order.Kind.make, what = "sound:chirp"), order("SOUND", "name" to "chirp"))
        assertEquals("LOOK needs the extra “direction”: up, down, left, right, ahead.", refusal { order("LOOK") })
        assertEquals("“direction” is one of left, right, around.", refusal { order("TURN", "direction" to "up") })
        assertEquals("“metres” is a number.", refusal { order("WALK", "metres" to "far") })
        assertEquals("Quack does not know FLY.", refusal { order("FLY") })
        // Everything on the list is understood, and nothing opens the app's window from the background.
        val some = mapOf("direction" to "left", "place" to "Kitchen", "name" to "chirp", "steps" to "sit", "message" to "Hi")
        for (name in Outside.names) assertFalse(name, Outside.order(Outside.PREFIX + name, some::get).kind.opens)
    }

    // News

    @Test fun newsSaysHowOldItIs() {
        val now = Instant.parse("2026-12-22T12:00:00Z")
        fun age(minutes: Long) = Age(now.minusSeconds(minutes * 60), now)
        assertEquals(listOf("Just now", "44 min ago", "1 h ago", "Yesterday", "3 days ago"), listOf(1L, 44, 60, 1500, 4400).map { age(it).text })
        assertFalse(age(44).isStale); assertTrue(age(45).isStale)
        assertEquals(0, Age(now.plusSeconds(600), now).minutes)
        fun stamp(date: String) = Age.stamp(Instant.parse(date), now, ZoneOffset.UTC) { it.toString().substring(11, 16) }
        assertEquals(listOf("00:05", "Yesterday", "5 days ago"), listOf("2026-12-22T00:05:00Z", "2026-12-21T23:59:00Z", "2026-12-17T01:00:00Z").map(::stamp))
    }
    @Test fun oneLineAboutADuck() {
        val pip = News.example.birds[0]
        assertEquals("Pip is fine: ready, battery 86 percent.", pip.sentence)
        assertEquals("Pip is busy: hop, battery 86 percent, the Thinker is on.", pip.copy(doing = "Hop", thinker = true).sentence)
        assertEquals("Pip: fallen.", pip.copy(mood = "Fallen", warn = true, battery = null).sentence)
        assertEquals("Pip is offline.", pip.copy(online = false).sentence)
        assertEquals(listOf("Ready", "Hop", "Offline"), listOf(pip, pip.copy(doing = "Hop"), pip.copy(online = false, doing = "Hop")).map { it.status })
        assertEquals(pip.copy(battery = 80, doing = "1 of 3").rough, pip.copy(battery = 86, doing = "2 of 3").rough)
        val two = Glance("d", birds = listOf(pip.copy(id = "a"), pip.copy(id = "b")))
        assertEquals(listOf("b", "a", "a", null), listOf(News.bird(null, two, "b"), News.bird(null, two, "x"), News.bird("a", two, "b"), News.bird("gone", two, "b")).map { it?.id })
    }
    @Test fun tellsOnceThatABatteryRunsLow() {
        val pip = News.example.birds[0]
        var told = Happening.Told()
        fun look(vararg birds: Glance.Bird): List<String> = Happening.new(birds.toList(), told).let { (new, next) -> told = Happening.Told.read(JSON.parse(next.json.line)!!); new.map { it.title } }
        assertTrue(look(pip).isEmpty())
        assertEquals(listOf("Pip’s battery is low"), look(pip.copy(battery = 14)))
        assertTrue(look(pip.copy(battery = 9)).isEmpty())
        // A little rest gives a little back. That is not a new battery.
        assertTrue(look(pip.copy(battery = 20)).isEmpty()); assertTrue(look(pip.copy(battery = 12)).isEmpty())
        assertTrue(look(pip.copy(battery = 80)).isEmpty()); assertEquals(1, look(pip.copy(battery = 3)).size)
        assertEquals(listOf("Pip fell over"), look(pip.copy(mood = "Fallen")))
        // Offline it says nothing, so it is still the same fall.
        assertTrue(look(pip.copy(mood = "Offline", online = false)).isEmpty()); assertTrue(look(pip.copy(mood = "Fallen")).isEmpty())
        assertTrue(look(pip).isEmpty()); assertEquals(1, look(pip.copy(mood = "Fallen")).size)
        // Nobody has to pick up a simulated duck, and one that is gone is forgotten.
        assertTrue(look(pip.copy(id = "sim", isReal = false, battery = 1)).isEmpty())
        assertTrue(told.keys.isEmpty())
    }

    // While a duck plays

    private fun playing(id: String = "pip") = Duck(About(id, id.titled), Live(online = true, games = listOf(GameName.ball), play = json("ball" to mapOf("alone" to true, "phase" to "searching"))))
    private fun idle(id: String = "pip") = Duck(About(id, id.titled), Live(online = true))
    @Test fun aGameGoesOnForAWhile() {
        var time = 100.0
        val keeper = LiveKeeper(120.0, { time }, { Instant.ofEpochSecond(time.toLong()) })
        fun look(vararg ducks: Duck, linked: Boolean = true, driving: Boolean = false, visible: Boolean = true, busy: Boolean = false) = keeper.keep(linked, ducks.toList(), driving, visible, busy).also { time += 2 }
        assertNull(look(idle()).card)
        val first = look(playing())
        assertTrue(first.holds); assertEquals(DuckActivity.Kind.game, first.card?.kind); assertEquals("Ball game · Searching · no ball in sight", first.card?.state?.line)
        assertNull(first.card?.state?.until)
        // The person leaves, and it counts down to one fixed time.
        val away = look(playing(), visible = false)
        assertTrue(away.holds && away.card!!.state.line.startsWith("Come back")); assertEquals(first.card?.started, away.card?.started)
        assertEquals(away.card?.state?.until, look(playing(), visible = false).card?.state?.until)
        // Back again there is as much time as before.
        assertNull(look(playing()).card?.state?.until)
        look(playing(), visible = false); time += 121
        assertEquals(LiveKeeper.Verdict(null, false, "Quack was closed, so it ended"), look(playing(), visible = false))
        assertEquals(LiveKeeper.Verdict(null, false), look(idle(), linked = false, visible = false))
        // During a call the link stays anyway.
        look(playing()); time += 1000
        assertTrue(look(playing(), visible = false, busy = true).run { holds && card?.state?.until == null })
        // It ended by itself, which needs no word; the link was lost, which does.
        assertEquals("", look(idle()).last)
        look(playing()); assertEquals("Quack was closed, so it ended", look(playing(), linked = false).last)
    }
    @Test fun aDriveStaysBetweenTwoPushes() {
        var time = 0.0
        val keeper = LiveKeeper(120.0, { time })
        assertNull(keeper.keep(true, listOf(idle()), driving = false, visible = true).card)
        assertEquals(DuckActivity.Kind.drive, keeper.keep(true, listOf(idle()), driving = true, visible = true).card?.kind)
        time = 19.0; assertEquals("Driving", keeper.keep(true, listOf(idle()), driving = false, visible = true).card?.state?.line)
        time = 21.0; assertEquals(LiveKeeper.Verdict(null, false), keeper.keep(true, listOf(idle()), driving = false, visible = true))
        // A drive never keeps the link: the duck stops when its driver leaves.
        assertFalse(keeper.keep(true, listOf(idle()), driving = true, visible = false).holds)
    }
    @Test fun aTripMayFinishWithoutTheApp() {
        var time = 0.0
        val keeper = LiveKeeper(120.0, { time })
        fun walks(vararg steps: String, at: Int = 0, armed: Boolean = true) = Duck(About("pip", "Pip"), Live(online = true, control = Control(armed = armed, combo = Control.Combo(steps.toList(), at))))
        val first = keeper.keep(true, listOf(walks("go to door", "look up")), driving = false, visible = true)
        assertEquals("Go to door", first.card?.state?.line); assertEquals(2, first.card?.state?.steps); assertTrue(first.holds)
        time = 200.0
        val away = keeper.keep(true, listOf(walks("go to door", "look up", at = 1)), driving = false, visible = false)
        assertTrue(away.holds); assertEquals(first.card?.started, away.card?.started); assertEquals("2/2", away.card?.short)
        // Something is wrong with a trip that takes so long, and nobody is near.
        time = 301.0; assertFalse(keeper.keep(true, listOf(walks("go to door", "look up", at = 1)), driving = false, visible = false).holds)
        assertEquals("Quack was closed, so it ended", keeper.keep(false, emptyList(), driving = false, visible = false).last)
        // One small step needs no notification, somebody else's trip is not ours, and a command from outside has its own.
        assertNull(keeper.keep(true, listOf(walks("sit")), driving = false, visible = true).card)
        assertNull(keeper.keep(true, listOf(walks("go to door", armed = false)), driving = false, visible = true).card)
        assertNull(keeper.keep(true, listOf(walks("go to door")), driving = false, visible = true, told = true).card)
        assertEquals("", keeper.keep(true, listOf(idle()), driving = false, visible = true).last)
    }
    @Test fun everyCommandForOtherAppsIsExplained() {
        assertEquals(Outside.names.size, Outside.names.toSet().size)
        for ((name, extras) in Outside.help) {
            // What the page names as needed is what the command asks for, and nothing else is.
            val needed = extras.lines().filter { it.isNotEmpty() && !it.startsWith("(") }.map { it.substringBefore(":") }
            val example = mapOf("direction" to "left", "place" to "door", "name" to "chirp", "steps" to "sit", "message" to "hello")
            Outside.order(Outside.PREFIX + name) { key -> example[key].takeIf { key in needed } }
        }
    }
}
