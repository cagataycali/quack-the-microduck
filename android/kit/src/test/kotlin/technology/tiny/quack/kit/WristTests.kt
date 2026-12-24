package technology.tiny.quack.kit

import java.time.Instant
import kotlin.math.PI
import kotlin.math.abs
import kotlinx.coroutines.delay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import technology.tiny.quack.kit.TwoDevices.Companion.until

class WristPartsTests {
    private fun about(): About = (Packet.parse(fixture("flock.json")) as Packet.Flock).ducks[0]

    @Test fun gateRefusesWhatIsLate() {
        val gate = WristGate()
        fun m(at: Double, x: Double = 1.0, hold: Int = 1) = WristDrive("d", hold, Drive.Input(x = x), at)
        // The watch's clock is five seconds behind; only the difference between messages counts.
        assertTrue(gate.admits(m(100.0), now = 105.05))
        assertTrue(gate.admits(m(100.1), now = 105.2))
        // Held up for a second on the way, then all at once.
        assertFalse(gate.admits(m(100.2), now = 106.2))
        assertFalse(gate.admits(m(100.6), now = 106.2))
        assertTrue(gate.admits(m(101.1), now = 106.2))
        // Letting go always counts, and nothing of that press afterwards.
        assertTrue(gate.admits(m(100.5, 0.0), now = 106.3))
        assertFalse(gate.admits(m(101.2), now = 106.3))
        assertTrue(gate.admits(m(101.3, hold = 2), now = 106.4))
        // A clock that began anew after a pause does not lock the watch out.
        assertTrue(gate.admits(m(120.0, hold = 3), now = 200.0))
    }
    @Test fun pad() {
        assertTrue(WristPad.input(3.0, -5.0, 50.0).isZero)
        val ahead = WristPad.input(5.0, -50.0, 50.0)
        assertTrue(ahead.x == 1.0 && ahead.y == 0.0)
        assertEquals(-1.0, WristPad.input(0.0, 50.0, 50.0).x, 0.0)
        // Right of the middle steps to the right, which is negative y.
        assertEquals(Drive.Input(x = 0.0, y = -1.0), WristPad.input(90.0, 0.0, 50.0))
        assertTrue(WristPad.input(0.0, -10.0, 50.0).x in 0.3..0.5)
        val across = WristPad.input(-40.0, -40.0, 50.0)
        assertTrue(abs(across.x - across.y) < 0.001 && across.x > 0.6)
        assertTrue(WristPad.input(1.0, 1.0, 0.0).isZero && WristPad.input(Double.NaN, 1.0, 50.0).isZero)
    }
    @Test fun crownTurnsOnlyWhileItMoves() {
        val crown = WristCrown()
        assertEquals(0.0, crown.turn(0.0), 0.0)
        crown.moved(0.01, 1.0); assertTrue(crown.turn(1.01) >= 0.4)
        for (i in 1..10) crown.moved(0.08, 1 + i * 0.05)
        assertEquals(1.0, crown.turn(1.6), 0.0)
        assertEquals(0.0, crown.turn(1.9), 0.0)
        crown.moved(-0.05, 2.0); assertTrue(crown.turn(2.1) < 0)
        crown.stop(); assertEquals(0.0, crown.turn(2.1), 0.0)
    }
    @Test fun obstacles() {
        fun duck(real: Boolean, change: (Live) -> Live): WristDuck =
            WristDuck(Duck(about().copy(mode = if (real) Mode.robot else Mode.sim, allowMotion = true), change(Live(online = true, control = Control(blocked = null)))))
        fun Live.control(change: (Control) -> Control) = copy(control = change(control))
        assertEquals("", duck(false) { it.control { c -> c.copy(armed = true) } }.why)
        assertEquals(WristDuck.Way.enable, duck(true) { it }.way)
        assertEquals(WristDuck.Way.resume, duck(false) { it.control { c -> c.copy(paused = true) } }.way)
        val visited = duck(true) { it.control { c -> c.copy(busy = true, guest = true, holder = "Ada") } }
        assertTrue(visited.why == "Ada has control" && visited.way == WristDuck.Way.takeBack)
        assertEquals(WristDuck.Way.getUp, duck(true) { it.control { c -> c.copy(blocked = "It has fallen over") } }.way)
        assertEquals(WristDuck.Way.care, duck(true) { it.control { c -> c.copy(blocked = "Not started") }.copy(readiness = Readiness(enabled = false)) }.way)
        assertEquals(WristDuck.Way.endGame, duck(true) { it.control { c -> c.copy(blocked = "Picked up") }.copy(games = listOf(GameName.ball)) }.way)
        assertEquals("No route", duck(true) { it.copy(online = false, error = "No route") }.why)
        assertEquals(-90.0, duck(true) { it.copy(head = listOf(0.0, 0.5, -PI / 2, 0.0)) }.yaw, 0.0)
    }
    @Test fun actionsComeFromTheDashboard() {
        val about = about()
        val settings = read("config.json", Settings)
        val live = Live(online = true, control = Control(blocked = null, armed = true), seat = false)
        val all = WristAction.all(Duck(about, live), settings)
        fun of(group: WristAction.Group) = all.filter { it.group == group }
        assertEquals(about.expressions.size, of(WristAction.Group.face).size)
        assertTrue(of(WristAction.Group.move).size == about.moves.size && of(WristAction.Group.sound).size == settings.sounds.size)
        assertTrue(all.any { it.label == "Sit down" } && all.none { it.label == "End game" })
        assertEquals(all.size, all.map { it.id }.toSet().size)
        assertEquals(settings.withPosture.size, of(WristAction.Group.face).count { it.question != null })
        // A simulated duck may play on any floor.
        assertTrue(all.none { it.group == WristAction.Group.game && it.question != null })
        val calm = WristAction.all(Duck(about.copy(mode = Mode.robot), live), settings).filter { it.group == WristAction.Group.game && it.question == null }
        assertEquals(DriveGame.all.filter { !it.walks }.map { it.label }, calm.map { it.label })
        val playing = Duck(about, live.copy(games = listOf(GameName.ball)))
        assertEquals(listOf("End game"), WristAction.all(playing, settings).filter { it.group == WristAction.Group.game }.map { it.label })
        assertTrue(all.none { it.fits(WristDuck(playing)) && !it.duringGames })
    }
    /** Google's Data Layer keeps the note on both devices, so the key must not be in it. */
    @Test fun theNoteNeverHoldsTheKey() {
        val pairing = WristPairing(TwoDevices.dashboard, "duck", Glance("Home", birds = emptyList()), grants = mapOf("messages" to Grant(listOf("openai"), Instant.now())))
        val note = WristWire.pack(WristNote(pairing)).decodeToString()
        assertFalse(TwoDevices.dashboard.token in note || "duck.example.com" in note)
        assertEquals(TwoDevices.dashboard.id, WristWire.open(WristNote, note.encodeToByteArray())?.board)
        assertFalse(TwoDevices.dashboard.token in pairing.toString())
        // None means "forget the key", so a message that only cannot be read must not pass for it.
        assertNull(WristWire.open(WristPairing, """{"dashboard":{"url":"nonsense"},"date":1}""".encodeToByteArray()))
        assertNull(WristWire.open(WristNote, """{"board":7,"date":1}""".encodeToByteArray()))
        assertNull(WristWire.open(WristNote, "{}".encodeToByteArray()))
    }
}

