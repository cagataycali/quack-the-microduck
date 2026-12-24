package technology.tiny.quack.kit

import java.util.concurrent.atomic.AtomicLong
import javax.imageio.ImageIO
import kotlinx.coroutines.withTimeout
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
        assertEquals(0, next("state", socket)["ducks"]["puddle"]["control"]["epoch"].int)
        // Nobody reads for a while, as on a busy phone.
        time.sleep(0.4)
        api.stop()
        assertEquals(1, next("state", socket)["ducks"]["puddle"]["control"]["epoch"].int)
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
    /** Just after its installation an app is that slow. The camera, the map and every command wait for the same place. */
    @Test fun othersGetATurnWhereAStepTakesTooLong() = alone(20.0) {
        // Each look at this clock takes a tenth of a second, which is longer than a step may last.
        val looks = AtomicLong()
        val slow = object : DemoClock by DemoClock.Phone { override val uptime get() = looks.incrementAndGet() * 0.1 }
        val api = API(Dashboard.demo, DemoTransport(slow))
        val socket = api.socket("/ws")
        next("state", socket)
        assertTrue(withTimeout(5000) { api.settings() }.agentGestures)
        socket.close()
    }
    /** The tags are measured in the picture that comes with them, so there has to be ink and paper where they say. */
    @Test fun showsTagsInItsPicture() {
        DemoTransport.painter = AwtPainter
        demo("armed") { _, _, api ->
            val camera = api.socket("/ws/video", mapOf("duck" to "biscuit"))
            camera.send(SocketFrame.Text("tags"))
            val reading = JSON.parse((camera.receive() as SocketFrame.Text).text)!!["apriltags"].read(TagReading)!!
            val picture = ImageIO.read((camera.receive() as SocketFrame.Data).data.inputStream())
            assertEquals(reading.width to reading.height, picture.width to picture.height)
            assertEquals(listOf(null, "Sock basket"), reading.tags.map { it.name })
            for (tag in reading.tags) for (corner in tag.corners) {
                fun light(share: Double) = (picture.getRGB((tag.center.x + (corner.x - tag.center.x) * share).toInt(), (tag.center.y + (corner.y - tag.center.y) * share).toInt()) shr 8) and 255
                assertTrue("Tag ${tag.id} at $corner: ${light(0.9)} inside, ${light(1.18)} outside", light(0.9) < 90 && light(1.18) > 170)
            }
            camera.close()
        }
    }
    @Test fun looksForWhatSomebodyTyped() = DemoPerson.opens("armed") { me ->
        fun found() = me.ducks["biscuit"].read(Live)!!.found
        me.until("it knows what is there") { !found()?.boxes.isNullOrEmpty() }
        assertTrue("${me.ducks["puddle"]["found"]}", me.ducks["puddle"].read(Live)!!.found == null)
        val label = found()!!.boxes[0].label
        val asked = me.api.lookFor(listOf(" ${label.uppercase()} ", label, "unicorn"), "biscuit")
        assertEquals(listOf(label.uppercase(), "unicorn") to Found.State.looking, asked.words to asked.state)
        me.until("it found that") { found()?.let { it.words == asked.words && it.state == Found.State.ok } == true }
        assertEquals(setOf(label.uppercase()), found()!!.boxes.map { it.label }.toSet())
        assertTrue(found()!!.boxes.all { it.score == null })
        me.api.lookFor(listOf("unicorn"), "biscuit")
        me.until("there is none") { found()?.finding == "Not in the picture" }
        assertEquals("Look for at most 6 things at once", (failure { me.api.lookFor(List(7) { "$it" }, "biscuit") } as QuackError).words)
        assertEquals("Use at most 60 characters for one thing", (failure { me.api.lookFor(listOf("a".repeat(61)), "biscuit") } as QuackError).words)
        me.api.lookFor(emptyList(), "biscuit")
        me.until("everything is back") { !found()?.boxes.isNullOrEmpty() }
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
