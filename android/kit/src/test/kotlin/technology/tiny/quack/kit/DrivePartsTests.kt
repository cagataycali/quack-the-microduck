package technology.tiny.quack.kit

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GamepadTests {
    @Test fun restsFirst() {
        val gate = GamepadGate()
        val push = Drive.Input(x = 1.0)
        assertTrue("held when it was plugged in", gate.pass(push, enabled = true).isZero)
        assertTrue(gate.pass(Drive.Input.zero, enabled = true).isZero)
        assertEquals(push, gate.pass(push, enabled = true))
        assertTrue("a sheet opened", gate.pass(push, enabled = false).isZero)
        assertTrue("and closed with the stick still held", gate.pass(push, enabled = true).isZero)
        gate.pass(Drive.Input.zero, enabled = true)
        assertEquals(push, gate.pass(push, enabled = true))
        val stop = GamepadPress()
        assertEquals(listOf(true, false, false, true), listOf(true, true, false, true).map { stop(it) })
    }
    @Test fun keys() {
        assertEquals(Drive.Input(x = 1.0, turn = 1.0), GamepadKey.input(setOf(GamepadKey.forward, GamepadKey.turnLeft)))
        assertTrue(GamepadKey.input(setOf(GamepadKey.forward, GamepadKey.back)).isZero)
        assertEquals(Drive.Input(x = -1.0, y = -1.0), GamepadKey.input(setOf(GamepadKey.stepRight, GamepadKey.back)))
    }
    @Test fun stick() {
        val stick = GamepadStick()
        val rest = GamepadStick.Tilt(0.0, 0.0)
        assertEquals(rest, stick.shape(right = 0.1, up = 0.1))
        assertEquals(GamepadStick.Tilt(0.0, 1.0), stick.shape(right = 0.0, up = 1.0))
        assertEquals("almost straight is straight", GamepadStick.Tilt(0.0, stick.shape(right = 0.0, up = hypot(0.12, 0.95)).up), stick.shape(right = 0.12, up = 0.95))
        val corner = stick.shape(right = 1.0, up = -1.0)
        assertTrue(abs(hypot(corner.right, corner.up) - 1) < 0.01 && corner.up < 0)
        assertTrue(stick.shape(0.5) > 0 && stick.shape(0.5) < 0.5 && stick.shape(-1.0) == -1.0 && stick.shape(0.1) == 0.0)
        assertEquals(rest, stick.shape(right = Double.NaN, up = 0.0))
    }
    @Test fun look() {
        val reach = Reach.usual
        var look = DriveLook(listOf(0.0, 0.1745, -0.3491, 0.0), reach)
        assertTrue(look.pitch == 10.0 && look.yaw == -20.0)
        look = look.move(right = 1.0, up = 1.0, seconds = 0.1, within = reach)
        assertTrue("right and up", look.yaw < -20 && look.pitch < 10)
        look = look.move(right = -1.0, up = -1.0, seconds = 100.0, within = reach)
        assertTrue(look.yaw == 170.0 && look.pitch == 90.0)
        assertNull(look.params()["alpha"])
        assertEquals(0.4, look.params(alpha = 0.4)["alpha"]?.double)
        assertEquals(170.0, look.params()["yaw"]?.double)
        assertEquals(DriveLook(), DriveLook(null, reach))
    }
}

/** A clock that only moves when a test moves it, so a slow computer changes nothing. */
private class HandClock {
    var now = Duration.ZERO; private set
    private val sleepers = mutableListOf<Pair<Duration, CompletableDeferred<Unit>>>()
    suspend fun sleep(time: Duration) {
        val one = now + time to CompletableDeferred<Unit>()
        sleepers += one
        try { one.second.await() } finally { sleepers.remove(one) }
    }
    suspend fun pass(time: Duration) {
        val end = now + time
        settle()
        while (true) {
            val next = sleepers.minByOrNull { it.first }?.takeIf { it.first <= end } ?: break
            sleepers.remove(next)
            now = next.first
            next.second.complete(Unit)
            settle()
        }
        now = end
    }
    /** Lets everything that can run now run on this thread. */
    private suspend fun settle() = repeat(30) { yield() }
}