class WristTests {
    @Test fun walksWhileHeldAndStopsWithTheFinger() = alone {
        TwoDevices.with(this) { both ->
            both.start()
            assertTrue(both.watch.route == WristModel.Route.phone && both.watch.canWalk)
            both.watch.hold.pad(Drive.Input(x = 1.0))
            until { both.board.sent("drive").size > 3 }
            assertTrue(both.board.sent("drive").last()["x"].double == 1.0 && both.board.sent("release").isEmpty())
            both.watch.hold.pad(null)
            // At once, not after the phone's patience.
            assertFalse(both.drive.active)
            assertFalse(both.watch.hold.active)
            until { both.board.sent("release").size == 1 }
        }
    }
    /** The new key was lost on its way, and the phone already sends the new ducks. Stop would go to the old dashboard. */
    @Test fun asksForTheRightKeyWhenItsOwnIsForAnotherDashboard() = alone {
        TwoDevices.with(this, had = Dashboard.demo) { both ->
            both.start()
            assertEquals(TwoDevices.dashboard, both.saved)
            assertTrue(both.watch.route == WristModel.Route.phone && both.watch.duck != null)
        }
    }
    /** Until the right key is here, the old one is gone: only the phone knows where Stop belongs. */
    @Test fun stopNeverGoesToTheOldDashboard() = alone {
        val old = TwoDevices.dashboard.copy(token = "old", id = "9")
        TwoDevices.with(this, had = old) { both ->
            both.pipe.reachable = false
            both.watch.noted(WristNote(board = TwoDevices.dashboard.id))
            assertNull(both.saved)
            both.watch.stop()
            assertTrue(both.board.asked("/api/control/stop").isEmpty() && both.watch.notice?.bad == true)
            both.pipe.reachable = true
            both.start()
            assertTrue(both.saved == TwoDevices.dashboard && both.watch.route == WristModel.Route.phone)
            both.watch.stop()
            assertEquals(false, both.watch.notice?.bad)
        }
    }
    @Test fun letsGoWhenTheWatchFallsSilent() = alone {
        TwoDevices.with(this) { both ->
            both.start()
            both.watch.hold.pad(Drive.Input(x = 1.0))
            until { both.drive.active }
            both.pipe.mute = true
            val since = Clock.now()
            until(1.0) { !both.drive.active }
            assertTrue("${Clock.now() - since} s", Clock.now() - since < 0.45)
            // Only held up: the same press goes on.
            both.pipe.mute = false
            until(1.0) { both.drive.active }
            both.pipe.reachable = false
            until(1.0) { !both.watch.hold.active && !both.drive.active }
            assertEquals("Your phone is out of reach.", both.watch.hold.trouble)
        }
    }
    @Test fun stopEndsThePressEvenWhileTheFingerRests() = alone {
        TwoDevices.with(this) { both ->
            both.start()
            both.watch.hold.pad(Drive.Input(x = 1.0))
            until { both.drive.active }
            // Stop on the phone while the watch holds.
            both.flock.halt()
            delay(250)
            assertFalse(both.drive.active)
            both.watch.refresh()
            assertTrue(!both.watch.hold.active && both.watch.hold.trouble != null)
            both.watch.hold.pad(Drive.Input(x = 1.0))
            delay(150)
            assertFalse(both.drive.active)
            both.watch.hold.pad(null); both.watch.hold.pad(Drive.Input(x = 1.0))
            until(1.0) { both.drive.active }
            // Stop on the watch goes both ways at once.
            both.watch.stop()
            assertTrue(!both.drive.active && both.watch.notice?.bad == false)
            assertTrue(both.board.asked("/api/control/stop").isNotEmpty() && WristAsk.Stop in both.pipe.asked)
        }
    }
    @Test fun stopDoesNotWaitForASilentPhone() = alone {
        TwoDevices.with(this) { both ->
            both.start()
            both.pipe.mute = true
            val since = Clock.now()
            both.watch.stop()
            assertTrue(both.watch.notice?.bad == false && Clock.now() - since < 1)
            both.pipe.reachable = false; both.board.down = true
            assertTrue(both.watch.stop().bad)
            assertEquals(true, both.watch.notice?.bad)
        }
    }
    /** The app was started just for Stop, without internet, and does not know the phone yet. */
    @Test fun stopFollowsThePhoneAsSoonAsItIsFound() = alone {
        TwoDevices.with(this) { both ->
            both.start()
            both.board.down = true; both.pipe.reachable = false; both.pipe.finds = 0.3
            val answer = both.watch.stop()
            assertFalse(answer.text, answer.bad)
            assertTrue(WristAsk.Stop in both.pipe.asked)
        }
    }
    @Test fun saysWhyADuckCannotWalk() = alone {
        TwoDevices.with(this) { both ->
            both.board.change = { duck -> duck + ("control" to JSON.of(duck.getValue("control").fields!! + mapOf("armed" to JSON.of(false), "paused" to JSON.of(true)))) }
            both.start()
            assertTrue(!both.watch.canWalk && both.watch.obstacle == "Motion is off" && both.watch.way == WristDuck.Way.resume)
            both.watch.hold.pad(Drive.Input(x = 1.0))
            assertTrue(!both.watch.hold.active && both.board.sent("drive").isEmpty())
            both.watch.enable(keep = false)
            assertEquals(1, both.board.sent("arm").size)
        }
    }
    @Test fun actionsAndLooking() = alone {
        TwoDevices.with(this) { both ->
            both.start()
            until { both.watch.actions.isNotEmpty() }
            val chirp = both.watch.actions.first { it.group == WristAction.Group.sound }
            both.watch.run(chirp)
            assertTrue(both.board.sent("sound").size == 1 && both.watch.favourites == listOf(chirp))
            assertEquals("Done sound", both.watch.notice?.text)
            for (yaw in 0..400 step 10) both.watch.look(yaw = yaw.toDouble())
            until { both.board.sent("head").lastOrNull()?.get("yaw")?.double == 170.0 }
            // Wishes that were overtaken never travelled.
            assertTrue(both.board.sent("head").size < 5)
        }
    }
    @Test fun aloneWithoutThePhone() = alone {
        TwoDevices.with(this) { both ->
            both.pipe.reachable = false
            both.watch.refresh()
            assertTrue(both.watch.route == WristModel.Route.alone && both.watch.duck?.bird?.battery == 86 && !both.watch.canWalk)
            both.watch.tell("How are you?")
            until { !both.watch.asking }
            assertEquals("Finished look left, chirp", both.watch.talk.last().text)
            assertEquals("", both.board.asked("/api/chat/stream").last().body["peer"].string)
            both.board.down = true
            both.watch.refresh()
            assertEquals(WristModel.Route.offline, both.watch.route)
            both.board.down = false; both.board.status = 401
            both.watch.refresh()
            assertEquals(WristModel.Route.signedOut, both.watch.route)
        }
    }
    @Test fun theAgentMovesTheDuckThroughThePhone() = alone {
        TwoDevices.with(this) { both ->
            both.start()
            both.watch.tell("  Look left  ")
            assertTrue(both.watch.asking && both.watch.talk.last().question == "Look left")
            until { !both.watch.asking }
            assertTrue(both.flock.peer.isNotEmpty())
            assertEquals(both.flock.peer, both.board.asked("/api/chat/stream").last().body["peer"].string)
        }
    }
    @Test fun theKeyComesFromThePhoneAndGoesWithIt() = alone {
        TwoDevices.with(this, paired = false) { both ->
            assertEquals(WristModel.Route.unpaired, both.watch.route)
            both.start()
            assertTrue(both.saved == TwoDevices.dashboard && both.watch.route == WristModel.Route.phone && both.watch.dashboardName == "Home")
            assertEquals(86, Glance.saved()?.birds?.first()?.battery)
            var cleared = false
            both.watch.onGlance = { cleared = it.birds.isEmpty() }
            // The system hands over an old message again at the next start. It must not undo what came after it.
            val before = Instant.now().minusSeconds(3600)
            both.watch.paired(WristPairing(null, date = before))
            both.watch.noted(WristNote(board = null, date = before))
            assertEquals(TwoDevices.dashboard, both.saved)
            both.watch.paired(WristPairing(null))
            both.watch.paired(WristPairing(TwoDevices.dashboard, date = before))
            assertTrue(both.saved == null && both.watch.route == WristModel.Route.unpaired && both.watch.ducks.isEmpty() && Glance.saved() == null && cleared)
        }
    }
    /** The phone forgot its dashboard while the watch was off. */
    @Test fun aNoteIsEnoughToForgetTheKey() = alone {
        TwoDevices.with(this) { both ->
            both.watch.noted(WristNote(board = null))
            assertTrue(both.saved == null && both.watch.route == WristModel.Route.unpaired)
        }
    }
    @Test fun aNoteBringsNewsForTheWatchFace() = alone {
        TwoDevices.with(this) { both ->
            val bird = Glance.Bird(Duck((Packet.parse(fixture("flock.json")) as Packet.Flock).ducks[0]))
            val grant = mapOf("messages" to Grant(listOf("openai"), Instant.ofEpochSecond(5)))
            both.watch.noted(WristNote(TwoDevices.dashboard.id, Glance("Home", birds = listOf(bird)), grant))
            assertEquals(listOf(bird), Glance.saved()?.birds)
            assertEquals(grant, Consent(both.defaults).grants(at = TwoDevices.dashboard))
            assertEquals(TwoDevices.dashboard, both.saved)
        }
    }
    /** An app that is already open when the key arrives also learns how the agents are. */
    @Test fun agentsComeWithTheKey() = alone {
        TwoDevices.with(this, paired = false) { both ->
            both.connect()
            both.watch.open()
            until { both.watch.agents != null && both.watch.route == WristModel.Route.phone }
            assertNotNull(both.watch.thinker)
        }
    }
    @Test fun intentsOnTheWatchGoThroughThePhone() = alone {
        TwoDevices.with(this) { both ->
            both.start()
            Remote.phone = WristRemote(both.pipe)
            try {
                both.pipe.reachable = false; both.pipe.mute = true
                // Without the phone a step cannot be done, and it says so instead of trying a link of its own.
                assertTrue(failure { Remote.phone!!.run(listOf("look left"), null, false, within = -3.9) } is QuackError)
                assertTrue(both.board.sent("combo").isEmpty())
            } finally { Remote.phone = null }
        }
    }
}
