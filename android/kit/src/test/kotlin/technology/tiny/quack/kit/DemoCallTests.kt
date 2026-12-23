package technology.tiny.quack.kit

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The app's own calls and live sessions with the demo. They bring threads and a clock of their own, so here the demo's
 * clock really runs, eight times as fast as a phone's.
 */
class DemoCallTests {
    private object Fast : DemoClock by DemoClock.Phone {
        override val uptime get() = Clock.now() * 8
        override suspend fun sleep(seconds: Double) = DemoClock.Phone.sleep(seconds / 8)
    }
    private fun demo(test: suspend CoroutineScope.(API, Flock) -> Unit) = alone {
        DemoTransport.painter = AwtPainter
        val api = API(Dashboard.demo, DemoTransport(Fast))
        val flock = Flock(api, this)
        flock.start()
        try {
            until("the link is open") { flock.connection == Flock.Connection.open && flock.about.isNotEmpty() && flock.peer.isNotEmpty() }
            flock.show("puddle")
            test(api, flock)
        } finally { flock.stop() }
    }

    @Test fun theAppUnderstandsACall() = demo { api, flock ->
        val call = VoiceCall { VoiceCall.Dial.Call(flock.peer, api.socket("/ws/voice")) }
        val job = launch { call.run() }
        fun said(person: Boolean) = call.captions.lines.mapNotNull { (it.content as? VoiceCaptions.Content.Said)?.takeIf { one -> one.person == person && one.final }?.text }
        until("the call", 30.0) { call.state == VoiceCall.State.On }
        until("an answer", 60.0, { call.captions }) { said(false).size > 1 }
        assertTrue("There is sound", call.line.speaker.unplayed > 1)
        assertTrue("${call.captions}", "demo call" in said(false)[0] && said(true).first() == "What do you see?" && "I see" in said(false)[1])
        assertTrue(call.captions.lines.any { line -> (line.content as? VoiceCaptions.Content.Tool)?.tool?.let { it.name == "camera" && it.ok == true } == true })
        val other = VoiceCall { VoiceCall.Dial.Call(flock.peer, api.socket("/ws/voice")) }
        other.run()
        assertEquals(VoiceCall.State.Ended("Voice is already in use in another tab."), other.state)
        call.end()
        job.join()
    }
    @Test fun theAppUnderstandsALiveSession() = demo { api, flock ->
        val picture = byteArrayOf(-1, 0xD8.toByte()) + ByteArray(900) + byteArrayOf(-1, 0xD9.toByte())
        val live = LiveSessionLink { picture }
        live.openMicrophone = {}
        until("the duck") { flock.duck("puddle")?.live?.control?.epoch != null }
        val job = launch { live.run(LiveSessionStart(flock.peer, "puddle", flock.duck("puddle")!!.live.control.epoch, 4), api.socket("/ws/thinker")) }
        val sound = launch { while (true) { live.hear(FloatArray(1600) { 0.01f }, 16_000.0); delay(12) } }
        until("two reactions", 60.0, { "${live.state} ${live.doing}" }) { live.reactions.size > 1 || live.isOver }
        assertEquals("${live.state}", listOf(1, 2), live.reactions.map { it.turn })
        assertTrue(live.reactions.all { it.message.isNotEmpty() && it.frames == 16 })
        flock.halt()
        job.join()
        sound.cancel()
        assertEquals(LiveSessionLink.State.Ended("Controls changed or expired. Start again when ready."), live.state)
    }
}
