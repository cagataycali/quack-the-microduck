package technology.tiny.quack.kit

import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The dashboard's side of a socket. */
class VoiceFakeSocket : Socket {
    private val out = CopyOnWriteArrayList<SocketFrame>()
    private val inbox = Channel<SocketFrame>(Channel.UNLIMITED)
    @Volatile var isClosed = false; private set

    override suspend fun send(frame: SocketFrame) { if (isClosed) throw SocketClosed(1006); out += frame }
    override suspend fun receive(): SocketFrame = inbox.receive()
    override fun close() = hangUp(1000)

    val sent: List<SocketFrame> get() = out.toList()
    val texts: List<String> get() = sent.filterIsInstance<SocketFrame.Text>().map { it.text }
    val sound: List<ByteArray> get() = sent.filterIsInstance<SocketFrame.Data>().map { it.data }
    fun say(json: JSON) { inbox.trySend(SocketFrame.Text(json.line)) }
    fun say(data: ByteArray) { inbox.trySend(SocketFrame.Data(data)) }
    fun hangUp(code: Int) { isClosed = true; inbox.close(SocketClosed(code)) }
    fun ready() = say(json("type" to "ready", "input" to 24000, "output" to 24000, "barge" to true))
}

private val short = VoiceCall.Patience(ready = 0.5, again = 0.6, pause = 0.02, link = 0.1)
fun ended(reason: String) = VoiceCall.State.Ended(reason)

class VoiceTests {
    /** A call whose sockets the test holds. */
    private class Bench(scope: CoroutineScope, patience: VoiceCall.Patience = short, line: VoiceLine = VoiceLine()) {
        val sockets = mutableListOf<VoiceFakeSocket>()
        var peer = "me"
        var up = true
        val call = VoiceCall(line, patience, alive = { up && it == peer }) {
            if (!up) VoiceCall.Dial.Wait else VoiceCall.Dial.Call(peer, VoiceFakeSocket().also { sockets += it })
        }
        val job = scope.launch { call.run() }
        /** The socket of the newest try, answered. */
        suspend fun connected(n: Int = 1): VoiceFakeSocket {
            until("it dials") { sockets.size >= n }
            sockets[n - 1].ready()
            until("the call is on") { call.state == VoiceCall.State.On }
            return sockets[n - 1]
        }
    }

    @Test fun protocolWords() {
        assertEquals(VoiceEvent.Ready(24000.0, 16000.0), VoiceEvent.parse("""{"type":"ready","input":24000,"output":16000,"barge":true}"""))
        assertNull(VoiceEvent.parse("""{"type":"ready","input":0,"output":16000}"""))
        assertNull(VoiceEvent.parse("nonsense"))
        assertEquals(VoiceEvent.Transcript(true, "q1", "Hi", true), VoiceEvent.parse("""{"type":"transcript","role":"user","id":"q1","text":"Hi","final":true}"""))
        assertEquals(VoiceEvent.Tool(Part.Tool(name = "duck_sound", ok = false, text = "No")), VoiceEvent.parse("""{"type":"tool","name":"duck_sound","ok":false,"text":"No"}"""))
        assertEquals(VoiceEvent.Other("surprise"), VoiceEvent.parse("""{"type":"surprise"}"""))
        assertEquals("""{"type":"barge","dropped_ms":1234}""", told(VoiceEvent.barge(1.2344)))
    }
    @Test fun captions() {
        fun said(person: Boolean, text: String, final: Boolean) = VoiceCaptions.Content.Said(person, text, final)
        val chirp = Part.Tool(name = "duck_sound", ok = true, text = "Chirp")
        var c = VoiceCaptions()
            .take(VoiceEvent.Ready(1.0, 1.0))
            .take(VoiceEvent.Transcript(true, "1", "", false))
            .take(VoiceEvent.Transcript(false, "1", "Sure, ", false))
            .take(VoiceEvent.Transcript(false, "1", "here", false))
            .take(VoiceEvent.Tool(chirp))
            .take(VoiceEvent.Transcript(true, "1", "Chirp for me", true))
        assertEquals(listOf(said(true, "Chirp for me", true), said(false, "Sure, here", false), VoiceCaptions.Content.Tool(chirp)), c.lines.map { it.content })
        assertEquals("Sure, here", c.last)
        // A sound the model heard but nobody could write down stays: it is not silence.
        c = c.take(VoiceEvent.Transcript(true, "2", "", true))
        assertEquals(said(true, "", true), c.lines.last().content)
        // The next session may use the same ids.
        c = c.take(VoiceEvent.Ready(1.0, 1.0)).take(VoiceEvent.Transcript(false, "1", "Hello again", true))
        assertTrue(c.lines.size == 5 && c.lines[1].content == said(false, "Sure, here", true))
        assertEquals(5, c.lines.map { it.id }.toSet().size)
        for (i in 0..<300) c = c.take(VoiceEvent.Tool(Part.Tool(name = "t$i")))
        assertEquals(200, c.lines.size)
    }
    @Test fun captionsOfADucksOwnCall() {
        val look = Part.Tool(name = "duck_look", ok = true, text = "Left")
        val rows = listOf(
            Row(7, 0.0, "user", "operator", "Look left", channel = "voice", duck = "Duck"),
            Row(8, 0.0, "tool", "agent", "", channel = "voice", duck = "Duck", parts = listOf(look)),
            Row(9, 0.0, "reply", "agent", "In chat", channel = "chat"),
        )
        val c = VoiceCaptions().take(rows).take(rows)
        assertTrue(c.lines.size == 2 && c.last == "Look left")
    }

