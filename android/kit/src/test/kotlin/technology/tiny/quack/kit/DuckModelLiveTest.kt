package technology.tiny.quack.kit

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import technology.tiny.quack.kit.DuckModelTest.Companion.at

/** Everything the Duck tab reads and sends, against the real dashboard with a simulated duck. */
class DuckModelLiveTest {
    private val rest get() = DuckModelTest.duck.rest

    private suspend fun CoroutineScope.connected(body: suspend (Flock, String) -> Unit) {
        val flock = Flock(API(localDashboard()), this)
        flock.start()
        until("the link is open", 20.0, { flock.connection }) { flock.connection == Flock.Connection.open && flock.about.isNotEmpty() }
        val id = flock.about[0].id
        try { flock.rested(id); body(flock, id) } finally { flock.stop() }
    }
    /** A move may last a little longer than the dashboard's state says; then it asks to wait, and a person tries again. */
    private suspend fun play(pin: DrivePin, flock: Flock, id: String): String {
        val limit = Clock.now() + 30
        while (true) {
            until("$pin can be played", 20.0, { flock.duck(id)?.live?.control }) { flock.duck(id)?.let(pin::isAble) == true }
            try { return flock.send(pin.action, pin.parameters.fields.orEmpty()) { it.id == id && pin.isAble(it) } } catch (e: QuackError.Refused) {
                if (!e.words.startsWith("Wait ") || Clock.now() > limit) throw e
                delay(200)
            }
        }
    }

    /** The model that draws the duck and the server that moves it agree on joints, pose and beak. */
    @Test
    fun poseFollowsTheDuck() = alone {
        connected { flock, id ->
            fun pose() = DuckPose(flock.duck(id)!!.live, rest)
            // Until the first live state is here, the duck is drawn as it stands at rest.
            until("joints arrive", 20.0) { !flock.duck(id)?.live?.joints.isNullOrEmpty() && !pose().joints.contentEquals(rest) }
            val start = pose()
            assertEquals(15, start.joints.size)
            flock.send("mouth", mapOf("level" to 1), to = Duck::free)
            until("the beak opens", 20.0, { pose().joints[DuckModel.beak] }) { pose().joints[DuckModel.beak] > 0.3f }
            val open = pose()
            val duck = DuckModelTest.duck
            val beak = duck.bones.size - 1
            val points = duck.pieces.first { it.bone == beak }.positions
            val tip = List(points.size / 3) { points.at(it) }.minBy { it.z }
            assertTrue(duck.frames(open.joints)[beak](tip).z < duck.frames(rest)[beak](tip).z - 0.01f)
            // A walk with a turn moves it and turns it the same way.
            val drive = Drive(flock)
            drive.set(Drive.Input(x = 1.0, turn = 1.0), "test")
            until("it says that it walks", 20.0, { flock.duck(id)?.live?.move }) { flock.duck(id)!!.doings().any { it.kind == Doing.Kind.walk } }
            until("it has walked and turned", 20.0, { pose() }) { pose().heading > start.heading + 0.1f && pose().place.distance(start.place) > 0.05f }
            drive.set(Drive.Input.zero, "test")
            flock.halt()
        }
    }
    /** The favourites a new person starts with all work, one after the other. */
    @Test
    fun favourites() = alone {
        val settings = API(localDashboard()).settings()
        connected { flock, id ->
            val about = flock.about[0]
            val shown = DriveShelf(MemoryDefaults()).shown(about, settings.sounds)
            assertEquals(setOf(DrivePin.Kind.face, DrivePin.Kind.sound, DrivePin.Kind.move), shown.map { it.kind }.toSet())
            for (pin in shown) if (pin.warning(about, settings.withPosture) == null) {
                assertTrue(play(pin, flock, id).isNotEmpty())
                // The answer comes before the state that says it is busy.
                flock.nextState()
            }
            assertNotNull(DrivePin(DrivePin.Kind.face, settings.withPosture[0]).warning(about, settings.withPosture))
        }
    }
    @Test
    fun comboAndGameShowUp() = alone {
        val sound = API(localDashboard()).settings().sounds[0]
        connected { flock, id ->
            flock.nextState()
            play(DrivePin(DrivePin.Kind.combo, "Hello", listOf("look left", sound, "wait 1")), flock, id)
            until("the combination shows", 20.0, { flock.duck(id)?.doings() }) { flock.duck(id)!!.doings().any { it.kind == Doing.Kind.combo && it.detail.endsWith("of 3") && (it.progress ?: 0.0) > 0 } }
            until("it has ended", 20.0) { flock.duck(id)!!.free }
            flock.send("play", mapOf("name" to "ball", "on" to true, "alone" to true))
            until("the game shows", 20.0) { flock.duck(id)!!.doings().any { it.kind == Doing.Kind.game } }
            until("the room has a ball", 20.0) { flock.duck(id)!!.live.simRoom?.size == 4 }
            // The End button of the Duck tab.
            flock.send("play", mapOf("on" to false)) { it.live.online && it.live.games.isNotEmpty() }
            until("the game has ended", 20.0) { flock.duck(id)!!.live.games.isEmpty() }
        }
    }
    @Test
    fun agentsAndGlance() = alone {
        val api = API(localDashboard())
        val info = api.agents()
        val id = info.thinkers.keys.first()
        // Without a model nothing can think: the dashboard says so, and the app shows its words.
        assertFalse(info.model)
        assertFalse(info.thinkers.getValue(id).on)
        assertTrue(failure { api.set(info.thinkers.getValue(id).settings.copy(on = true), id) } is QuackError)
        connected { flock, duck ->
            until("the glance is complete", 20.0) { Glance.Bird(flock.duck(duck)!!).let { it.online && it.battery != null && it.mood.isNotEmpty() } }
        }
    }
}
