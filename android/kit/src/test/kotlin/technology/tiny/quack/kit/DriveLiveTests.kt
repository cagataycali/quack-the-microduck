package technology.tiny.quack.kit

import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs
import kotlin.math.hypot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reaches the real dashboard, but can cut the line or make this side go silent, like a phone that leaves the Wi-Fi or hangs. */
private class Line : Transport {
    private val open = CopyOnWriteArrayList<Socket>()
    @Volatile var isSilent = false
    override suspend fun data(request: URLRequest): HTTPAnswer = API.network.data(request)
    override fun lines(request: URLRequest): Flow<String> = API.network.lines(request)
    override fun socket(request: URLRequest): Socket {
        val real = API.network.socket(request)
        open += real
        return object : Socket by real { override suspend fun send(frame: SocketFrame) { if (!isSilent) real.send(frame) } }
    }
    fun cut() = open.forEach { it.close() }
}

/** Everything the Drive screen sends, against the real server of the repository with its simulated duck. */
class DriveLiveTests {
    private val forward = Drive.Input(x = 1.0)

    /** A connected phone that may move a standing duck. */
    private suspend fun CoroutineScope.phone(line: Line = Line(), body: suspend (Flock, () -> Duck) -> Unit) {
        val flock = Flock(API(localDashboard(), line), this)
        flock.start()
        try {
            until("the link is open", 20.0) { flock.connection == Flock.Connection.open && flock.about.isNotEmpty() }
            val id = flock.about[0].id
            val duck = { flock.duck(id)!! }
            flock.rested(id)
            if (duck().games.isNotEmpty()) flock.send("play", mapOf("on" to false)) { true }
            if (duck().seat == true) flock.send("seat", mapOf("name" to "stand"))
            until("the duck stands and is free", 20.0, now = { duck().live.copy(joints = null) }) { duck().let { it.free && it.canWalk && it.policy == "stand" } }
            body(flock, duck)
        } finally { flock.stop() }
    }
    private fun moves(duck: Duck): Boolean = duck.move?.applied?.any { abs(it) > 0.001 } == true
    private fun place(duck: Duck): List<Double> = duck.simPose ?: emptyList()
    private fun far(a: List<Double>, b: List<Double>): Double =
        if (a.size == 3 && b.size == 3) hypot(a[0] - b[0], a[1] - b[1]) + abs(a[2] - b[2]) else Double.POSITIVE_INFINITY
    /**
     * Checks how long something takes. The limits leave room for a busy computer: usually it is 0.1 s after letting go and
     * 0.4 s after a lost link.
     */
    private suspend fun within(limit: Double, what: String, met: () -> Boolean) {
        val from = Clock.now()
        until(what, met = met)
        val took = Clock.now() - from
        assertTrue("It took $took s until $what", took < limit)
    }
    /** Lets some time pass, to see that nothing happens. */
    private suspend fun Flock.pass(states: Int) = repeat(states) { nextState() }
    /** The dashboard takes one command of a kind in so many milliseconds. */
    private suspend fun rest(ms: Long) = delay(ms)

    // Letting go

