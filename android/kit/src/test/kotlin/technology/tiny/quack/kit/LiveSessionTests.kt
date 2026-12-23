package technology.tiny.quack.kit

import java.time.Instant
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class LiveSessionTests {
    private val hello = LiveSessionStart("me", "duck", 3, 4)
    private fun ready(socket: VoiceFakeSocket, microphone: String = "browser") =
        socket.say(json("type" to "ready", "fps" to 4, "rate" to 16000, "seconds" to 4, "chunk_bytes" to 32768, "jpeg_bytes" to 262_144, "microphone" to microphone))
    /** The packets as the dashboard would put them together again. */
    private fun packets(messages: List<ByteArray>): List<ByteArray> {
        val all = mutableListOf<ByteArray>()
        var open = ByteArray(0)
        for (message in messages) {
            open += message
            if (open.size < 4) continue
            val size = open.take(4).fold(0) { sum, byte -> sum shl 8 or (byte.toInt() and 0xFF) }
            assertTrue("Packets must not run into each other", open.size <= size + 4)
            if (open.size == size + 4) { all += open.copyOfRange(4, open.size); open = ByteArray(0) }
        }
        assertTrue(open.isEmpty())
        return all
    }
    private fun over(reason: String) = LiveSessionLink.State.Ended(reason)

    @Test fun words() {
        assertEquals(
            LiveSessionEvent.Ready(4, 16000, 32768, 262_144, true),
            LiveSessionEvent.parse("""{"type":"ready","fps":4,"rate":16000,"seconds":4,"chunk_bytes":32768,"jpeg_bytes":262144,"microphone":"duck"}"""),
        )
        assertNull(LiveSessionEvent.parse("""{"type":"ready","fps":0,"rate":16000}"""))
        assertEquals(
            LiveSessionEvent.Reaction(LiveSessionReaction(2, "curious", "Hi", 16, "Fast", true)),
            LiveSessionEvent.parse("""{"type":"reaction","expression":"curious","message":"Hi","frames":16,"turn":2,"tier":"Fast","analyzing":true}"""),
        )
        assertTrue(LiveSessionEvent.parse("""{"type":"retry","seconds":30}""") == LiveSessionEvent.Retry(30.0) && LiveSessionEvent.parse("""{"type":"stale"}""") == LiveSessionEvent.Stale)
        assertEquals(listOf(15, 10, 4, 2, 1), LiveSessionStart.paces.map(LiveSessionStart::turns))
        // The dashboard's model is strict: 3.0 is no whole number for it.
        assertEquals("""{"peer":"me","duck":"duck","epoch":3,"seconds":4}""", hello.json.line)
        assertEquals(hello, hello.json.read(LiveSessionStart))
    }
    @Test fun packing() {
        val full = mutableListOf<ByteArray>()
        val packer = LiveSessionPacker(LiveSessionEvent.Ready(4, 16000, 32768, 262_144, false)) { full += it.copyOf() }
        for (i in 0..<50) packer.add(hum(960, 48000.0, offset = i * 960), 48000.0)
        assertTrue("The fourth quarter is still a few samples short", full.size == 3 && full.all { it.size == 8000 })
        val picture = ByteArray(100_000) { 7 }
        val messages = LiveSessionPacker.messages(full[0], picture, 32768)
        assertTrue(messages.map { it.size } == listOf(32768, 32768, 32768, 9700) && messages[0].take(4) == listOf<Byte>(0, 1, 0xA5.toByte(), 0xE0.toByte()))
        assertTrue(packets(messages).single().contentEquals(full[0] + picture))
    }
    @Test fun aSimulatedDuckSeesThroughThePhone() = alone {
        val socket = VoiceFakeSocket()
        val picture = byteArrayOf(-1, 0xD8.toByte()) + ByteArray(50_000) { 5 } + byteArrayOf(-1, 0xD9.toByte())
        val link = LiveSessionLink { limit -> if (limit == 262_144) picture else null }
        var opened = 0
        link.openMicrophone = { opened += 1 }
        val job = launch { link.run(hello, socket) }
        ready(socket)
        until("the session is on") { link.state == LiveSessionLink.State.On }
        assertTrue(opened == 1 && link.duckListens == false)
        until("the hello is out") { socket.texts.isNotEmpty() }
        assertEquals(hello, JSON.parse(socket.texts[0])!!.read(LiveSessionStart))
        var i = 0
        until("ten packets are out") { link.hear(hum(4800, 48000.0, offset = i++ * 4800), 48000.0); socket.sound.size >= 10 }
        assertTrue(link.level > 0.3)
        socket.say(json("type" to "thinking", "turn" to 1))
        until("it thinks") { link.doing == LiveSessionLink.Doing.Thinking && link.turn == 1 }
        socket.say(json("type" to "confirm", "id" to "abc"))
        until("the phone confirms") { socket.texts.last() == "abc" }
        socket.say(json("type" to "reaction", "turn" to 1, "expression" to "curious", "message" to "Hello", "frames" to 16))
        until("it answers") { link.reaction?.message == "Hello" && link.doing == LiveSessionLink.Doing.Watching }
        socket.say(json("type" to "stale")); until("it is late") { link.doing == LiveSessionLink.Doing.Late }
        socket.say(json("type" to "retry", "seconds" to 30))
        until("it waits") { (link.doing as? LiveSessionLink.Doing.Waiting)?.let { abs(it.until.toEpochMilli() - Instant.now().toEpochMilli() - 30_000) < 5000 } == true }
        socket.say(json("type" to "end", "text" to "Controls changed or expired."))
        job.join()
        assertTrue(link.state == over("Controls changed or expired.") && socket.isClosed)
        // The last one may have been cut off by the end.
        val whole = socket.sound.let { all -> all.take(all.size - all.size % 2) }
        val all = packets(whole)
        assertTrue(all.size >= 5 && all.all { it.size == 8000 + picture.size && it.takeLast(2) == listOf<Byte>(-1, 0xD9.toByte()) })
    }
    @Test fun aLateEncoderSkipsPackets() = alone {
        val socket = VoiceFakeSocket()
        val link = LiveSessionLink { Thread.sleep(100); ByteArray(4) }
        val job = launch { link.run(hello, socket) }
        ready(socket)
        until("the session is on") { link.state == LiveSessionLink.State.On }
        // Ten seconds of sound at once: only what is new when the encoder is free goes out.
        for (i in 0..<100) link.hear(hum(4800, 48000.0, offset = i * 4800), 48000.0)
        until("sound goes out") { socket.sound.size >= 2 }
        delay(250)
        assertTrue("${socket.sound.size}", socket.sound.size <= 3)
        link.end(); job.join()
    }
    @Test fun nobodyThereMeansNoGesture() = alone {
        val socket = VoiceFakeSocket()
        val link = LiveSessionLink()
        link.isPresent = { false }
        val job = launch { link.run(hello, socket) }
        ready(socket); socket.say(json("type" to "confirm", "id" to "abc")); socket.say(json("type" to "thinking", "turn" to 9))
        until("the ninth turn") { link.turn == 9 && socket.texts.isNotEmpty() }
        assertEquals(1, socket.texts.size)
        link.end(); job.join()
        assertTrue(link.state == over("") && socket.isClosed)
    }
    @Test fun aDuckWithItsOwnMicrophoneNeedsOnlyThePace() = alone {
        val socket = VoiceFakeSocket()
        val link = LiveSessionLink()
        link.openMicrophone = { fail("The phone's microphone must stay off") }
        val job = launch { link.run(hello, socket) }
        ready(socket, microphone = "duck")
        until("silence goes out") { socket.sound.size >= 3 }
        assertTrue(link.duckListens == true && packets(socket.sound).all { it.contentEquals(ByteArray(8000)) })
        link.end("Bye"); job.join()
        val count = socket.sound.size
        delay(300)
        assertEquals(count, socket.sound.size)
    }
    @Test fun everyWayItEndsHasWords() = alone {
        for ((code, words) in listOf(4401 to "no longer paired", 1009 to "too large", 1006 to "broke off")) {
            val socket = VoiceFakeSocket()
            val link = LiveSessionLink()
            val job = launch { link.run(hello, socket) }
            ready(socket); until("the session is on") { link.state == LiveSessionLink.State.On }
            socket.hangUp(code); job.join()
            assertTrue("${link.state}", words in (link.state as LiveSessionLink.State.Ended).reason)
        }
        val socket = VoiceFakeSocket()
        val link = LiveSessionLink()
        link.openMicrophone = { throw QuackError.Refused("No microphone") }
        val job = launch { link.run(hello, socket) }
        ready(socket); job.join()
        assertTrue(link.state == over("No microphone") && socket.isClosed)
    }
    @Test fun whatIsMissing() {
        var info = read("agents.json", AgentsInfo)
        var settings = read("config.json", Settings)
        val about = (Packet.parse(fixture("flock.json")) as Packet.Flock).ducks[0]
        var duck = Duck(about, (Packet.parse(fixture("state.json")) as Packet.State).ducks.getValue("duck"))
        fun missing(microphone: LiveSessionNeed.Permission = LiveSessionNeed.Permission.granted, camera: LiveSessionNeed.Permission = LiveSessionNeed.Permission.askable) =
            LiveSessionNeed.missing(info, duck, settings, "Enable the controls first.", microphone, camera).map { it.id }
        fun thinker(change: ThinkerInfo.() -> ThinkerInfo) { info = info.copy(thinkers = info.thinkers + ("duck" to info.thinkers.getValue("duck").change())) }
        fun live(change: Live.() -> Live) { duck = duck.copy(live = duck.live.change()) }

        assertEquals(listOf("loading"), LiveSessionNeed.missing(null, duck, settings, null, LiveSessionNeed.Permission.granted, LiveSessionNeed.Permission.granted).map { it.id })
        assertEquals(listOf("locked"), missing())
        info = info.copy(locked = false)
        live { copy(control = control.copy(armed = false)) }
        assertEquals(listOf("model", "gestures", "controls"), missing())
        thinker { copy(video = true, gestures = true) }
        live { copy(control = Control(armed = true)) }
        settings = settings.copy(agent = settings.agent!!.copy(provider = "openai"))
        assertEquals(listOf("key"), missing())
        settings = settings.copy(agent = settings.agent.let { agent -> agent!!.copy(options = agent.options.map { if (it.id == "openai") it.copy(hasKey = true) else it }) })
        assertEquals(emptyList<String>(), missing())
        assertEquals(listOf("microphone", "camera"), missing(LiveSessionNeed.Permission.denied, LiveSessionNeed.Permission.missing))
        thinker { copy(live = "duck") }
        assertEquals(listOf("live"), missing())
        thinker { copy(live = "") }
        live { copy(games = listOf(GameName.follow)) }
        assertEquals(listOf("controls"), missing())
        live { copy(games = emptyList(), camera = false) }
        duck = duck.copy(about = duck.about.copy(mode = Mode.robot))
        settings = settings.copy(agentCamera = false)
        assertEquals(listOf("allowed", "picture"), missing(camera = LiveSessionNeed.Permission.denied))
    }
}
