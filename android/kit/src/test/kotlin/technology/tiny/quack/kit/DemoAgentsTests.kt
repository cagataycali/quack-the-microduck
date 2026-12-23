package technology.tiny.quack.kit

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The demo's agents that act by themselves, and the lines they talk over. */
class DemoAgentsTests {
    @Test fun aThoughtMovesTheDuck() = DemoPerson.opens { me ->
        val before = me.api.agents().thinkers["plum"]?.thoughts?.firstOrNull()?.id
        me.api.thinkNow("plum")
        me.until("a thought") { me.api.agents().thinkers["plum"]?.thoughts?.firstOrNull()?.id != before }
        val plum = me.api.agents().thinkers.getValue("plum")
        val thought = plum.thoughts.first()
        assertTrue(plum.last == thought.text && thought.text.isNotEmpty())
        assertTrue("${thought.parts}", thought.parts.any { it is Part.Tool && it.name == "perform" && it.ok == true })
        // It keeps to its own pace again.
        assertTrue(plum.next!! > me.time.wall + 200)
        me.until("the run") { me.api.runs().runs.firstOrNull { it.source == "thinker" }?.reply == thought.text }
    }
    /** The real duck thinks about what its camera sees, and stays where it is while nobody has its controls on. */
    @Test fun theRealDuckLooks() = DemoPerson.opens { me ->
        val wish = me.api.agents().thinkers.getValue("biscuit").settings.copy(on = true)
        val old = me.api.set(wish, "biscuit").thinkers["biscuit"]?.thoughts?.firstOrNull()?.id
        me.until("a thought") { me.api.agents().thinkers["biscuit"]?.thoughts?.firstOrNull()?.id != old }
        val camera = me.api.agents().thinkers["biscuit"]!!.thoughts.first().parts.first() as Part.Tool
        assertTrue(camera.name == "camera" && camera.images.size == 1)
        assertEquals(0xD8.toByte(), me.api.picture(camera.images[0].key)[1])
    }

    /** Everything that came over a socket, and how it ended. */
    private class Line(val socket: Socket, scope: CoroutineScope, answer: suspend (JSON) -> Unit = {}) {
        val said = mutableListOf<JSON>()
        var sound = 0
        var code: Int? = null
        init {
            scope.launch {
                try {
                    while (true) when (val frame = socket.receive()) {
                        is SocketFrame.Data -> sound += frame.data.size
                        is SocketFrame.Text -> JSON.parse(frame.text)!!.let { said += it; answer(it) }
                    }
                } catch (end: SocketClosed) { code = end.code }
            }
        }
        fun of(type: String) = said.filter { it["type"].string == type }
        /** What was said to its end, by the person or by the duck. */
        fun words(role: String) = of("transcript").filter { it["role"].string == role && it["final"].bool == true }.map { it["text"].text }
    }

    // Calls

    @Test fun aCallPlaysItsExample() = DemoPerson.opens(selected = listOf("puddle")) { me ->
        val call = Line(me.api.socket("/ws/voice"), this)
        call.socket.send(SocketFrame.Text(me.peer))
        me.until("the call") { call.of("ready").isNotEmpty() }
        assertTrue(me.api.agents().voice.active)
        me.until("the greeting") { call.words("reply").isNotEmpty() }
        assertTrue("demo call" in call.words("reply")[0])
        assertTrue("There is sound", call.sound > 24_000)
        me.until("an answer") { call.words("reply").size > 1 }
        assertEquals("What do you see?", call.words("user").first())
        assertTrue("${call.said}", "I see" in call.words("reply")[1])
        assertTrue(call.of("tool").any { it["name"].string == "camera" && it["ok"].bool == true })
        // A second call has to wait for this one.
        val other = Line(me.api.socket("/ws/voice"), this)
        other.socket.send(SocketFrame.Text(me.peer))
        me.until("an end") { other.code != null }
        assertEquals("Voice is already in use in another tab.", other.of("end").single()["text"].string)
        call.socket.close()
        me.until("the end") { !me.api.agents().voice.active }
        assertTrue(me.api.history().any { it.channel == "voice" && it.text == "What do you see?" })
    }
    /** Somebody who speaks into its words is heard: the rest of the sentence stays unsaid. */
    @Test fun aCallCanBeInterrupted() = DemoPerson.opens(selected = listOf("puddle")) { me ->
        val call = Line(me.api.socket("/ws/voice"), this)
        call.socket.send(SocketFrame.Text(me.peer))
        me.until("a few words") { call.of("transcript").size > 3 }
        call.socket.send(SocketFrame.Text(json("type" to "barge").line))
        me.until("the end of the sentence") { call.words("reply").isNotEmpty() }
        assertTrue(call.of("flush").size == 1 && call.words("reply")[0].split(' ').size < 12)
        call.socket.send(SocketFrame.Data(ByteArray(4097)))
        me.until("the end") { call.code != null }
        assertEquals("Unexpected audio from the microphone.", call.of("end").single()["text"].string)
    }
    @Test fun aCallThroughTheDuck() = DemoPerson.opens("fresh") { me ->
        suspend fun active(info: AgentsInfo) = info.voice.devices.first { it.slug == "biscuit" }.active
        assertTrue(active(me.api.startDuckCall("biscuit", me.peer)))
        me.until("the greeting") { me.api.history().any { it.duck == "Biscuit" && "demo call" in it.text } }
        assertFalse(active(me.api.stopDuckCall("biscuit")))
    }