    @Test fun aWholeCall() = alone {
        val bench = Bench(this)
        val line = bench.call.line
        // Said while it still rings: nothing of it may be lost.
        line.hear(hum(4800, 48000.0), 48000.0)
        val socket = bench.connected()
        assertEquals(listOf("me"), socket.texts)
        until("the early words are out") { socket.sound.isNotEmpty() }
        line.hear(hum(48000, 48000.0), 48000.0)
        until("the sound is out") { socket.sound.sumOf { it.size } > 52_000 }
        assertTrue(socket.sound.all { it.size <= 4096 && it.size % 2 == 0 })
        assertTrue(abs(socket.sound.sumOf { it.size } - 52_800) < 100)
        socket.say(json("type" to "reply")); socket.say(AudioPCM.data(hum(24000, 24000.0)))
        socket.say(json("type" to "transcript", "role" to "reply", "id" to "a", "text" to "Hi", "final" to true))
        until("the words are there") { bench.call.captions.last == "Hi" }
        assertTrue(abs(line.speaker.unplayed - 1) < 0.01)
        socket.say(json("type" to "end", "text" to "The dashboard hung up."))
        bench.job.join()
        assertTrue(bench.call.state == ended("The dashboard hung up.") && socket.isClosed && bench.sockets.size == 1)
        assertTrue(line.speaker.unplayed < 0.01)
    }
    @Test fun hangingUpClosesTheSocketAndStaysSilent() = alone {
        val bench = Bench(this)
        val socket = bench.connected()
        bench.call.end(); bench.call.end("too late")
        bench.job.join()
        assertTrue(bench.call.state == ended("") && socket.isClosed)
        val count = socket.sent.size
        bench.call.line.hear(hum(4800, 48000.0), 48000.0)
        delay(30)
        assertEquals(count, socket.sent.size)
    }
    @Test fun aCancelledCallHangsUp() = alone {
        val bench = Bench(this)
        val socket = bench.connected()
        bench.job.cancel(); bench.job.join()
        assertTrue(bench.call.state == ended("") && socket.isClosed)
    }
    @Test fun aRefusalIsShownAndNotTriedAgain() = alone {
        val bench = Bench(this)
        until("it dials") { bench.sockets.size == 1 }
        bench.sockets[0].say(json("type" to "end", "text" to "Voice is already in use in another tab."))
        bench.job.join()
        assertTrue(bench.call.state == ended("Voice is already in use in another tab.") && bench.sockets.size == 1)
    }
    @Test fun aLostConnectionIsDialledAgain() = alone {
        val bench = Bench(this)
        val first = bench.connected()
        first.say(json("type" to "transcript", "role" to "reply", "id" to "a", "text" to "Before", "final" to true))
        until("the words are there") { bench.call.captions.last == "Before" }
        bench.peer = "me again"; first.hangUp(1006)
        until("it reconnects") { bench.call.state == VoiceCall.State.Reconnecting }
        // The old call still holds the voice for a moment.
        until("it dials") { bench.sockets.size == 2 }
        bench.sockets[1].say(json("type" to "end", "text" to "Voice is already in use in another tab."))
        val third = bench.connected(3)
        assertTrue(third.texts.first() == "me again" && bench.call.captions.last == "Before")
        bench.call.end()
    }
    @Test fun aRenewedLinkKeepsTheCall() = alone {
        val bench = Bench(this)
        val first = bench.connected()
        bench.peer = "new"
        first.say(json("type" to "end", "text" to "Dashboard reconnected. Start voice again."))
        bench.connected(2)
        // The live link is down although this socket still looks open.
        bench.up = false
        until("it reconnects") { bench.call.state == VoiceCall.State.Reconnecting }
        bench.job.join()
        assertEquals(ended("The connection was lost. Call again when you are back online."), bench.call.state)
    }
    @Test fun noAnswerAndNoKeyEndInWords() = alone {
        val silent = Bench(this)
        silent.job.join()
        assertTrue(silent.call.state == ended("The dashboard did not start the call. Try again.") && silent.sockets[0].isClosed)
        val removed = Bench(this)
        until("it dials") { removed.sockets.size == 1 }
        removed.sockets[0].hangUp(4401)
        removed.job.join()
        assertEquals(ended(QuackError.SignedOut.words), removed.call.state)
        val offline = Bench(this).also { it.up = false }
        offline.job.join()
        assertEquals(ended(QuackError.Unreachable.words), offline.call.state)
    }
    @Test fun aLineThatKeepsBreakingGivesUp() = alone {
        val bench = Bench(this)
        for (n in 1..4) { bench.connected(n).hangUp(1006); until("the loss is noticed") { bench.call.state != VoiceCall.State.On } }
        bench.job.join()
        assertEquals(ended("The connection keeps breaking off. Try again on a better network."), bench.call.state)
    }

