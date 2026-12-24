package technology.tiny.quack.kit

import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveTests {
    private val forward = Drive.Input(x = 1.0)
    private suspend fun ScriptedFlock.drives(times: Int = 1) = until("$times drive packets left", now = { socket.sent }) { socket.packets("drive").size >= times }

    @Test fun walksWhileHeldAndLetsGo() = scripted { s ->
        val drive = Drive(s.flock, speed = 0.3)
        drive.set(forward, "stick")
        drive.set(Drive.Input(turn = -0.5), "turn")
        s.drives(3)
        assertTrue(drive.active)
        val last = s.socket.packets("drive").last()
        assertEquals(listOf(1.0, -0.5, 0.3), listOf(last["x"].double, last["turn"].double, last["speed"].double))
        assertEquals(false, last["camera"].bool)
        // One thumb up: the other keeps going.
        drive.set(Drive.Input.zero, "stick")
        assertTrue(drive.active)
        until("only the turn is left") { s.socket.packets("drive").last()["x"].double == 0.0 }
        drive.set(Drive.Input.zero, "turn")
        assertFalse(drive.active)
        until("the release left") { s.socket.packets("release").size == 1 }
        // Nothing may follow the release.
        val sent = s.socket.sent.size
        s.pass(5)
        assertEquals(sent, s.socket.sent.size)
        assertEquals(1, s.socket.packets("release").size)
        assertTrue("release" in s.socket.sent.last())
    }
    @Test fun afterStopAHeldStickMustRestFirst() = scripted { s ->
        val drive = Drive(s.flock)
        drive.set(forward, "stick")
        s.drives()
        s.flock.show("duck")
        assertFalse(drive.active)
        drive.set(Drive.Input(x = 0.9), "stick")
        assertTrue(!drive.active && drive.total.isZero)
        drive.set(Drive.Input.zero, "stick")
        drive.set(Drive.Input(x = 0.9), "stick")
        assertTrue(drive.active)
        drive.release()
    }
    @Test fun endsWhenTheControlsChange() = scripted { s ->
        val drive = Drive(s.flock)
        drive.set(forward, "stick")
        s.drives()
        s.ducks = mapOf("duck" to ScriptedFlock.duck(epoch = 2))
        until("the drive ends") { !drive.active }
        assertTrue("changed" in drive.trouble!!)
    }
    /** Somebody removes the duck that is driven. The screen then shows the others, and none of them may walk off. */
    @Test fun endsWhenOtherDucksTakeItsPlace() = scripted(mapOf("a" to ScriptedFlock.duck(), "b" to ScriptedFlock.duck())) { s ->
        val drive = Drive(s.flock)
        s.flock.show("a")
        drive.set(forward, "stick")
        s.drives()
        s.ducks -= "a"
        until("the drive ends") { !drive.active }
        assertTrue("changed" in drive.trouble!!)
        until("the release left") { s.socket.packets("release").isNotEmpty() }
        assertTrue(s.socket.packets("drive").all { it["to"].fields!!.keys == setOf("a") })
    }
    @Test fun aDuckThatJoinsDoesNotWalkOff() = scripted { s ->
        val drive = Drive(s.flock)
        drive.set(forward, "stick")
        s.drives()
        s.ducks += "new" to ScriptedFlock.duck()
        until("the drive ends") { !drive.active }
        assertTrue(s.socket.packets("drive").none { "new" in it["to"].fields!! })
    }
    @Test fun endsWhenTheDashboardRefuses() = scripted { s ->
        val drive = Drive(s.flock)
        drive.set(forward, "stick")
        s.drives()
        s.socket.say("""{"type":"error","id":"","message":"Another tab is driving"}""")
        until("the drive ends") { !drive.active }
        assertEquals("Another tab is driving", drive.trouble)
        // A refusal while nothing is held is nobody's business.
        drive.set(Drive.Input.zero, "stick")
        s.socket.say("""{"type":"error","id":"","message":"Late"}""")
        s.pass(2)
        assertEquals("Another tab is driving", drive.trouble)
    }
    @Test fun endsWhenTheLinkBreaks() = scripted { s ->
        val drive = Drive(s.flock)
        drive.set(forward, "stick")
        assertTrue(drive.active)
        s.socket.end(1006)
        until("the drive ends") { !drive.active }
    }
    @Test fun doesNotStartWhenSittingOrOff() = scripted(mapOf("duck" to ScriptedFlock.duck(seat = true))) { s ->
        val drive = Drive(s.flock)
        drive.set(forward, "stick")
        until("the drive ends") { !drive.active }
        assertNotNull(drive.trouble)
        s.ducks = mapOf("duck" to ScriptedFlock.duck(armed = false))
        until("motion is off") { s.flock.duck("duck")?.live?.control?.armed == false }
        drive.set(Drive.Input.zero, "stick"); drive.set(forward, "stick")
        until("the drive ends") { !drive.active }
        assertEquals("Switch motion on first.", drive.trouble)
        s.pass(2)
        assertTrue(s.socket.packets("drive").isEmpty())
    }
    /** A dashboard where motion is one switch for everybody says who else moves the duck, even when nobody does. */
    @Test fun onlyOlderDashboardsHaveSomethingToTakeOver() {
        val now = Control.read(JSON.parse("""{"armed":true,"paused":false,"holding":true,"keep":true,"busy":false,"holder":null,"by":null}""")!!)!!
        assertTrue(now.shared && now.armed && now.keep)
        assertFalse(Control.read(JSON.parse("""{"armed":false,"busy":true,"holder":"Ada","guest":true}""")!!)!!.shared)
    }
    @Test fun onlyTheDucksThatCanWalkAreDriven() = scripted(mapOf("a" to ScriptedFlock.duck(), "b" to ScriptedFlock.duck(seat = true))) { s ->
        val drive = Drive(s.flock)
        drive.set(Drive.Input(turn = 1.0), "stick")
        s.drives()
        assertEquals(setOf("a"), s.socket.packets("drive")[0]["to"].fields!!.keys)
        drive.release()
        until("the release left") { s.socket.packets("release").size == 1 }
        assertEquals(setOf("a", "b"), s.socket.packets("release")[0]["to"].fields!!.keys)
    }
    @Test fun drivingByCameraEndsWithThePicture() = scripted { s ->
        val (api, video) = scriptedAPI { it.onSend = { socket, _ -> socket.say(SocketFrame.Data(picture())) } }
        val feed = VideoFeed("duck", api, this, VideoFeed.Timing(stale = 0.15, answer = 5.0, tick = 0.02))
        val view = launch { feed.hold() }
        val drive = Drive(s.flock)
        drive.camera = true; drive.feeds = listOf(feed)
        // Not before there is a picture.
        drive.set(forward, "stick")
        assertTrue(!drive.active && drive.trouble != null)
        drive.set(Drive.Input.zero, "stick")
        until("a picture comes") { feed.state == VideoFeed.State.fresh }
        drive.set(forward, "stick")
        s.drives(2)
        assertEquals(true, s.socket.packets("drive").last()["camera"].bool)
        video.sockets.last().onSend = null
        until("the drive ends") { !drive.active }
        assertTrue("camera" in drive.trouble!!)
        // The picture comes back: the held stick still has to rest first.
        drive.set(forward, "stick")
        assertFalse(drive.active)
        view.cancel()
    }
    /** A screen that asks for the map just after the link opened got none, because "watch nothing" left after it. */
    @Test fun whatIsWatchedLastIsToldLast() = alone {
        lateinit var flock: Flock
        val (api, transport) = scriptedAPI { socket ->
            socket.onSend = { _, text -> if ("select" in text) flock.watch("test", Sense.map) }
            socket.say(json("type" to "flock", "ducks" to listOf(mapOf("id" to "duck", "name" to "duck", "mode" to "sim"))))
            socket.say(json("type" to "state", "peer" to "p", "ducks" to mapOf("duck" to ScriptedFlock.duck())))
        }
        flock = Flock(api, this)
        flock.start()
        fun told() = transport.sockets.firstOrNull()?.sent?.mapNotNull(JSON::parse)?.mapNotNull { it["watch"].strings } ?: emptyList()
        until("both are told", now = ::told) { told().size == 2 }
        assertEquals(listOf(emptyList(), listOf("map")), told())
        flock.stop()
    }
}