    @Test fun everyWayWalksAndLettingGoStopsAtOnce() = alone {
        phone { flock, duck ->
            val drive = Drive(flock, speed = 0.3)
            val ways = listOf(
                Triple(forward, 0, 1), Triple(Drive.Input(x = -1.0), 0, -1), Triple(Drive.Input(y = 1.0), 1, 1), Triple(Drive.Input(y = -1.0), 1, -1),
                Triple(Drive.Input(turn = 1.0), 2, 1), Triple(Drive.Input(turn = -1.0), 2, -1),
            )
            for ((input, axis, sign) in ways) {
                val before = place(duck())
                drive.set(input, "stick")
                until("it walks as asked: $input", now = { "${duck().move} ${drive.trouble}" }) { (duck().move?.applied?.get(axis) ?: 0.0) * sign > 0.05 }
                assertTrue(duck().control.driving)
                until("it gets somewhere") { far(place(duck()), before) > 0.02 }
                drive.set(Drive.Input.zero, "stick")
                assertFalse(drive.active)
                within(1.0, "it stands after letting go") { !moves(duck()) && !duck().control.driving }
                // And it stays there.
                val rest = place(duck())
                flock.pass(5)
                assertTrue(far(place(duck()), rest) < 0.005)
            }
            // The speed is the one asked for.
            drive.speed = 0.2
            drive.set(forward, "stick")
            until("it walks at the speed asked for", now = { duck().move }) { abs((duck().move?.applied?.get(0) ?: 0.0) - 0.2) < 0.011 }
            drive.release()
            until("it stands") { !moves(duck()) }
            assertNull(drive.trouble)
        }
    }
    @Test fun losingTheLinkStopsTheDuck() = alone {
        val line = Line()
        phone { watcher, _ ->
            phone(line) { flock, duck ->
                val drive = Drive(flock)
                val seen = { watcher.duck(duck().id)!! }
                val id = duck().id
                drive.set(forward, "stick")
                until("it walks") { moves(seen()) }
                line.cut()
                within(1.5, "it stands after the link broke") { watcher.duck(id)!!.let { !moves(it) && !it.control.driving } }
                until("the drive ends") { !drive.active }
                // The link comes back by itself; the thumb that never let go does not start it again.
                until("the link is back", 20.0) { flock.connection == Flock.Connection.open && flock.duck(id)?.ready == true }
                drive.set(forward, "stick")
                flock.pass(6)
                assertTrue(!drive.active && !moves(seen()))
                drive.set(Drive.Input.zero, "stick"); drive.set(forward, "stick")
                until("it walks again") { moves(seen()) }
                drive.release()
                until("it stands") { !moves(seen()) }
            }
        }
    }
    @Test fun aPhoneThatHangsStopsTheDuck() = alone {
        val line = Line()
        phone { watcher, _ ->
            phone(line) { flock, duck ->
                val drive = Drive(flock)
                val seen = { watcher.duck(duck().id)!! }
                drive.set(forward, "stick")
                until("it walks") { moves(seen()) }
                // The line stays open, but nothing leaves the phone any more.
                line.isSilent = true
                within(1.5, "it stands after the phone went silent") { !moves(seen()) && !seen().control.driving }
                // Back again, the old hold is over: the dashboard gave the controls a new number.
                line.isSilent = false
                until("the drive ends") { !drive.active }
                flock.pass(5)
                assertFalse(moves(seen()))
            }
        }
    }
    @Test fun closingTheAppStopsTheDuck() = alone {
        phone { watcher, _ ->
            phone { flock, duck ->
                val drive = Drive(flock)
                val id = duck().id
                drive.set(Drive.Input(turn = 1.0), "stick")
                until("it turns") { moves(watcher.duck(id)!!) }
                flock.stop()
                assertFalse(drive.active)
                within(1.5, "it stands after the app closed") { !moves(watcher.duck(id)!!) }
            }
        }
    }

    // Stop

    @Test fun stopEndsDrivingAndTheStickMustRest() = alone {
        phone { flock, duck ->
            val drive = Drive(flock)
            drive.set(forward, "stick")
            until("it walks") { moves(duck()) }
            val said = flock.halt()
            assertTrue(said, "stopped" in said && !drive.active)
            until("it stands and is paused") { !moves(duck()) && duck().control.paused }
            drive.set(forward, "stick")
            assertFalse("the thumb is still down", drive.active)
            val notice = DriveNotice.all(flock.targets).first()
            assertTrue("$notice", notice.reason == "Controls paused" && notice.way == DriveNotice.Way.enable && !notice.asksFirst && notice.detail.isNotEmpty())
            // The Resume button.
            flock.enable()
            assertTrue(duck().ready && DriveNotice.all(flock.targets).isEmpty())
            drive.set(Drive.Input.zero, "stick"); drive.set(forward, "stick")
            until("it walks again") { moves(duck()) }
            drive.release()
        }
    }
    @Test fun stopFromAnotherScreenEndsTheHold() = alone {
        phone { other, _ ->
            phone { flock, duck ->
                val drive = Drive(flock)
                drive.set(forward, "stick")
                until("it walks") { moves(duck()) }
                other.halt()
                until("the hold ends") { !drive.active && !moves(duck()) }
                assertNotNull(drive.trouble)
            }
        }
    }
    @Test fun aRefusedDriveEnds() = alone {
        phone { other, _ ->
            phone { flock, duck ->
                val first = Drive(other)
                val second = Drive(flock)
                first.set(Drive.Input(turn = 1.0), "stick")
                until("it turns") { moves(duck()) }
                second.set(forward, "stick")
                until("the second drive ends") { !second.active }
                assertEquals("Another tab is driving", second.trouble)
                first.release()
                until("it stands") { !moves(duck()) }
            }
        }
    }
    @Test fun aShortStepEndsByItself() = alone {
        phone { flock, duck ->
            val before = place(duck())
            flock.send("combo", mapOf("steps" to listOf("walk forward 1")), to = Duck::free)
            until("the step runs") { duck().control.combo != null }
            until("the step is over", 20.0) { duck().control.combo == null && !moves(duck()) }
            assertTrue(far(place(duck()), before) > 0.1)
        }
    }