    // Live sessions

    @Test fun aLiveSessionAnswersPictures() = DemoPerson.opens(selected = listOf("puddle")) { me ->
        val epoch = me.ducks["puddle"]["control"]["epoch"].int!!
        val socket = me.api.socket("/ws/thinker")
        val live = Line(socket, this) { if (it["type"].string == "confirm") socket.send(SocketFrame.Text(it["id"].text)) }
        socket.send(SocketFrame.Text(json("peer" to me.peer, "duck" to "puddle", "epoch" to epoch, "seconds" to 4).line))
        me.until("the start") { live.of("ready").isNotEmpty() }
        // Four times a second a quarter of a second of sound with a picture, in two pieces.
        val picture = byteArrayOf(-1, 0xD8.toByte()) + ByteArray(900) + byteArrayOf(-1, 0xD9.toByte())
        val size = 8000 + picture.size
        val packet = byteArrayOf(0, 0, (size shr 8).toByte(), size.toByte()) + ByteArray(8000) + picture
        val sound = launch { try { while (true) { socket.send(SocketFrame.Data(packet.copyOf(5000))); socket.send(SocketFrame.Data(packet.copyOfRange(5000, packet.size))); me.time.sleep(0.25) } } catch (_: SocketClosed) {} }
        me.until("two reactions") { live.of("reaction").size > 1 || live.code != null }
        val reactions = live.of("reaction")
        assertEquals("${live.said}", listOf(1, 2), reactions.map { it["turn"].int })
        assertTrue(reactions.all { it["message"].text.isNotEmpty() && it["frames"].int == 16 })
        assertEquals("puddle", me.api.agents().thinkers["puddle"]?.live)
        // Stop ends it, as it ends everything.
        me.send("action" to "stop", "id" to "1", "to" to mapOf("puddle" to listOf(epoch, 0)))
        me.until("the end") { live.code != null }
        assertEquals("Controls changed or expired. Start again when ready.", live.of("end").single()["text"].string)
        me.until("a free thinker") { me.api.agents().thinkers["puddle"]?.live == "" }
        sound.join()
    }
    @Test fun aLiveSessionHasItsConditions() = DemoPerson.opens(selected = listOf("biscuit")) { me ->
        for ((start, why) in listOf(
            json("peer" to "nobody", "duck" to "puddle", "epoch" to 0, "seconds" to 4) to "Dashboard reconnected. Start live interaction again.",
            json("peer" to me.peer, "duck" to "puddle", "epoch" to 0, "seconds" to 5) to "Check the selected duck and timing.",
            json("peer" to me.peer, "duck" to "biscuit", "epoch" to 0, "seconds" to 4) to "Controls changed or expired. Start again when ready.",
        )) {
            val live = Line(me.api.socket("/ws/thinker"), this)
            live.socket.send(SocketFrame.Text(start.line))
            me.until("an answer") { live.code != null }
            assertEquals(why, live.said.single().let { if (it["type"].string == "end") it["text"].text else it.line })
        }
    }
}
