package technology.tiny.quack.kit

import java.time.Instant
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Who gets what, and what the person is asked before it goes there. */
class SharingTests {
    private val home = Dashboard("https://home.example.com".toHttpUrl(), "t", "p1")
    private val other = Dashboard("https://friend.example.com".toHttpUrl(), "u", "p2")
    private fun store() = Consent(MemoryDefaults())
    private fun settings(provider: String, vararg more: Pair<String, Any?>, keys: List<String> = emptyList(), locked: Boolean = false): Settings {
        val options = listOf("local", "anthropic", "openai", "gemini", "bedrock", "ollama", "compatible").map { id ->
            val one = mapOf("id" to id, "label" to id.titled, "model" to "m", "key" to "", "has_key" to (id in keys), "generation" to json())
            if (id == provider) one + more else one
        }
        return json("agent" to mapOf("provider" to provider, "locked" to locked, "options" to options)).read(Settings)!!
    }
    private fun voice(provider: String, ready: Boolean = true) = json("provider" to provider, "ready" to ready).read(VoiceInfo)!!
    private fun messages(settings: Settings) = Sharing.made(SharedKind.messages, settings, null)

    @Test fun theServiceIsNamed() {
        for ((id, name) in mapOf("anthropic" to "Anthropic", "openai" to "OpenAI", "gemini" to "Google", "bedrock" to "Amazon Web Services")) {
            val one = messages(settings(id))!!
            assertTrue(one.names == name && one.title == "Send your messages to $name?" && one.service?.page != null)
            assertEquals("Open Quack first. It asks you once before your words go to $name.", one.refusal())
        }
    }
    @Test fun nothingToAskWhenNothingLeavesHome() {
        assertNull(messages(settings("local", keys = listOf("openai"))))
        assertNull(messages(settings("anthropic", locked = true)))
        for (url in listOf(
            "http://127.0.0.1:11434", "http://10.0.7.2:1234/v1", "http://mac.local:1234", "http://ollama:11434", "http://box.lan/v1", "http://host.docker.internal:11434", "http://[::1]:11434",
        )) {
            assertNull(url, messages(settings("ollama", "url" to url)))
            assertNull(url, Sharing.made(SharedKind.thinker, settings("compatible", "url" to url), null))
        }
    }
    @Test fun aModelSomewhereElseIsNamedByItsAddress() {
        assertEquals("models.example.com", messages(settings("compatible", "url" to "https://models.example.com/v1"))?.names)
        assertEquals("8.8.8.8", messages(settings("ollama", "url" to "http://8.8.8.8:11434"))?.names)
        // Ollama runs its cloud models on its own servers, whatever the address says.
        assertEquals("Ollama", messages(settings("ollama", "url" to "http://127.0.0.1:11434", "model" to "glm:cloud"))?.names)
        // An answer that says nothing about the model must not pass as one that shares nothing.
        assertEquals("an AI service", messages(json().read(Settings)!!)?.names)
        assertEquals("an AI service", messages(settings("anthropic", "has_key" to null))?.names)
    }
    @Test fun everybodyWhoGetsSomethingIsInTheQuestion() {
        val key = listOf("openai")
        // A film goes to OpenAI even when another service writes the answers.
        val chat = messages(settings("anthropic", keys = key))!!
        assertTrue(chat.names == "Anthropic and OpenAI" && "To OpenAI: short films an agent takes with the duck's camera" in chat.points)
        val call = Sharing.made(SharedKind.voice, settings("anthropic", keys = key), voice("nova"))!!
        assertEquals("Send your voice to Amazon Web Services?", call.title)
        assertEquals(listOf("Amazon Web Services", "Anthropic", "OpenAI"), call.services.map { it.name })
        // One service for all of it is named once.
        val same = Sharing.made(SharedKind.voice, settings("openai", keys = key), voice("openai"))!!
        assertTrue(same.services.size == 1 && same.looks == null && same.films == null)
        // The model at home writes, but films still go out.
        val films = messages(settings("ollama", "url" to "http://127.0.0.1:11434", keys = key))!!
        assertTrue(films.service == null && films.title == "Send films from the duck's camera to OpenAI?" && films.points.size == 1)
        assertNull(Sharing.made(SharedKind.voice, settings("anthropic"), voice("openai", ready = false)))
        assertEquals("OpenAI", Sharing.made(SharedKind.live, settings("openai"), null)?.names)
    }

    @Test fun anAnswerCountsForItsDashboardKindAndServices() {
        val book = store()
        val chat = messages(settings("anthropic"))!!
        val eye = Sharing.made(SharedKind.thinker, settings("anthropic"), null)!!
        assertFalse(book.allows(chat, home))
        book.allow(chat, home)
        assertTrue(book.allows(chat, home) && !book.allows(eye, home) && !book.allows(chat, other))
        // Somebody new gets something: that is a new question. The old answer stays good.
        val more = messages(settings("anthropic", keys = listOf("openai")))!!
        assertFalse(book.allows(more, home))
        book.allow(more, home)
        assertTrue(book.allows(more, home) && book.allows(chat, home))
        book.revoke(SharedKind.messages, home)
        assertFalse(book.allows(chat, home))
        // One dashboard at a time, like the key.
        book.allow(chat, home); book.allow(chat, other)
        assertTrue(!book.allows(chat, home) && book.allows(chat, other))
        book.forget()
        assertTrue(book.grants(other).isEmpty())
    }
    @Test fun aQuestionFromAShortcutWaitsAWhile() {
        val book = store()
        val now = Instant.now()
        book.want(SharedKind.messages, now.minusSeconds(30))
        assertTrue(book.wanted() == SharedKind.messages && book.wanted(within = 10.0) == null)
        book.allow(messages(settings("gemini"))!!, home)
        assertNull(book.wanted())
        book.want(SharedKind.voice, now.minusSeconds(3600))
        assertNull(book.wanted())
    }
    @Test fun theDemoNeverAsks() = alone {
        val api = API(Dashboard.demo, consent = store())
        // It shows a model of OpenAI, as a part of the simulation.
        for (kind in SharedKind.entries) { assertNull(api.sharing(kind)); api.permit(kind) }
    }
    @Test fun nothingStandsInFrontOfAStop() {
        for (text in listOf("Stop", "stop!", "Please stop now.", "STOP everything", "Halt", "freeze, all ducks")) assertTrue(text, StopWords.isAll(text))
        for (text in listOf("", "please", "Stop and tell me what you see", "Don't stop", "Stop Sky", "stopwatch")) assertFalse(text, StopWords.isAll(text))
        val names = listOf("Sky", "Puddle Two")
        assertTrue(StopWords.isAll("Sky, stop", names) && StopWords.isAll("stop Puddle Two and Sky", names))
        assertFalse(StopWords.isAll("Sky, look left", listOf("Sky")) || StopWords.isAll("Stop Waddles", listOf("Sky")))
    }
    /** The phone passes the answers on with the key. */
    @Test fun theWatchFollowsThePhone() {
        val phone = store()
        val chat = messages(settings("openai"))!!
        phone.allow(chat, home)
        val sent = JSON.of(phone.grants(home)).line
        val watch = store()
        watch.set(JSON.parse(sent)!!.read(Consent.grants)!!, home)
        assertTrue(watch.allows(chat, home))
        // Taken back on the phone, or no dashboard any more.
        watch.set(emptyMap(), home)
        assertFalse(watch.allows(chat, home))
        assertNotNull(phone.grants(home)["messages"])
    }
}