class DialTests {
    @Test fun atMostOneIn70MillisecondsAndAlwaysTheLast() = alone {
        val clock = HandClock()
        val got = mutableListOf<Pair<Int, Duration>>()
        var together = 0
        val dial = DriveDial<Int>(this, linger = 120.milliseconds) {
            together += 1; assertEquals(1, together)
            clock.sleep(10.milliseconds)
            got += it to clock.now; together -= 1
        }
        dial.wait = clock::sleep
        for (i in 1..40) { dial.change(i); clock.pass(5.milliseconds) }
        assertEquals(40, dial.held)
        clock.pass(60.milliseconds)
        // 10 ms on the way and 70 ms of rest: every 80 ms one, and the last value although nothing followed it.
        assertEquals(listOf(10, 90, 170, 250).map { it.milliseconds }, got.map { it.second })
        assertTrue(got.first().first == 1 && got.last().first == 40)
        assertEquals(40, dial.held)
        clock.pass(60.milliseconds)
        assertNull(dial.held)
        // It starts again after a pause.
        clock.pass(200.milliseconds)
        dial.change(7)
        clock.pass(20.milliseconds)
        assertTrue(got.size == 5 && got.last().first == 7)
        clock.pass(60.seconds)
    }
    @Test fun aRefusalIsSaidOnce() = alone {
        val clock = HandClock()
        var said = 0
        var tries = 0
        val dial = DriveDial<Int>(this, failed = { said += 1 }) { tries += 1; throw QuackError.Refused("no") }
        dial.wait = clock::sleep
        dial.change(1); dial.change(2)
        clock.pass(200.milliseconds)
        assertTrue("said $said, tried $tries", said == 1 && tries == 1 && dial.held == null)
        dial.change(3)
        clock.pass(200.milliseconds)
        assertTrue(said == 2 && tries == 2)
        dial.change(4); dial.drop()
        clock.pass(200.milliseconds)
        assertTrue(tries == 2 && dial.held == null)
        clock.pass(60.seconds)
    }
}

class DriveGridTests {
    @Test fun everyDuckIsInSight() {
        // An upright phone, the room between the bar at the top and a notice; a phone held sideways; a tablet.
        for ((width, height) in listOf(362.0 to 208.0, 362.0 to 270.0, 404.0 to 170.0, 992.0 to 700.0)) for (count in 1..6) {
            val grid = DriveGrid.fit(count, width, height)
            val rows = (count + grid.columns - 1) / grid.columns
            assertTrue(!grid.scrolls && grid.width >= 96)
            assertTrue(grid.width * grid.columns + 8 * (grid.columns - 1) <= width + 0.01)
            assertTrue(grid.height * rows + 8 * (rows - 1) <= height + 0.01)
        }
        assertEquals(2, DriveGrid.fit(2, 362.0, 208.0).columns)
        assertEquals(1, DriveGrid.fit(2, 300.0, 600.0).columns)
        assertEquals("one row, though two would be a little bigger", 3, DriveGrid.fit(3, 362.0, 208.0).columns)
    }
    @Test fun manyDucksScroll() {
        val grid = DriveGrid.fit(12, 362.0, 208.0)
        assertTrue(grid.scrolls && grid.columns == 3 && grid.width >= 96)
        assertTrue(DriveGrid.fit(3, 0.0, 0.0).width > 0)
    }
}

class NoticeTests {
    private fun duck(id: String = "a", real: Boolean = true, motion: Boolean = true, control: Control = Control(), change: (Live) -> Live = { it }): Duck {
        val live = Live(online = true, control = control, safety = Safety(false, false, false), readiness = Readiness(homed = true, enabled = true, sitting = false))
        return Duck(About(id, id.uppercase(), mode = if (real) Mode.robot else Mode.sim, allowMotion = motion), change(live))
    }
    private fun only(duck: Duck): DriveNotice = DriveNotice.all(listOf(duck)).single()
    private fun blocked(why: String, change: (Live) -> Live) = duck(control = Control(blocked = why), change = change)

