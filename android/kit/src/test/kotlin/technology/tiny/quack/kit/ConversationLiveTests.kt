package technology.tiny.quack.kit

import java.io.File
import java.net.ServerSocket
import java.nio.file.Files
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.takeWhile
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The real dashboard, set up for good and not as a preview, so its agents are unlocked: private data, a simulated duck
 * and a phone key from a real pairing. It inherits nothing from this shell, so no model key can reach it, and no test
 * here switches on anything that would talk to a provider or to Telegram.
 */
private object ConversationServer {
    private var api: API? = null
    suspend fun api(): API = api ?: start().also { api = it }

    private suspend fun start(): API {
        val port = ServerSocket(0).use { it.localPort }
        val origin = "http://127.0.0.1:$port"
        val owner = "${UUID.randomUUID()}${UUID.randomUUID()}"
        val folder = Files.createTempDirectory("quack-conversation").toFile()
        val process = ProcessBuilder(File(dashboardCode, ".venv/bin/python").path, "-m", "app", "--port", "$port").directory(dashboardCode)
            .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD)
            .apply {
                environment().clear()
                environment() += mapOf(
                    "PATH" to "/usr/bin:/bin", "HOME" to folder.path, "DUCK_DATA" to folder.path, "DUCK_ORIGIN" to origin,
                    "DUCK_OWNER_TOKEN" to owner, "PYTHONDONTWRITEBYTECODE" to "1", "AWS_EC2_METADATA_DISABLED" to "true",
                )
            }.start()
        Runtime.getRuntime().addShutdownHook(Thread { process.destroy(); folder.deleteRecursively() })
        val boss = API(Dashboard(origin.toHttpUrl(), owner))
        val limit = Clock.now() + 60
        while (runCatching { boss.data("/api/health", timeout = 1.0) }.isFailure) {
            assertTrue("The dashboard did not start", process.isAlive && Clock.now() < limit)
            delay(200)
        }
        val link = boss.call("POST", "/api/phones/pairing", JSON, json("name" to "Test phone"))["link"].string.orEmpty()
        return API(API.pair(PairingLink(link)!!), consent = Consent(MemoryDefaults()))
    }
}

/** Everything Talk and Agents ask the dashboard for, against its real code. */
class ConversationLiveTests {
    private suspend fun api(): API { testDashboard(); return ConversationServer.api() }
    private suspend fun CoroutineScope.connected(body: suspend (Flock) -> Unit) {
        val flock = Flock(api(), this)
        flock.start()
        until("the link is open") { flock.connection == Flock.Connection.open && flock.about.isNotEmpty() && flock.peer.isNotEmpty() }
        try { flock.rested(flock.about[0].id); body(flock) } finally { flock.stop() }
    }
    /** Sends a message the way `ChatModel` does. */
    private suspend fun say(text: String, c: Conversation, flock: Flock) {
        c.send(text, newest = flock.lastChat)
        flock.api.ask(text, flock.peer).collect(c::hear)
        c.finish()
    }
    private suspend fun refused(text: String, job: suspend () -> Unit) {
        val why = failure(job)
        assertTrue("$why", why is QuackError.Refused && text in why.text)
    }

