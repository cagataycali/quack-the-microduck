package technology.tiny.quack.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ducks, friends, phones and the model settings against the real server. Nothing here reaches a provider. */
class ProvidersLiveTests {
    private fun Flock.isOpen(ducks: Int) = connection == Flock.Connection.open && about.size == ducks && this.ducks.all { it.live.online }

    @Test fun aPhoneRunsTheFlock() = owning { place ->
        val phone = place.pair("Test phone")
        assertTrue(phone.name == "Test phone" && phone.dashboard == "Sky")
        val api = API(phone)
        assertTrue(api.ping() > 0)

        // Ducks: add, change, refuse, remove.
        var book = api.duckBook()
        assertTrue(book.ducks.map { it.name } == listOf("Sky") && !book.bluetooth)
        val next = DuckForm.suggested(book.ducks)
        val id = api.addDuck(next)
        book = api.duckBook()
        val added = book.ducks.first { it.id == id }
        assertTrue(added.name == next.name && added.mode == Mode.sim)
        assertTrue(api.change(id, DuckForm(added).copy(name = "Waddles", color = Shell.graphite)).any { it.id == id && it.name == "Waddles" && it.color == Shell.graphite })
        // The app says the same as the server before it even asks.
        for (bad in listOf(DuckForm("sky"), DuckForm("Kit", mode = Mode.robot), DuckForm("Kit", mode = Mode.robot, host = "kit.local"), DuckForm("Kit", mode = Mode.robot, host = "a..b"))) {
            assertEquals(QuackError.Refused(bad.problem(book)!!), failure { api.addDuck(bad) })
        }

        // The live link with a phone's key, and who is meant.
        val flock = Flock(api, this)
        flock.start()
        until("both ducks are there", 20.0) { flock.isOpen(2) }
        assertTrue(flock.targets.size == 2 && flock.ducks.none { it.versionsDiffer })
        flock.mean(setOf(id))
        assertEquals("Waddles", flock.focus?.name)
        flock.mean(setOf("duck", id))
        until("both may move", now = { flock.whyNot }) { flock.ducks.all { it.ready } }
        assertTrue("Waddles" in flock.send("sound", mapOf("name" to "chirp")))
        flock.halt(listOf(id), release = true)
        until("one is paused") { flock.duck(id)?.live?.control?.paused == true }
        assertEquals(false, flock.duck("duck")?.live?.control?.paused)
        until("its controls can come back") { flock.duck(id)?.canEnable == true }
        flock.enable(ids = listOf(id))
        until("it is ready again") { flock.duck(id)?.ready == true }
        flock.stop()

        assertEquals(listOf("duck"), api.remove(duck = id).map { it.id })
        assertTrue("the last duck stays", failure { api.remove(duck = "duck") } is QuackError)
        assertTrue(api.log().isNotEmpty())
    }

    /** What the "Together" row and the search send, with their own rules for who takes part. */
    @Test fun severalDucksTakeOneCommand() = owning { place ->
        val api = API(place.pair("Test phone"))
        val id = api.addDuck(DuckForm("Waddles"))
        val flock = Flock(api, this)
        flock.start()
        until("both ducks stand", 20.0) { flock.isOpen(2) && flock.ducks.all { it.ready && it.live.seat == false } }
        flock.mean(setOf("duck", id))
        fun stands(duck: Duck) = duck.ready && duck.live.seat == false
        fun sits(duck: Duck) = duck.ready && duck.live.seat == true

        assertTrue("Waddles" in flock.send("seat", mapOf("name" to "sit"), to = ::stands))
        until("both sit", 20.0) { flock.ducks.all(::sits) }
        // Only the one that is meant stands up.
        flock.send("seat", mapOf("name" to "stand"), ids = listOf(id), to = ::sits)
        until("one stands", 20.0) { stands(flock.duck(id)!!) }
        assertEquals(true, flock.duck("duck")?.live?.seat)
        flock.send("seat", mapOf("name" to "stand"), to = ::sits)
        until("both stand", 20.0) { flock.ducks.all { it.free && it.live.seat == false } }

        val face = flock.duck(id)!!.about.expressions.first()
        assertTrue("Waddles" in flock.send("express", mapOf("name" to face)) { it.free && face in it.about.expressions })
        until("both show $face") { flock.ducks.all { it.live.control.effect == face } }
        until("both are done", 30.0) { flock.ducks.all { it.ready } }
        val move = flock.duck(id)!!.about.moves.first().name
        assertTrue("Waddles" in flock.send("move", mapOf("name" to move)) { d -> d.ready && d.about.moves.any { it.name == move } })

        // Motion off stops everything at once, and motion on brings everyone back.
        flock.halt(listOf("duck", id), release = true)
        until("nothing is held") { flock.ducks.all { !it.canRelease && it.live.control.paused } }
        until("the controls can come back", 20.0) { flock.ducks.all { it.canEnable } }
        flock.enable(ids = listOf("duck", id))
        until("both are ready") { flock.ducks.all { it.ready } }
        flock.stop()
    }

    @Test fun friends() = owning { place ->
        val api = API(place.pair("Test phone"))
        for (hours in listOf(1, 24, 168, 720)) {
            assertTrue("#invite=" in api.invite("Ada $hours", listOf("duck"), control = hours > 1, supervised = true, hours = hours)!!)
        }
        val all = api.friends()
        assertTrue(all.size == 4 && all.all { !it.joined && !it.online && it.ducks == listOf("duck") } && !all[0].control)
        assertEquals(3, api.endVisit(all[0].id).size)
        assertTrue(failure { api.invite("Ada", listOf("duck"), control = true, supervised = true, hours = 5) } is QuackError)
    }

