package technology.tiny.quack.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What only the demo does. Everything it shares with a real dashboard is compared in `DemoShapeTests`. */
class DemoWorldTests {
    /** Reads until a message of this kind comes. */
    private suspend fun next(type: String, socket: Socket): JSON {
        while (true) { val packet = JSON.parse((socket.receive() as SocketFrame.Text).text)!!; if (packet["type"].string == type) return packet }
    }
    private fun demo(vararg scenes: String, test: suspend (DemoTime, DemoTransport, API) -> Unit) {
        val time = DemoTime()
        val transport = DemoTransport(time, *scenes)
        time.run { test(time, transport, API(Dashboard.demo, transport)) }
    }

    @Test fun theStateAfterStopIsStopped() = demo { time, _, api ->
        val socket = api.socket("/ws")
        assertEquals(false, next("state", socket)["ducks"]["puddle"]["control"]["paused"].bool)
        // Nobody reads for a while, as on a busy phone.
        time.sleep(0.4)
        api.stop()
        assertEquals(true, next("state", socket)["ducks"]["puddle"]["control"]["paused"].bool)
        socket.close()
    }
    @Test fun restsWhenNobodyIsConnected() = demo { time, transport, api ->
        api.settings()
        assertFalse(transport.world.isRunning)
        val socket = api.socket("/ws")
        next("state", socket)
        assertTrue(transport.world.isRunning)
        socket.close()
        time.sleep(0.2)
        assertFalse("It ends with the link", transport.world.isRunning)
        // Forgotten, not closed: a screen that went away must not keep the demo busy.
        val forgotten = api.socket("/ws")
        next("state", forgotten)
        time.sleep(40.0)
        assertFalse(transport.world.isRunning)
        assertEquals(1006, (failure { while (true) forgotten.receive() } as SocketClosed).code)
    }
    /** What everybody's screens are built on: ducks, their camera and their map over one link. */
    @Test fun showsDucksCameraAndMap() {
        DemoTransport.painter = AwtPainter
        demo("armed") { time, _, api ->
            val socket = api.socket("/ws")
            val flock = About.run { next("flock", socket)["ducks"].list(this)!! }
            assertEquals(listOf("Biscuit", "Puddle", "Plum"), flock.map { it.name })
            assertEquals(listOf(Mode.robot, Mode.sim, Mode.sim), flock.map { it.mode })
            socket.send(SocketFrame.Text(json("select" to listOf("biscuit")).line))
            socket.send(SocketFrame.Text(json("watch" to listOf("map")).line))
            val grid = next("grid", socket)["grid"].read(Grid)!!
            assertTrue("${grid.width} × ${grid.height}, ${grid.cells.size} cells, ${grid.floorArea} m²", grid.cells.size == grid.width * grid.height && grid.floorArea > 3)
            var live = Live()
            while (live.map == null || live.sees.isEmpty()) live = next("state", socket)["ducks"]["biscuit"].read(Live)!!
            assertTrue("$live", live.control.armed && live.camera && live.map?.seen?.pose != null)
            val camera = api.socket("/ws/video", mapOf("duck" to "biscuit"))
            repeat(3) {
                camera.send(SocketFrame.Text("next"))
                val picture = (camera.receive() as SocketFrame.Data).data
                assertTrue(picture[0] == 0xFF.toByte() && picture[1] == 0xD8.toByte())
            }
            camera.close()
            socket.close()
            time.sleep(0.2)
        }
    }
}
