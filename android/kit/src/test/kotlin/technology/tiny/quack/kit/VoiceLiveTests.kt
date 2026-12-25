package technology.tiny.quack.kit

import java.io.File
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Something that hears and plays in real time, on a thread of its own as the hardware has it. */
private class Room(rate: Double = 48_000.0, hear: (FloatArray) -> Unit, speaker: AudioPlayout? = null) {
    @Volatile var volume = 0f
    @Volatile private var over = false
    private val worker = thread(name = "room") {
        val out = FloatArray(960)
        var n = 0
        var next = System.nanoTime()
        while (!over) {
            hear(hum(960, rate, volume, offset = n)); speaker?.pull(out)
            n += 960; next += 20_000_000
            Thread.sleep(maxOf(0, next - System.nanoTime()) / 1_000_000)
        }
    }
    fun close() { over = true; worker.join() }
}

/** It keeps a yes in memory: these tests must not change what the person who runs them allowed. */
private fun open(dashboard: Dashboard): API {
    val api = API(dashboard, consent = Consent(MemoryDefaults()))
    for (kind in listOf(SharedKind.voice, SharedKind.live)) api.consent.set(api.consent.grants(dashboard) + (kind.name to Grant(listOf("openai", "google", "amazon"), instant(0.0))), dashboard)
    return api
}
private suspend fun CoroutineScope.connected(api: API, body: suspend (Flock, String) -> Unit) {
    val flock = Flock(api, this)
    flock.start()
    try {
        until("the link is open", 20.0) { flock.connection == Flock.Connection.open && flock.about.isNotEmpty() }
        val id = flock.about[0].id
        if (flock.duck(id)?.isReal == true) flock.show(id) else flock.rested(id)
        body(flock, id)
    } finally { flock.stop() }
}

/** Whole calls and live sessions against a real dashboard whose speech model is pretend: scripts/kit_voice.sh starts it. */
class VoiceLiveTests {
    private val address = System.getenv("QUACK_VOICE_URL").orEmpty()
    private val key = System.getenv("QUACK_VOICE_KEY")?.let(::File)?.takeIf { it.isFile }?.readText().orEmpty()
    private val real = !System.getenv("QUACK_VOICE_ROBOT").isNullOrEmpty()
    private fun talking(body: suspend CoroutineScope.(Flock, String) -> Unit) {
        assumeTrue("No dashboard with pretend speech", address.isNotEmpty() && key.isNotEmpty())
        alone { connected(open(Dashboard(address.toHttpUrl(), key))) { flock, id -> body(flock, id) } }
    }

