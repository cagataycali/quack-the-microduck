package technology.tiny.quack.kit

import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.toList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The question before anything goes to an AI service, against the real server. The model is at an address that does not
 * exist (`.invalid`), so nothing here reaches a provider, also when the test says yes.
 */
class SharingLiveTests {
    private suspend fun OwnDashboard.phone() = API(pair("Test phone"), consent = Consent(MemoryDefaults()))
    private suspend fun API.choose(url: String) { save(Preferences(settings(), ModelChoice("compatible", "tiny", apiKey = "not-a-real-key", url = url))) }
    private suspend fun API.words(text: String): String = ask(text, peer = "").filterIsInstance<Part.Text>().toList().joinToString("") { it.text }
    private suspend fun API.thinker() = agents().thinkers.getValue("duck")

    @Test fun nothingLeavesBeforeAYes() = owning { place ->
        val api = place.phone()
        val phone = api.dashboard
        // A new dashboard has only its built-in commands: no question, and the answer comes.
        for (kind in listOf(SharedKind.messages, SharedKind.voice, SharedKind.thinker)) assertNull(api.sharing(kind))
        assertTrue(api.words("status").isNotEmpty())

        // The owner chooses a model at home: still no question.
        api.choose("http://127.0.0.1:9/v1")
        assertNull(api.unasked(SharedKind.messages))
        // And one somewhere else.
        api.choose("https://models.invalid/v1")
        val sharing = api.unasked(SharedKind.messages)!!
        assertEquals("models.invalid", sharing.names)

        // Every way in says no before the dashboard hears a word.
        val before = api.history().size
        assertEquals(QuackError.AskFirst(sharing), failure { api.words("Hello duck") })
        assertEquals(QuackError.AskFirst(sharing), failure { api.remember("I live in the kitchen") })
        val thinks = QuackError.AskFirst(api.unasked(SharedKind.thinker)!!)
        assertEquals(thinks, failure { api.thinkNow("duck") })
        val wish = api.thinker().settings.copy(on = true, minutes = 240)
        assertEquals(thinks, failure { api.set(wish, "duck") })
        val now = api.agents()
        assertTrue(api.history().size == before && now.notes.isEmpty() && now.thinkers["duck"]?.on == false)
        // What sends nothing needs no answer.
        assertEquals(false, api.set(wish.copy(on = false, gestures = false), "duck").thinkers["duck"]?.on)
        api.stop()

        // A yes to messages is no yes to the Thinker.
        api.consent.allow(sharing, phone)
        assertEquals(1, api.remember("I live in the kitchen").notes.size)
        assertEquals(thinks, failure { api.thinkNow("duck") })
        // Now the message reaches the dashboard, which cannot reach that model.
        try { api.words("Hello duck") } catch (e: QuackError) { assertFalse("Asked again after a yes", e is QuackError.AskFirst) }
        assertTrue(api.history().any { it.text == "Hello duck" })

        // The owner changes to another service: a new question. Back to the first: none.
        api.choose("https://other.invalid/v1")
        assertEquals("other.invalid", api.unasked(SharedKind.messages)?.names)
        api.choose("https://models.invalid/v1")
        assertNull(api.unasked(SharedKind.messages))
        api.consent.revoke(SharedKind.messages, phone)
        assertEquals(QuackError.AskFirst(sharing), failure { api.words("Hello again") })
    }
    /** The dashboard's own words for a stop must cover every one that skips the question here. */
    @Test fun aStopIsObeyedWithoutAQuestion() = owning { place ->
        val api = place.phone()
        api.choose("https://models.invalid/v1")
        for (text in listOf("Stop", "Please stop now.", "stop Sky", "Sky, halt!", "Freeze, all ducks", "stop that and stop walking, everyone", "Stop the flock", "stop both robots")) {
            assertTrue(text, api.words(text).isNotEmpty())
        }
        assertNull(api.consent.wanted())
        val more = "Stop and tell me what you see"
        assertEquals(QuackError.AskFirst(api.unasked(message = more)!!), failure { api.words(more) })
    }
    /** Whoever opens these sockets without asking gets nothing through. */
    @Test fun theSocketsStayShutUntilAYes() = owning { place ->
        val api = place.phone()
        api.set(voice = "gemini", apiKey = "not-a-real-key")
        val sharing = api.unasked(SharedKind.voice)!!
        val live = api.unasked(SharedKind.live)!!
        assertEquals(QuackError.AskFirst(sharing), failure { api.socket("/ws/voice").send(SocketFrame.Text("p")) })
        assertEquals(QuackError.AskFirst(live), failure { api.socket("/ws/thinker").receive() })
        assertFalse(api.agents().voice.active)
        // One that is closed while it still asks never opens.
        val left = api.socket("/ws/thinker")
        left.close()
        assertTrue(failure { left.receive() } is SocketClosed)
        // After a yes the dashboard answers, here because this start is wrong.
        api.consent.allow(live, api.dashboard)
        val open = api.socket("/ws/thinker")
        open.send(SocketFrame.Text(json("peer" to "p", "duck" to "nobody", "epoch" to 0, "seconds" to 4).line))
        val said = JSON.parse((open.receive() as SocketFrame.Text).text)!!
        assertEquals("end", said["type"].string)
        assertNotEquals("", said["text"].string)
        open.close()
    }
    /** The owner changes the service on another screen. The very next message must know. */
    @Test fun aChangeSomewhereElseCountsAtOnce() = owning { place ->
        val api = place.phone()
        api.choose("https://models.invalid/v1")
        api.consent.allow(api.unasked(SharedKind.messages)!!, api.dashboard)
        assertNull(api.unasked(SharedKind.messages))
        place.owner.choose("https://other.invalid/v1")
        assertEquals("other.invalid", api.unasked(SharedKind.messages)?.names)
    }
    @Test fun aThinkerSomebodyElseStarted() = owning { place ->
        val api = place.phone()
        api.choose("https://models.invalid/v1")
        val wish = api.thinker().settings.copy(on = true, minutes = 240, gestures = true)
        // The owner's own screen switches it on; it has no phone to ask on.
        place.owner.call("PUT", "/api/agents/thinker/duck", JSON, wish)
        // Letting it do less, or nothing, needs no question.
        assertEquals(false, api.set(wish.copy(gestures = false), "duck").thinkers["duck"]?.gestures)
        assertEquals(false, api.set(wish.copy(on = false), "duck").thinkers["duck"]?.on)
        assertTrue(failure { api.set(wish, "duck") } is QuackError.AskFirst)
    }
    @Test fun aCallNamesTheVoiceService() = owning { place ->
        val api = place.phone()
        // Only saved. Nobody calls.
        api.set(voice = "gemini", apiKey = "not-a-real-key")
        val sharing = api.unasked(SharedKind.voice)!!
        assertTrue(sharing.names == "Google" && sharing.looks == null)
        assertEquals(QuackError.AskFirst(sharing), failure { api.startDuckCall("duck", peer = "p") })
        assertEquals(QuackError.AskFirst(sharing), failure { api.permit(SharedKind.voice) })
        assertEquals(SharedKind.voice, api.consent.wanted())
    }
}
