package technology.tiny.quack.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProvidersTests {
    private fun provider(text: String) = JSON.parse(text)!!.read(Provider)!!
    private fun openAI() = ModelDraft(provider("""{"id":"openai","label":"OpenAI","model":"big","key":"required","has_key":true,"url":null,"region":null,"generation":{"levels":["low","high","max"],"output":128000,"can_set_verbosity":true,"fast_supported":true,"tier":"auto","effort":"auto","verbosity":"default"}}"""))
    private fun server() = ModelDraft(provider("""{"id":"compatible","label":"OpenAI-compatible","model":"m","key":"optional","has_key":true,"url":"http://a.local/v1","region":null,"generation":{"levels":[],"output":null,"can_set_verbosity":false,"fast_supported":false,"tier":"auto","effort":"auto","verbosity":"default"}}"""))

    @Test fun keepsWhatIsSaved() {
        val draft = openAI()
        assertTrue(draft.problem == null && draft.generation?.output == 128_000 && draft.lookup == null)
        assertEquals(listOf("Highest supported · Max", "Provider default", "Low", "High", "Max"), draft.efforts.map { it.label })
        assertEquals("Fast · 2× token price", draft.tiers.last().label)
        val sent = draft.choice.json.line
        assertTrue(sent, "api_key" !in sent && "effort" !in sent)
    }
    @Test fun anotherModelForgetsTheTuning() {
        val draft = openAI()
        draft.effort = "low"; draft.tier = "fast"
        draft.model = "small"
        assertTrue(draft.effort == null && draft.tier == null && draft.generation == null && draft.efforts.isEmpty())
        assertEquals(ModelChoice("openai", "small"), draft.lookup)
        draft.found = draft.saved.generation
        assertEquals(3, draft.tiers.size)
        draft.model = " "
        assertTrue(draft.problem == "Choose a model" && draft.lookup == null)
    }
    @Test fun keys() {
        val draft = openAI()
        draft.key = ModelDraft.Key.Remove
        assertTrue(draft.choice.apiKey == "" && draft.problem == "Add an API key for OpenAI")
        draft.key = ModelDraft.Key.New("  sk-1\n")
        assertTrue(draft.choice.apiKey == "sk-1" && draft.problem == null)
        assertFalse("a key is never printed", "sk-1" in "${draft.key} ${draft.choice}")
        // The dashboard drops the key when the address changes, so the app says it is not saved.
        val other = server()
        assertTrue(other.hasSavedKey)
        other.url = "http://b.local/v1"
        assertTrue(!other.hasSavedKey && other.problem == null)
        other.url = ""
        assertEquals("Enter the server's base URL", other.problem)
    }
    @Test fun changes() {
        val agent = JSON.parse("""{"provider":"openai","locked":false,"options":[]}""")!!.read(Settings.Agent)!!
        val draft = openAI()
        assertFalse(draft.differs(agent))
        draft.effort = "auto"
        assertFalse(draft.differs(agent))
        draft.effort = "low"
        assertTrue(draft.differs(agent) && server().differs(agent))
        assertNull(ModelDraft(agent))
    }
    @Test fun finder() {
        assertEquals(1, Finder.score("set", "Settings"))
        assertEquals(4, Finder.score("wifi care", "Care", "health wifi"))
        assertTrue(Finder.score("kick right", "Kick right")!! < Finder.score("right", "Kick right")!!)
        assertEquals(1, Finder.score("çağ", "Cagatay"))
        assertTrue(Finder.score("moon", "Moves") == null && Finder.score("  ", "Moves") == null)
    }
}

class DuckFormTests {
    private fun book(bluetooth: Boolean = false) = JSON.parse("""
        {"bluetooth":$bluetooth,"ducks":[
        {"id":"duck","name":"Pip","color":"cream","mode":"sim","host":"","robot_id":"","has_setup":false,"allow_motion":false,"locked":false},
        {"id":"rex","name":"Rex","color":"sky","mode":"robot","host":"rex.local","robot_id":"r1","has_setup":true,"allow_motion":true,"locked":false}]}
    """)!!.read(DuckBook)!!
    private val code = "md1:duck-7:" + "aB".repeat(32)

    @Test fun setupCode() {
        assertEquals(code, SetupCode.find("https://x.example/#s:$code\n"))
        assertTrue(SetupCode.find(code + "0") == null && SetupCode.find("md1:duck:12") == null)
    }
    @Test fun realDucks() {
        val book = book()
        val form = DuckForm("Kit", mode = Mode.robot)
        assertTrue("IP address" in form.problem(book)!!)
        assertTrue("setup code" in form.problem(book(bluetooth = true))!!)
        val placed = form.copy(host = "192.0.2.4")
        assertTrue("setup code" in placed.problem(book)!!)
        assertNull(placed.copy(setup = code).problem(book))
        assertNotNull(placed.copy(setup = code, host = "a..b").problem(book))
        assertFalse("a setup code is never printed", code in "${placed.copy(setup = code)}")
        // Changing one keeps the saved code, and its own name is no clash.
        assertNull(DuckForm(book.ducks[1]).problem(book, "rex"))
    }
    @Test fun names() {
        val book = book()
        assertEquals("Another duck is already called pip", DuckForm(" pip ").problem(book))
        assertTrue(DuckForm("  ").problem(book) != null && DuckForm("Kit").problem(book) == null)
        assertEquals(DuckForm("Sunny", Shell.lavender), DuckForm.suggested(book.ducks))
    }
    @Test fun choosing() = alone {
        // It says hello with three ducks and then stays quiet.
        val (api, _) = scriptedAPI {
            it.say("""{"type":"flock","ducks":[{"id":"a"},{"id":"b"},{"id":"c"}]}""")
            it.say("""{"type":"state","peer":"p","chat":0,"ducks":{"a":{},"b":{},"c":{}}}""")
        }
        val flock = Flock(api, this, open = "a")
        fun meant() = flock.targets.map { it.id }
        flock.start()
        until("the link is open") { flock.connection == Flock.Connection.open }
        assertEquals(listOf("a"), meant())
        flock.mean(setOf("a", "c"))
        assertTrue(flock.open == null && meant() == listOf("a", "c"))
        flock.mean(setOf("b"))
        assertTrue(flock.focus?.id == "b" && meant() == listOf("b"))
        flock.mean(setOf("a", "b", "c"))
        assertEquals(3, meant().size)
        flock.mean(emptySet())
        assertTrue(meant().isEmpty())
        flock.stop()
    }
}