    @Test fun anAnswerStreamsAndTheHistoryTakesOver() = alone {
        connected { flock ->
            val c = Conversation()
            c.take(newer = flock.api.history(), after = 0)
            val before = c.cursor
            say("battery", c, flock)
            val tool = c.answer?.parts?.first() as Part.Tool
            assertTrue("$tool", tool.name == "status" && tool.ok == true && tool.ms != null && tool.input != null && tool.text.isNotEmpty())
            assertTrue("attery" in c.answer!!.text)
            val ids = c.entries().map { it.id }
            c.take(newer = flock.api.history(after = before), after = before)
            assertTrue(!c.isUnsettled && c.entries().map { it.id } == ids && c.entries().all { it.delivery == Conversation.Delivery.saved })
            assertTrue(c.rows.last().kind == "reply" && c.rows.last().channel == "chat")
            // The live link says that there is something new.
            until("it holds: flock.lastChat == c.cursor") { flock.lastChat == c.cursor }
        }
    }
    @Test fun aDuckActsOnAMessage() = alone {
        connected { flock ->
            val sound = flock.api.settings().sounds.first { it == "chirp" }
            var last = ""
            // On a busy computer the simulation itself can fall behind, and then the dashboard refuses to move the duck.
            repeat(5) {
                val c = Conversation()
                say("look left, then $sound", c, flock)
                val tool = c.answer?.parts?.first() as Part.Tool
                assertTrue("$tool", tool.name == "perform" && tool.ok != null)
                if (tool.ok == true) return@connected
                last = tool.text
                flock.nextState()
            }
            throw AssertionError("The duck never performed: $last")
        }
    }
    @Test fun endingAnAnswerLeavesItsSavedLine() = alone {
        connected { flock ->
            val text = "look left, then wait 5, then look right"
            repeat(5) {
                val c = Conversation()
                val after = flock.lastChat
                c.send(text, newest = after)
                var running = false
                flock.api.ask(text, flock.peer).takeWhile { part ->
                    c.hear(part)
                    if (part is Part.Tool) running = part.ok == null
                    part !is Part.Tool
                }.collect()
                c.stop()
                if (!running) return@repeat
                // The dashboard notices that nobody listens any more, and writes down what it had.
                val limit = Clock.now() + 20
                while (c.isUnsettled && Clock.now() < limit) {
                    delay(100)
                    val from = maxOf(c.cursor, after)
                    c.take(newer = flock.api.history(after = from), after = from)
                }
                assertTrue(!c.isUnsettled)
                assertTrue(c.rows.any { it.kind == "interrupted" } || c.rows.last().kind == "reply")
                flock.halt()
                return@connected
            }
            throw AssertionError("No answer was still running")
        }
    }
    @Test fun refusalsHaveWords() = alone {
        connected { flock ->
            refused("reconnected") { flock.api.ask("battery", "gone").collect() }
            refused("vision-capable") { flock.api.ask("what do you see", flock.peer, picture = true).collect() }
            refused("Frame expired") { flock.api.picture("nothing") }
        }
    }
    @Test fun paging() = alone {
        connected { flock ->
            // "stop" is answered at once, without a model: a quick way to a long history.
            repeat(26) { flock.api.ask("stop", flock.peer).collect() }
            val c = Conversation()
            c.take(newer = flock.api.history(), after = 0)
            assertTrue(c.rows.size == Conversation.PAGE && c.more)
            var pages = 0
            while (c.more && pages < 10) { c.take(older = flock.api.history(before = c.rows.first().id)); pages += 1 }
            assertTrue(!c.more && c.rows.size >= 52 && pages >= 1)
            assertEquals("in order, nothing twice", c.rows.map { it.id }.distinct().sorted(), c.rows.map { it.id })
            assertTrue(flock.api.history(after = c.cursor).isEmpty())
            val log = flock.api.log()
            assertTrue(log.any { it.kind == "stop" } && log.map { it.id } == log.map { it.id }.sorted())
        }
    }
    @Test fun notes() = alone {
        val api = api()
        val text = "The charger is by the shelf ${UUID.randomUUID().toString().take(6)}"
        val note = api.remember("  $text\n").notes.last()
        assertTrue(note.text == text && note.ts > 0)
        assertTrue(api.forget(note = note.id).notes.none { it.id == note.id })
        refused("already gone") { api.forget(note = note.id) }
        refused("Write a note") { api.remember("   ") }
        connected { flock ->
            say("remember that Ada likes chirps", Conversation(), flock)
            assertTrue(api.agents().notes.any { "Ada likes chirps" in it.text })
        }
    }
    @Test fun theThinker() = alone {
        val api = api()
        val duck = "duck"
        assertTrue(!api.agents().locked)
        for (minutes in ThinkerSettings.paces) {
            val on = minutes % 2 == 1
            val wanted = ThinkerSettings(on = false, minutes = minutes, gestures = on, telegram = on, photos = !on, senses = false, speak = !on)
            val kept = api.set(thinker = wanted, duck = duck).thinkers.getValue(duck)
            assertTrue(kept.settings == wanted && kept.state == "off" && kept.words == "Off")
        }
        // The rules this app explains are the dashboard's own.
        val info = api.agents()
        val rules = ThinkerRules(info, Duck(About(duck, "Duck")), api.settings())
        assertTrue(!info.model && rules.think != null)
        val now = info.thinkers.getValue(duck).settings
        refused("model provider") { api.set(thinker = now.copy(on = true), duck = duck) }
        refused("GPT-6.3 Astra") { api.set(thinker = now.copy(on = false, minutes = 0, senses = true), duck = duck) }
        refused("busy or off") { api.thinkNow(duck) }
    }
    @Test fun telegram() = alone {
        val api = api()
        refused("Paste a bot token") { api.set(telegram = true) }
        refused("whole token") { api.set(telegram = false, token = "nonsense") }
        // Saved but never switched on, so nothing leaves this computer.
        val saved = api.set(telegram = false, token = "12345678:" + "x".repeat(35)).telegram
        assertTrue(saved.hasToken && !saved.on && saved.words == "Off" && saved.people.isEmpty())
        refused("Turn the bot on") { api.telegramLink() }
        refused("not connected") { api.remove(telegramPerson = 1L) }
        assertTrue(!api.set(telegram = false, token = "").telegram.hasToken)
    }
    @Test fun theVoice() = alone {
        val api = api()
        val first = api.agents().voice
        assertTrue(!first.ready && first.words == "Needs a key" && first.options.size >= 3)
        val option = first.options.first { it.key }
        val voice = option.voices.last()
        val secret = "test-only-${UUID.randomUUID()}"
        val set = api.set(voice = option.id, model = option.model, sound = voice, apiKey = secret).voice
        assertTrue(set.ready && set.current?.voice == voice && set.current?.hasKey == true && set.words == "Ready")
        assertTrue("a key never comes back", secret !in api.data("/api/agents").decodeToString())
        // Without a key the saved one stays.
        assertTrue(api.set(voice = option.id, model = option.model, sound = option.voices[0]).voice.current?.hasKey == true)
        refused("listed voices") { api.set(voice = option.id, model = option.model, sound = "nobody") }
        assertTrue("an empty key takes it away", !api.set(voice = option.id, model = option.model, sound = voice, apiKey = "").voice.ready)
    }
    @Test fun aSimulatedDuckHasNoMicrophone() = alone {
        connected { flock ->
            val api = flock.api
            val why = "physical duck"
            assertTrue(api.agents().voice.devices.isEmpty())
            refused(why) { api.pairAudio("duck") }
            refused(why) { api.unpairAudio("duck") }
            // A call sends what is said to an AI service, so the person is asked before the dashboard is.
            val option = api.agents().voice.options.first { it.key }
            suspend fun key(key: String) = api.set(voice = option.id, model = option.model, sound = option.voices[0], apiKey = key)
            key("test-only-${UUID.randomUUID()}")
            val caller = API(api.dashboard, consent = Consent(MemoryDefaults()))
            val sharing = caller.unasked(SharedKind.voice)!!
            assertEquals(QuackError.AskFirst(sharing), failure { caller.startDuckCall("duck", flock.peer) })
            caller.consent.allow(sharing, api.dashboard)
            refused(why) { caller.startDuckCall("duck", flock.peer) }
            key("")
            // Hanging up is always allowed, also when no call runs.
            assertTrue(api.stopDuckCall("duck").voice.devices.isEmpty())
        }
    }
    @Test fun keepingTheControlsOn() = alone {
        connected { flock ->
            // The Thinker screen asks for it also when the controls are on already.
            repeat(2) {
                assertTrue("Motion is on" in flock.send("arm", mapOf("keep" to true), ids = listOf("duck")) { it.live.online })
                flock.nextState()
            }
        }
    }
    @Test fun aPreviewSaysThatItIsLocked() = alone {
        val api = API(localDashboard())
        val info = api.agents()
        assertTrue(info.locked)
        refused("preview") { api.set(thinker = info.thinkers.getValue("duck").settings, duck = "duck") }
    }
}