    // Head, body, voice and light

    @Test fun headBodyAndBeak() = alone {
        phone { flock, duck ->
            val reach = flock.api.settings().reach
            fun yaw() = DriveLook(duck().head, reach).yaw
            var look = DriveLook(duck().head, reach)
            repeat(5) { look = look.move(right = -1.0, up = -1.0, seconds = 0.05, within = reach) }
            assertTrue(look.yaw > 0 && look.pitch > 0)
            val problems = mutableListOf<Exception>()
            val dial = DriveDial<DriveLook>(this, failed = { problems += it }) { flock.send("head", it.params(), to = Duck::free) }
            for (i in 0 until 12) { dial.change(look.copy(yaw = look.yaw * i / 11)); delay(20) }
            until("the head is where the thumb left it", now = { "${yaw()} and not ${look.yaw}, $problems" }) { abs(yaw() - look.yaw) <= 2 && dial.held == null }
            assertTrue("$problems", problems.isEmpty())
            flock.send("aim", mapOf("x" to 0.5, "y" to -0.5, "aspect" to 1.33), to = Duck::free)
            until("the head turns to the point") { yaw() < look.yaw - 5 }
            // The head may move while it walks.
            val drive = Drive(flock)
            drive.set(forward, "stick")
            until("it walks") { moves(duck()) }
            flock.send("head", DriveLook().params(), to = Duck::free)
            assertTrue(drive.active)
            drive.release()
            until("it no longer drives") { !duck().control.driving }

            val low = reach.body("height").start
            flock.send("pose", mapOf("height" to low, "roll" to 5, "pitch" to -5), to = Duck::free)
            until("the body leans", now = { duck().stance }) { duck().stance.let { it.height == low && it.roll == 5.0 && it.pitch == -5.0 } }
            flock.send("mouth", mapOf("level" to 0.6), to = Duck::free)
            until("the beak is open", now = { duck().stance }) { duck().stance.open == 0.6 }
            flock.send("pose", mapOf("height" to 0, "roll" to 0, "pitch" to 0), to = Duck::free)
            flock.send("mouth", mapOf("level" to 0), to = Duck::free)
            until("it stands as before", now = { duck().stance }) { duck().stance == Stance() }
        }
    }
    @Test fun soundsLightAndVolume() = alone {
        phone { flock, duck ->
            val settings = flock.api.settings()
            fun cue() = duck().cue?.get(0)?.int ?: 0
            assertTrue(settings.sounds.isNotEmpty() && settings.lights.isNotEmpty())
            for (sound in settings.sounds.filter { it != "wheee" }) {
                val before = cue()
                flock.send("sound", mapOf("name" to sound))
                until("$sound is heard") { cue() > before }
                val path = duck().cue!![1].string!!
                assertTrue(path, sound in path)
                assertTrue(flock.api.data(path).size > 1000)
                rest(370)
            }
            // Held: told again and again, then let go. One ride is one sound.
            val before = cue()
            repeat(5) { flock.send("sound", mapOf("name" to "wheee", "on" to true)); rest(110) }
            flock.send("sound", mapOf("name" to "wheee", "on" to false))
            flock.nextState()
            assertEquals(before + 1, cue())

            settings.lights.forEachIndexed { i, light ->
                val level = (i + 1) / 10.0
                flock.send("light", mapOf("on" to true, "name" to light, "level" to level))
                until("the light is $light", now = { duck().light }) { duck().light == Light(true, light, level) }
                rest(60)
            }
            flock.send("light", mapOf("on" to false, "name" to "white", "level" to 1))
            until("the light is off") { duck().light?.on == false }
            flock.send("volume", mapOf("level" to 0.4))
            until("it is quieter", now = { duck().volume }) { duck().volume == 40.0 }
            rest(60)
            flock.send("volume", mapOf("level" to 0.7))
        }
    }