    @Test fun aCallWithToolsInterruptionAndANewLink() = talking { flock, id ->
        val line = VoiceLine()
        line.cancelsEcho = true
        val call = VoiceCall(line, alive = { flock.connection == Flock.Connection.open && flock.peer == it }) {
            if (flock.peer.isEmpty()) VoiceCall.Dial.Wait else VoiceCall.Dial.Call(flock.peer, flock.api.socket("/ws/voice"))
        }
        var flushes = 0
        call.onEvent = { if (it == VoiceEvent.Flush) flushes += 1 }
        val room = Room(hear = { line.hear(it, 48_000.0) }, speaker = line.speaker)
        val job = launch { call.run() }
        try {
            room.volume = 0.1f
            until("the call is on", 30.0) { call.state == VoiceCall.State.On }
            until("the first answer plays", 30.0) { "hoping you would call" in call.captions.last && line.speaker.unplayed > 1 }
            // Talking over the duck stops it here at once, and the dashboard agrees. It has to know the duck's own voice first.
            room.volume = 0.005f
            val before = line.speaker.unplayed
            until("it played on") { line.speaker.unplayed < before - 0.7 }
            room.volume = 0.4f
            until("the duck is silent", 30.0) { line.speaker.unplayed == 0.0 }
            until("the dashboard drops the rest too", 30.0) { flushes > 0 }
            room.volume = 0.1f
            // Nobody enabled the real duck's controls, so it says why it did not chirp.
            until("a tool was used", 30.0, { call.captions.lines }) {
                call.captions.lines.mapNotNull { (it.content as? VoiceCaptions.Content.Tool)?.tool }.any { if (real) it.ok == false && "controls" in it.text else it.ok == true }
            }
            // The dashboard hangs up when this phone's link is renewed. The call goes on by itself.
            val peer = flock.peer
            val said = call.captions.lines.size
            flock.stop(); flock.start()
            until("the call reconnects", 30.0) { call.state == VoiceCall.State.Reconnecting }
            until("the call is on again", 30.0) { call.state == VoiceCall.State.On && flock.peer != peer }
            until("they still talk", 30.0) { call.captions.lines.size > said + 1 }
            call.end(); job.join()
            assertEquals(ended(""), call.state)
            quiet(flock)
        } finally { room.close() }
    }
    @Test fun aSecondCallIsRefusedInWords() = talking { flock, _ ->
        fun call() = VoiceCall { VoiceCall.Dial.Call(flock.peer, flock.api.socket("/ws/voice")) }
        val first = call()
        val second = call()
        val job = launch { first.run() }
        until("the call is on", 30.0) { first.state == VoiceCall.State.On }
        second.run()
        assertEquals(ended("Voice is already in use in another tab."), second.state)
        first.end(); job.join()
        quiet(flock)
    }
    @Test fun aLiveSessionWithTheSimulatedDuck() = talking { flock, id ->
        assumeTrue("Only for a simulated duck", !real)
        val picture = File("../../ios/Packages/QuackKit/Tests/QuackKitTests/Fixtures/live-frame.jpg").readBytes()
        val link = LiveSessionLink { if (it >= picture.size) picture else null }
        val start = LiveSessionStart(flock.peer, id, flock.duck(id)!!.live.control.epoch, 4)
        val room = Room(hear = { link.hear(it, 48_000.0) }).also { it.volume = 0.1f }
        try {
            val job = launch { link.run(start, flock.api.socket("/ws/thinker")) }
            until("two turns are done", 30.0, { link.state }) { link.reactions.size >= 2 || link.isOver }
            assertTrue("${link.state}", link.state == LiveSessionLink.State.On && link.reaction?.frames == 16 && !link.reaction?.message.isNullOrEmpty())
            val busy = LiveSessionNeed.missing(flock.api.agents(), flock.duck(id)!!, flock.api.settings(), null, LiveSessionNeed.Permission.granted, LiveSessionNeed.Permission.granted)
            assertTrue("$busy", busy.any { it.id == "live" })
            flock.halt(listOf(id))
            job.join()
            assertTrue("${link.state}", "Controls" in (link.state as LiveSessionLink.State.Ended).reason)
        } finally { room.close() }
    }
    @Test fun aRealDuckWatchesAndListensByItself() = talking { flock, id ->
        assumeTrue("Only for the pretend real duck", real)
        flock.enable(ids = listOf(id))
        until("motion is on and it sees", 30.0) { flock.duck(id)?.live?.let { it.control.armed && it.camera } == true }
        val link = LiveSessionLink()
        var opened = false
        link.openMicrophone = { opened = true }
        val job = launch { link.run(LiveSessionStart(flock.peer, id, flock.duck(id)!!.live.control.epoch, 4), flock.api.socket("/ws/thinker")) }
        until("a turn is done", 40.0, { link.state }) { link.reactions.isNotEmpty() || link.isOver }
        assertTrue("${link.state}", link.duckListens == true && link.reaction?.frames == 16 && !link.reaction?.message.isNullOrEmpty())
        assertFalse("This phone's microphone stays off while the duck listens", opened)
        // The pretend duck calls a gesture its walking policy, and the dashboard then switches a real duck's controls off. So
        // only the first turn is certain here.
        (link.state as? LiveSessionLink.State.Ended)?.let { assertTrue(it.reason, "Controls" in it.reason) }
        link.end(); job.join()
        flock.halt(listOf(id))
    }
    @Test fun aCallThroughTheDuck() = talking { flock, id ->
        assumeTrue("Only for the pretend real duck", real)
        // The program that lends the duck's microphone needs a moment to connect.
        var info = flock.api.agents()
        while (info.voice.devices.firstOrNull()?.connected != true) info = flock.api.agents()
        val call = VoiceDuckCall(id, flock)
        val job = launch { call.run(0.3) }
        until("the call is on", 30.0) { call.state == VoiceCall.State.On }
        until("the words come from the shared conversation", 30.0) { call.captions.lines.size >= 2 }
        call.end(); job.join()
        quiet(flock)
        // Hung up before the dashboard has even answered: it must not go on there.
        val hasty = VoiceDuckCall(id, flock)
        val start = launch { hasty.run(0.3) }
        until("it starts", 5.0) { start.isActive }
        hasty.end(); start.cancel(); start.join()
        quiet(flock)
    }
    /** Nothing is left running on the dashboard. */
    private suspend fun quiet(flock: Flock) {
        val limit = Clock.now() + 5
        while (flock.api.agents().voice.let { voice -> voice.active || voice.devices.any { it.active } }) assertTrue("The call goes on without this phone", Clock.now() < limit)
    }
}

/** Against the dashboard that scripts/kit.sh starts for every run. It has no model, so it says no to both sockets, in its own words. */
class VoiceWithoutModelTests {
    @Test fun bothSocketsAnswerInWords() = alone {
        connected(open(localDashboard())) { flock, id ->
            val call = VoiceCall { VoiceCall.Dial.Call(flock.peer, flock.api.socket("/ws/voice")) }
            call.run()
            assertEquals(ended("Add an API key for OpenAI under Agents."), call.state)
            val link = LiveSessionLink()
            link.run(LiveSessionStart(flock.peer, id, 0, 4), flock.api.socket("/ws/thinker"))
            assertEquals(LiveSessionLink.State.Ended("Select GPT-6.3 Astra in Settings and start again."), link.state)
            // A start the dashboard cannot read is refused in words too, not by a silent close.
            val wrong = LiveSessionLink()
            wrong.run(LiveSessionStart(flock.peer, id, 0, 5), flock.api.socket("/ws/thinker"))
            assertEquals(LiveSessionLink.State.Ended("Check the selected duck and timing."), wrong.state)
            val granted = LiveSessionNeed.Permission.granted
            assertEquals("model", LiveSessionNeed.missing(flock.api.agents(), flock.duck(id)!!, flock.api.settings(), flock.whyNot, granted, granted).first().id)
            val there = VoiceDuckCall(id, flock)
            there.run(0.1)
            assertEquals(ended("Duck audio requires a physical duck and HTTPS."), there.state)
        }
    }
}