    @Test fun modelAndPermissions() = owning { place ->
        val api = API(place.pair("Test phone"))
        var settings = api.settings()
        val agent = settings.agent!!
        assertTrue(!agent.locked && agent.provider == "local" && agent.options.size >= 7)
        settings = api.save(Preferences(settings).copy(personality = "Short and cheerful", agentGestures = false, agentCamera = true))
        assertTrue(settings.personality == "Short and cheerful" && !settings.agentGestures && settings.agentCamera)

        // What a model can do is known without asking its provider.
        val draft = ModelDraft(agent, "openai")!!
        assertEquals("Add an API key for OpenAI", draft.problem)
        assertEquals(QuackError.Refused(draft.problem!!), failure { api.save(Preferences(settings, draft.choice)) })
        draft.model = "gpt-6-sol"
        draft.found = api.modelOptions(draft.lookup!!)
        assertTrue("${draft.found}", draft.efforts.size > 3 && draft.tiers.size == 3 && draft.verbosities.size == 4)

        // A server of one's own at a closed port: the key is stored, never sent back, and dropped with another address.
        val own = ModelDraft(agent, "compatible")!!
        own.url = "http://127.0.0.1:9/v1"; own.model = "tiny"; own.key = ModelDraft.Key.New("not-a-real-key")
        assertEquals(null, own.problem)
        assertEquals(QuackError.Refused("Could not reach OpenAI-compatible."), failure { api.modelNames(own.choice) })
        // The list itself, from a pretend provider on this computer that wants the key.
        val shelf = SafetyServer {
            if (it.startsWith("GET /v1/models") && it.contains("Authorization: Bearer not-a-real-key\r", ignoreCase = true))
                SafetyServer.ok("""{"object":"list","data":[{"id":"tiny","object":"model"},{"id":"small","object":"model"}]}""")
            else "HTTP/1.1 401 No\r\nContent-Type: application/json\r\nContent-Length: 2\r\n\r\n{}"
        }
        val stocked = own.choice.copy(url = "${shelf.url}v1")
        assertEquals(setOf("tiny", "small"), api.modelNames(stocked).toSet())
        assertTrue(failure { api.modelNames(stocked.copy(apiKey = "another-key")) } is QuackError)
        shelf.stop()

        settings = api.save(Preferences(settings, own.choice))
        val saved = ModelDraft(settings.agent!!)!!
        assertTrue(saved.saved.id == "compatible" && saved.model == "tiny" && saved.hasSavedKey && !saved.differs(settings.agent!!))
        assertFalse("the key never comes back", "not-a-real-key" in api.data("/api/config").decodeToString())
        saved.url = "http://127.0.0.1:19/v1"
        settings = api.save(Preferences(settings, saved.choice))
        assertTrue(!saved.hasSavedKey && settings.agent?.current?.hasKey == false)
        settings = api.save(Preferences(settings, ModelDraft(agent, "local")?.choice))
        assertEquals("local", settings.agent?.provider)
    }

    @Test fun aRemovedPhoneIsSignedOut() = owning { place ->
        val phone = place.pair("Lost phone")
        val flock = Flock(API(phone), this)
        flock.start()
        until("the link is open", 20.0) { flock.connection == Flock.Connection.open }
        // A phone may not manage phones; only the owner can.
        assertTrue(failure { API(phone).get("/api/phones", JSON) } is QuackError)
        place.owner.call("DELETE", "/api/phones/${phone.id}", JSON)
        until("the phone is signed out", now = { flock.connection }) { flock.connection == Flock.Connection.signedOut }
        assertEquals(QuackError.SignedOut, failure { API(phone).settings() })
    }

    /** The rest of what this part of the app may send: Telegram, notes, the voice service, recordings and training data. */
    @Test fun smallThings() = owning { place ->
        val api = API(place.pair("Test phone"))
        assertEquals(false, api.set(telegram = false).telegram.on)
        assertTrue("there is no bot yet", failure { api.telegramLink() } is QuackError)
        assertTrue(failure { api.set(telegram = true, token = "not a token") } is QuackError)
        maybe { api.remove(telegramPerson = 5_000_000_000) }
        val notes = api.remember("The kitchen is on the left").notes
        assertEquals(listOf("The kitchen is on the left"), notes.map { it.text })
        assertTrue(api.forget(note = notes[0].id).notes.isEmpty())
        val voice = api.set(voice = "gemini", apiKey = "not-a-real-key").voice
        assertTrue(voice.provider == "gemini" && voice.ready && voice.options.first { it.id == "gemini" }.hasKey)
        api.stopDuckCall("duck")

        api.record("duck", on = true)
        val flock = Flock(api, this)
        flock.start()
        until("it records", 20.0) { flock.duck("duck")?.live?.recording != null }
        api.record("duck", on = false)
        until("it no longer records") { flock.duck("duck")?.live?.recording == null }
        assertTrue(api.recordings("duck").line.length > 10)

        api.runSettings(enabled = true, camera = false, audio = false, text = true)
        assertTrue(api.runs().let { it.enabled && !it.camera && !it.audio && it.text })
        flock.stop()
    }

    /** What only a real robot can do is refused in the dashboard's words, which shows that the question itself was understood. */
    @Test fun whatASimulatedDuckRefuses() = owning { place ->
        val api = API(place.pair("Test phone"))
        val policy = Policy("nobody/nothing", sha = "0".repeat(40))
        val refusals = listOf(
            failure { api.snapshot("duck") }, failure { api.use(policy, "walk", "duck") }, failure { api.report("duck") },
            failure { api.firmware("duck", "no.such.call") }, failure { api.run("no-such-run") },
        )
        for (one in refusals) assertTrue("$one", one is QuackError.Refused && one.text !in listOf("Not Found", "Method Not Allowed"))
        assertTrue(api.getUp("duck", "").isNotEmpty())
    }
}