    // Faces, moves, posture, combos and games

    @Test fun facesMovesAndPosture() = alone {
        phone { flock, duck ->
            val settings = flock.api.settings()
            val face = duck().expressions.first { it !in settings.withPosture }
            val move = duck().moves.first()
            flock.send("express", mapOf("name" to face), to = Duck::free)
            until("it shows $face") { duck().control.effect == face }
            until("$face is over", 30.0) { duck().free && duck().policy == "stand" }
            flock.send("move", mapOf("name" to move.name))
            until("it does ${move.name}") { duck().control.effect == move.name }
            until("${move.name} is over", 30.0) { duck().free && duck().policy == "stand" }
            flock.send("seat", mapOf("name" to "sit"), to = Duck::free)
            until("it sits", 20.0) { duck().seat == true && duck().ready }
            assertFalse(duck().canWalk)
            rest(400)
            flock.send("seat", mapOf("name" to "stand"), to = Duck::free)
            until("it stands", 20.0) { duck().seat == false && duck().canWalk }
            rest(1500)
            assertTrue("a simulated duck takes no photos", failure { flock.send("photo", to = Duck::free) } is QuackError.Refused)
        }
    }
    @Test fun aComboShowsItsProgressAndStopEndsIt() = alone {
        phone { flock, duck ->
            val combo = DriveCombo(steps = listOf("look left", "wait 1"), times = 2).add(duck().moves.first().name)
            assertEquals(6, combo.all.size)
            flock.send("combo", mapOf("steps" to DriveCombo(steps = listOf("look left", "look right"), times = 2).all), to = Duck::free)
            until("four steps run") { duck().control.combo?.steps?.size == 4 }
            until("the third step runs") { duck().control.combo?.at == 2 }
            until("the combo is over", 20.0) { duck().control.combo == null && duck().ready }
            rest(360)
            // Every basic step is one the dashboard knows.
            for (step in DriveCombo.basics.flatMap { it.steps }) {
                flock.send("combo", mapOf("steps" to listOf(step)), to = Duck::free)
                // The answer comes before the state that shows it.
                flock.pass(2)
                until("$step is over", 30.0) { duck().control.combo == null && duck().ready }
                rest(360)
            }
            flock.send("combo", mapOf("steps" to listOf("walk forward 5")), to = Duck::canWalk)
            until("it walks") { moves(duck()) }
            flock.halt()
            until("the combo ends with Stop") { duck().control.combo == null && !moves(duck()) }
        }
    }
    @Test fun gamesStartSpeakAndEnd() = alone {
        phone { flock, duck ->
            for (game in DriveGame.all.filter { !it.real }) {
                assertTrue(game.canStart(duck()))
                flock.send("play", mapOf("name" to game.name, "on" to true, "alone" to game.alone), to = game::canStart)
                until("${game.label} runs", now = { duck().play }) { game.runs(duck()) && DriveGame.news(duck()).isNotEmpty() }
                assertTrue(!game.canStart(duck()) && !duck().free)
                flock.send("play", mapOf("on" to false)) { it.live.games.isNotEmpty() }
                until("${game.label} ends") { duck().games.isEmpty() }
                rest(400)
            }
            // Never offered here: a simulated duck refuses it, and then this server cannot start or end any other game.
            assertTrue(DriveGame.all.filter { it.real }.none { it.canStart(duck()) })
            // Stop ends a game too.
            flock.send("play", mapOf("name" to "solo", "on" to true, "alone" to true))
            until("it wanders") { duck().games == listOf(GameName.solo) }
            flock.halt()
            until("the game ends with Stop") { duck().games.isEmpty() && !moves(duck()) }
        }
    }

    // Camera

    @Test fun theCameraSaysWhenThereIsNoPicture() = alone {
        val api = API(localDashboard())
        val socket = api.socket("/ws/video", mapOf("duck" to ""))
        val why = failure { socket.send(SocketFrame.Text("next")); socket.receive() }
        assertEquals("a simulated duck has no camera", 1013, (why as SocketClosed).code)
        val feed = VideoFeed("duck", api, this, VideoFeed.Timing(gone = 2.2))
        val view = launch { feed.hold() }
        until("the feed gives up", 20.0) { feed.state == VideoFeed.State.gone }
        assertNull(feed.frame)
        view.cancel()
    }
}