    @Test fun eachReasonHasItsWayOut() {
        assertTrue(DriveNotice.all(listOf(duck(control = Control(armed = true)))).isEmpty())
        val off = only(duck())
        assertTrue(off.way == DriveNotice.Way.enable && off.asksFirst)
        val paused = only(duck(real = false, control = Control(paused = true, pauseReason = "operator pressed Stop")))
        assertTrue(paused.reason == "Controls paused" && paused.detail == "operator pressed Stop" && !paused.asksFirst)
        assertEquals(DriveNotice.Way.takeOver, only(duck(control = Control(busy = true))).way)
        val friend = only(duck(control = Control(busy = true, guest = true, holder = "Ada")))
        assertTrue(friend.way == DriveNotice.Way.takeBack && friend.reason == "Ada has control")
        assertEquals(DriveNotice.Way.getUp, only(blocked("It has fallen over") { it.copy(safety = it.safety!!.copy(fallen = true)) }).way)
        assertEquals(DriveNotice.Way.start, only(blocked("Press Start") { it.copy(readiness = it.readiness.copy(homed = false)) }).way)
        assertEquals(DriveNotice.Way.openCare, only(blocked("Start it on its Care page.") { it.copy(readiness = it.readiness.copy(enabled = false)) }).way)
        assertEquals(DriveNotice.Way.endGame, only(blocked("Wander is running. End it first.") { it.copy(games = listOf(GameName.solo)) }).way)
        assertNull(only(duck(control = Control(blocked = "The robot is off", busy = true)) { it.copy(online = false) }).way)
        val watched = duck(motion = false, control = Control(blocked = "Monitoring only. Motion is off for this duck.")) { it.copy(safety = it.safety!!.copy(fallen = true)) }
        assertNull(only(watched).way)
    }
    @Test fun sameReasonIsSaidOnce() {
        val all = DriveNotice.all(listOf(duck("a"), duck("b", control = Control(busy = true)), duck("c"), duck("d", control = Control(armed = true))))
        assertEquals(listOf(listOf("a", "c"), listOf("b")), all.map { notice -> notice.ducks.map { it.id } })
    }
}

class GameTests {
    @Test fun news() {
        val play = json("ball" to mapOf("alone" to true, "phase" to "approach", "at" to null, "target" to listOf(3, 4), "kicks" to 1), "solo" to json())
        val duck = Duck(About("a", "A"), Live(games = listOf(GameName.ball, GameName.solo), play = play))
        assertEquals(listOf("Approach · 5.00 m away · 1 kick", ""), DriveGame.news(duck).map { it.detail })
        assertEquals(listOf("Play ball", "Wander"), DriveGame.all.filter { it.runs(duck) }.map { it.label })
        assertTrue("the controls are off", DriveGame.all.none { it.canStart(duck) })
    }
}

class ShelfTests {
    @Test fun combo() {
        var c = DriveCombo(steps = listOf("a", "b", "c", "d"), times = 3)
        c = c.move(0, 2)
        assertTrue(c.steps == listOf("b", "c", "a", "d") && c.all.size == 12)
        c = c.move(3, 0)
        assertEquals(listOf("d", "b", "c", "a"), c.steps)
        assertEquals(c, c.move(0, 4))
        assertEquals(4, c.add("  ").steps.size)
        repeat(100) { c = c.add("wait 1") }
        assertTrue(c.steps.size == DriveCombo.MOST && c.times == 1 && c.all.size == DriveCombo.MOST)
        assertEquals(listOf("b"), DriveCombo(steps = listOf("a", "b")).remove(0).steps)
    }
    @Test fun pinsAndCombosStay() {
        val store = MemoryDefaults()
        val shelf = DriveShelf(store)
        val shown = DriveShelf.usual(faces = listOf("f1", "f2"), moves = listOf("m1"), sounds = listOf("s1"))
        val face = DrivePin(DrivePin.Kind.face, "f1")
        assertTrue(shelf.pins == null && shelf.isPinned(face, shown))
        shelf.toggle(face, shown)
        assertEquals(listOf("f2", "s1", "m1"), shelf.pins?.map { it.name })
        assertFalse(shelf.isPinned(face, shown))
        shelf.save(DriveCombo("Hello", listOf("f1", "s1"))); shelf.save(DriveCombo("hello", listOf("s1")))
        assertEquals(listOf("s1"), shelf.combos.single().steps)
        shelf.toggle(DrivePin(DrivePin.Kind.combo, "hello", listOf("s1")), shown)
        val again = DriveShelf(store)
        assertTrue(again.combos == shelf.combos && again.pins?.size == 4)
        again.remove(again.combos[0])
        assertTrue(again.combos.isEmpty() && again.pins?.size == 3)
        assertNotEquals(again.pins, shelf.pins)
    }
}
