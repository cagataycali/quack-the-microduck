package technology.tiny.quack.kit

import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Both devices show the demo flock, and each app has one of its own inside. */
class WristDemoTests {
    private class Both(scope: CoroutineScope, scenes: List<String>) {
        val flock = Flock(API(Dashboard.demo, DemoTransport(seed = 3, scenes = scenes)), scope)
        val drive = Drive(flock)
        val pipe = WristFakePipe(WristRelay(WristRelay.Phone({ flock }, { drive }, { null }, { flock.show(it) }), scope))
        val watch = WristModel(scope, WristModel.Store({ Dashboard.demo }, {}, MemoryDefaults()))

        init { DemoTransport.painter = AwtPainter; Glance.clear(); watch.pipe = pipe }
        suspend fun start() {
            flock.start()
            TwoDevices.until(10.0) { flock.connection == Flock.Connection.open && flock.about.isNotEmpty() }
            watch.refresh()
        }
    }
    private fun both(vararg scenes: String, test: suspend (Both) -> Unit) = alone(40.0) {
        val both = Both(this, scenes.asList())
        try { both.start(); test(both) } finally { both.watch.close(); both.flock.stop(); Glance.clear() }
    }

    @Test fun theWatchUsesThePhonesFlock() = both("armed") { both ->
        assertEquals(WristModel.Route.phone, both.watch.route)
        val id = both.watch.duck!!.id
        assertTrue(both.flock.duck(id)!!.live.control.holding)
        // Over HTTP on a real dashboard. In a flock of its own the watch would release a duck that nobody shows.
        both.watch.release()
        TwoDevices.until(5.0) { !both.flock.duck(id)!!.live.control.holding }
    }
    @Test fun thePictureFitsIntoAMessage() = both { both ->
        val picture = both.watch.picture()
        assertTrue(picture.isNotEmpty())
        assertTrue(WristWire.pack(WristAnswer.Demo(200, picture)).size < WristWire.LIMIT)
    }
    @Test fun itAnswersThroughThePhoneAndAlone() = both { both ->
        for (near in listOf(true, false)) {
            both.pipe.reachable = near
            both.watch.tell("How are you?")
            TwoDevices.until(20.0) { !both.watch.asking }
            val last = both.watch.talk.last()
            assertFalse("near: $near", last.text.isEmpty())
            assertNull(last.trouble)
        }
    }
}