    // Talking over the duck

    /** Feeds the microphone in pieces of 20 ms while the speaker plays, as the hardware does. */
    private fun pass(line: VoiceLine, seconds: Double, volume: Float) {
        for (i in 0..<(seconds * 50).toInt()) { line.hear(hum(960, 48000.0, volume, offset = i * 960), 48000.0); speakerPlays(line.speaker, 960) }
    }
    private fun replying(cancelsEcho: Boolean): Pair<VoiceLine, AudioOutbox> {
        val line = VoiceLine()
        val box = AudioOutbox()
        line.cancelsEcho = cancelsEcho
        line.open(24000.0, 24000.0, box)
        line.take(VoiceEvent.Reply); line.play(AudioPCM.data(hum(24000 * 5, 24000.0)))
        return line to box
    }
    private suspend fun drained(box: AudioOutbox): List<SocketFrame> = buildList { while (box.bytes > 0) add(box.next() ?: break) }
    private val SocketFrame.isSilent: Boolean get() = this is SocketFrame.Data && data.all { it == 0.toByte() }

    @Test fun bargeWithEchoCancellation() = alone {
        val (line, box) = replying(cancelsEcho = true)
        pass(line, 1.0, 0.005f)
        assertTrue("The phone listens all the time", drained(box).all { it is SocketFrame.Data && !it.isSilent })
        pass(line, 0.3, 0.3f)
        val barge = JSON.parse(drained(box).filterIsInstance<SocketFrame.Text>().first().text)!!
        // One second and 0.2 more were played of five, and 60 ms were gathered first.
        assertTrue(barge["type"].string == "barge" && abs(barge["dropped_ms"].double!! - 3800) < 120)
        assertEquals(0.0, line.speaker.unplayed, 0.0)
        // The rest of the old reply is still arriving.
        line.play(AudioPCM.data(hum(2400, 24000.0)))
        assertEquals(0.0, line.speaker.unplayed, 0.0)
        line.take(VoiceEvent.Flush); line.take(VoiceEvent.Reply); line.play(AudioPCM.data(hum(2400, 24000.0)))
        assertTrue(line.speaker.unplayed > 0.09)
    }
    @Test fun bargeWithoutEchoCancellationKeepsTheFirstWord() = alone {
        val (line, box) = replying(cancelsEcho = false)
        pass(line, 1.0, 0.05f)
        val echo = drained(box)
        assertTrue("The duck does not hear itself", echo.size >= 49 && echo.all { it.isSilent })
        pass(line, 0.4, 0.5f)
        val loud = drained(box).filterIsInstance<SocketFrame.Data>().filter { AudioPCM.level(AudioPCM.samples(it.data)) > 0.2 }.sumOf { it.data.size / 48000.0 }
        assertTrue("Everything the person said, from the first word, $loud", abs(loud - 0.4) < 0.03)
    }
    @Test fun mutedMeansSilence() = alone {
        val line = VoiceLine()
        val box = AudioOutbox()
        line.hear(hum(4800, 48000.0), 48000.0)
        line.muted = true
        line.open(16000.0, 24000.0, box)
        line.hear(hum(4800, 48000.0), 48000.0)
        val frames = drained(box)
        assertTrue(frames.isNotEmpty() && line.level == 0f)
        assertTrue(frames.all { it.isSilent })
    }
    @Test fun headphonesChangeTheRateInTheMiddle() = alone {
        val line = VoiceLine()
        val box = AudioOutbox()
        line.open(24000.0, 24000.0, box)
        for (rate in listOf(48000, 16000, 8000, 44100)) for (i in 0..<10) line.hear(hum(rate / 10, rate.toDouble(), offset = i * rate / 10), rate.toDouble())
        assertTrue(abs(drained(box).sumOf { it.bytes } / 48000.0 - 4) < 0.02)
    }
    @Test fun aSlowNetworkDoesNotPileUp() {
        val line = VoiceLine()
        val box = AudioOutbox()
        line.open(24000.0, 24000.0, box)
        pass(line, 20.0, 0.2f)
        assertTrue(box.bytes <= 200_000 + 4096)
    }
    @Test fun onlyTheLastSecondsWaitForTheCall() = alone {
        val line = VoiceLine()
        val box = AudioOutbox()
        pass(line, 10.0, 0.2f)
        line.open(24000.0, 24000.0, box)
        assertTrue(abs(drained(box).sumOf { it.bytes } / 48000.0 - 3) < 0.05)
    }
}
