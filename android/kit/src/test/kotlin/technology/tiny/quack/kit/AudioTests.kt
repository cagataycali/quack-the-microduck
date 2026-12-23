package technology.tiny.quack.kit

import java.lang.management.ManagementFactory
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.round
import kotlin.math.sin
import kotlinx.coroutines.async
import kotlinx.coroutines.yield
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A pure note, as `count` samples from `offset`. */
fun hum(count: Int, rate: Double, volume: Float = 0.5f, hz: Double = 440.0, offset: Int = 0): FloatArray =
    FloatArray(count) { volume * sin(2 * PI * hz * (it + offset) / rate).toFloat() }
/** What the speaker plays next. */
fun speakerPlays(speaker: AudioPlayout, count: Int): FloatArray = FloatArray(count) { 9f }.also(speaker::pull)

/** What a frame says or holds, to compare and to print. */
fun told(frame: SocketFrame?): String? = when (frame) { null -> null; is SocketFrame.Text -> frame.text; is SocketFrame.Data -> frame.data.joinToString(" ") }

class AudioTests {
    @Test fun resamplingKeepsTimePitchAndLevel() {
        for ((from, to) in listOf(48000 to 24000, 48000 to 16000, 44100 to 24000, 44100 to 16000, 16000 to 24000, 8000 to 24000, 24000 to 48000, 24000 to 24000)) {
            val what = "$from to $to"
            val convert = AudioResampler(from.toDouble(), to.toDouble())
            var out = FloatArray(0)
            for (i in 0..<from step 1024) out += convert(hum(1024, from.toDouble(), offset = i))
            val seconds = ceil(from / 1024.0) * 1024 / from
            assertTrue(what, abs(out.size - to * seconds) < 32 * maxOf(1.0, to / from.toDouble()))
            val crossings = (1..<out.size).count { out[it - 1] < 0 && out[it] >= 0 }
            assertTrue(what, abs(crossings - 440 * seconds) < 3)
            // Leave out the first moment, where the note itself begins with a step.
            val middle = out.copyOfRange(200, out.size - 200)
            assertTrue(what, middle.max() > 0.49 && middle.max() < 0.51)
            // No click where pieces meet: a note this low never jumps from one sample to the next.
            val jump = (1..<middle.size).maxOf { abs(middle[it] - middle[it - 1]) }
            assertTrue(what, jump < 0.5 * 2 * PI * 440 / to * 1.05)
        }
    }
    @Test fun resamplingKeepsHissOut() {
        // 15 kHz cannot exist at 16 kHz; averaging would turn it into a whistle at 1 kHz.
        val out = AudioResampler(48000.0, 16000.0)(hum(48000, 48000.0, hz = 15000.0))
        assertTrue(AudioPCM.level(out.copyOfRange(200, out.size)) < 0.002)
    }
    @Test fun pcm() {
        assertEquals(listOf(0, 50, 100, -100, 0), AudioPCM.samples(AudioPCM.data(floatArrayOf(0f, 0.5f, 2f, -2f, Float.NaN))).map { round(it * 100).toInt() })
        assertArrayEquals(byteArrayOf(0xFF.toByte(), 0x7F), AudioPCM.data(floatArrayOf(1f)))
        assertEquals(listOf(4096, 4096, 1808), AudioPCM.split(ByteArray(10_000) { 1 }, 4097).map { it.size })
        assertTrue(AudioPCM.split(ByteArray(0), 4096).isEmpty())
        assertTrue(AudioPCM.level(FloatArray(0)) == 0f && abs(AudioPCM.level(hum(48000, 48000.0)) - 0.3535) < 0.001)
        assertTrue(AudioPCM.level(floatArrayOf(Float.NaN)) == 0f)
    }
    @Test fun playoutGathersThenPlaysEverythingInOrder() {
        val speaker = AudioPlayout(1000.0, lead = 0.05)
        assertTrue(!speaker.speaking && speakerPlays(speaker, 10).all { it == 0f })
        val sound = FloatArray(100) { it + 1f }
        speaker.push(sound.copyOfRange(0, 30))
        assertTrue("30 ms are too few to begin", speakerPlays(speaker, 20).all { it == 0f })
        speaker.push(sound.copyOfRange(30, 100))
        assertTrue(abs(speaker.unplayed - 0.1) < 1e-9 && speaker.speaking)
        assertArrayEquals(sound.copyOfRange(0, 70), speakerPlays(speaker, 70), 0f)
        assertTrue(speaker.level > 0)
        assertArrayEquals(sound.copyOfRange(70, 100) + FloatArray(40), speakerPlays(speaker, 70), 0f)
        assertTrue("The room still hears the end", speaker.unplayed == 0.0 && speaker.speaking)
        speakerPlays(speaker, 400)
        assertTrue(!speaker.speaking && speaker.level == 0f)
    }
    @Test fun aShortReplyIsNotHeldBack() {
        val speaker = AudioPlayout(1000.0, lead = 0.05)
        speaker.push(floatArrayOf(1f, 2f, 3f))
        assertEquals(listOf(1f, 2f, 3f), (0..<5).flatMap { speakerPlays(speaker, 20).toList() }.filter { it != 0f })
    }
    @Test fun aStutterMakesItGatherMore() {
        val speaker = AudioPlayout(1000.0, lead = 0.05)
        fun piece() = FloatArray(60) { 1f }
        speaker.push(piece()); speakerPlays(speaker, 100); speaker.push(piece())
        assertTrue("The first gap is still short", speakerPlays(speaker, 20).any { it == 1f })
        speakerPlays(speaker, 100)
        speaker.push(piece())
        assertTrue("After a stutter 60 ms are too few", speakerPlays(speaker, 20).none { it == 1f })
    }
    @Test fun flushStopsAtOnceWithoutAClick() {
        val speaker = AudioPlayout(48000.0)
        speaker.push(FloatArray(48000) { 0.5f })
        speakerPlays(speaker, 12000)
        assertEquals(0.75, speaker.flush(), 1e-9)
        val after = speakerPlays(speaker, 1000)
        assertTrue(after[0] == 0.5f && after[239] < 0.01 && after.drop(240).all { it == 0f })
        assertTrue((1..<after.size).all { abs(after[it] - after[it - 1]) < 0.01 })
        assertEquals(0.0, speaker.flush(), 0.0)
    }
    @Test fun aNewReplyRightAfterAFlushIsWhole() {
        val speaker = AudioPlayout(1000.0, lead = 0.05)
        speaker.push(FloatArray(500) { 1f }); speakerPlays(speaker, 100)
        speaker.flush()
        // It comes before the speaker's thread has even noticed the flush, and in pieces the hardware asks for.
        speaker.push(FloatArray(70) { 2f })
        val out = (0..<30).flatMap { speakerPlays(speaker, 3).toList() }
        assertEquals(70, out.count { it == 2f })
        assertEquals("Five fading samples of the old one", 5, out.count { it > 0f && it != 2f })
        speaker.push(FloatArray(500) { 1f })
        assertEquals("Nothing was playing: it goes without a sound", 0.5, speaker.flush(), 1e-9)
        assertTrue(speakerPlays(speaker, 200).all { it == 0f })
    }
    @Test fun echoGuard() {
        // The same cases as the dashboard's own test.
        var guardian = EchoGuard()
        fun say(volume: Float, speaking: Boolean) = guardian.check(AudioPCM.level(hum(1024, 48000.0, volume)), 1024 / 48000.0, speaking)
        assertEquals(EchoGuard.Verdict.open, say(0.4f, false))
        repeat(100) { assertEquals(EchoGuard.Verdict.echo, say(0.08f, true)) }
        val heard = List(20) { say(0.5f, true) }
        assertTrue(heard.first() == EchoGuard.Verdict.echo && heard.count { it == EchoGuard.Verdict.interrupt } == 1 && heard.last() == EchoGuard.Verdict.open)
        assertTrue(say(0.08f, false) == EchoGuard.Verdict.open && say(0.08f, true) == EchoGuard.Verdict.echo)
        guardian = EchoGuard(cancelled = true)
        repeat(100) { assertEquals(EchoGuard.Verdict.open, say(0.01f, true)) }
        assertEquals(1, List(20) { say(0.3f, true) }.count { it == EchoGuard.Verdict.interrupt })
    }
    @Test fun outboxKeepsOrderAndLetsUrgentGoFirst() = alone {
        val box = AudioOutbox()
        box.put(SocketFrame.Text("a")); box.put(byteArrayOf(9, 1, 2), 1, 2); box.put(SocketFrame.Text("now"), urgent = true)
        assertEquals(6, box.bytes)
        assertEquals(listOf("now", "a", "1 2"), List(3) { told(box.next()) })
        assertEquals(0, box.bytes)
        val later = async { box.next() }
        yield()
        box.put(SocketFrame.Text("late"))
        assertEquals("late", told(later.await()))
        // Whoever stops waiting must not take the wake-up of the next one with them.
        val gone = async { box.next() }
        yield(); gone.cancel()
        val last = async { box.next() }
        yield()
        box.put(SocketFrame.Text("still there"))
        assertEquals("still there", told(last.await()))
        val end = async { box.next() }
        yield()
        box.close()
        assertNull(end.await()); box.put(SocketFrame.Text("x")); assertNull(box.next())
    }
    @Test fun theThreadsOfTheHardwareAskForNoMemory() {
        val line = VoiceLine()
        val box = AudioOutbox()
        line.open(24000.0, 24000.0, box)
        line.play(AudioPCM.data(hum(24000 * 30, 24000.0)))
        val link = LiveSessionLink()
        val heard = hum(480, 48000.0)
        val out = FloatArray(480)
        alone {
            // Each round sends what the last one brought in, as the network does from its own thread.
            suspend fun round(): Long {
                val before = allocated()
                repeat(20) { line.hear(heard, 48000.0); link.hear(heard, 48000.0); line.speaker.pull(out) }
                val used = allocated() - before
                while (box.bytes > 0) box.next()
                return used
            }
            repeat(20) { round() }
            assertTrue("The best of a few: the first ones still load classes", List(10) { round() }.min() < 200)
        }
    }
    private val threads = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
    private fun allocated() = threads.getThreadAllocatedBytes(Thread.currentThread().threadId())
}
