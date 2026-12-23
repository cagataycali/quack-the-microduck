package technology.tiny.quack.kit

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import technology.tiny.quack.kit.Conversation.Delivery

class ConversationTests {
    private fun user(id: Int, text: String, channel: String = "chat") = Row(id, id.toDouble(), "user", "operator", text, channel)
    private fun reply(id: Int, text: String, channel: String = "chat") = Row(id, id.toDouble(), "reply", "agent", text, channel, parts = listOf(Part.Text(text)))
    private fun users(ids: IntRange) = ids.map { user(it, "$it") }
    private fun lines(c: Conversation, channel: Channel? = null) = c.entries(channel).map { if (it.delivery == Delivery.answering) "…" + c.answer!!.text else it.row.text }
    private fun deliveries(c: Conversation) = c.entries().map { it.delivery }
    private fun ids(c: Conversation) = c.entries().map { it.id }

    @Test fun aMessageKeepsItsPlaceAndItsView() {
        val c = Conversation()
        c.take(newer = listOf(user(1, "hi"), reply(2, "Quack")), after = 0)
        c.send("battery")
        assertTrue(c.isAnswering)
        assertEquals(listOf(Delivery.saved, Delivery.saved, Delivery.sending, Delivery.answering), deliveries(c))
        val ids = ids(c)
        c.hear(Part.Tool("a", "status"))
        c.hear(Part.Tool("a", "status", ok = true, text = "86%"))
        c.hear(Part.Text("It is ")); c.hear(Part.Text("86%"))
        assertTrue(c.answer?.parts?.size == 2 && c.answer?.text == "It is 86%")
        // The history can bring the saved answer before the stream has said that it is done.
        c.take(newer = listOf(user(5, "battery"), reply(9, "It is 86%")), after = 2)
        assertEquals(listOf("hi", "Quack", "battery", "…It is 86%"), lines(c))
        assertEquals(ids, ids(c))
        c.finish()
        assertTrue(!c.isAnswering && !c.isUnsettled)
        assertEquals(listOf("hi", "Quack", "battery", "It is 86%"), lines(c))
        assertEquals("the same views stay", ids, ids(c))
        assertEquals(9, c.cursor)
    }
    @Test fun theAnswerStaysUntilItsSavedLineArrives() {
        val c = Conversation()
        c.send("hello", newest = 40)
        c.hear(Part.Text("Quack")); c.finish()
        assertTrue(c.isUnsettled)
        assertEquals(listOf("hello", "…Quack"), lines(c))
        // An older line with the same words is not ours.
        c.take(newer = listOf(user(12, "hello"), reply(13, "Quack")), after = 0)
        assertTrue(c.isUnsettled)
        assertEquals(listOf("hello", "Quack", "hello", "…Quack"), lines(c))
        c.take(newer = listOf(user(41, "hello"), reply(42, "Quack")), after = 13)
        assertFalse(c.isUnsettled)
        assertEquals(listOf("hello", "Quack", "hello", "Quack"), lines(c))
    }
    @Test fun somebodySaysStopInBetween() {
        val c = Conversation()
        c.send("dance")
        c.hear(Part.Tool("a", "perform"))
        c.take(newer = listOf(user(1, "dance"), user(2, "stop"), reply(3, "Stopped")), after = 0)
        assertEquals(listOf("dance", "stop", "Stopped", "…"), lines(c))
        c.hear(Part.Text("I danced")); c.finish()
        c.take(newer = listOf(reply(4, "I danced")), after = 3)
        assertFalse(c.isUnsettled)
        assertEquals(listOf("dance", "stop", "Stopped", "I danced"), lines(c))
    }
    @Test fun aBrokenStreamThatAnsweredAnyway() {
        val c = Conversation()
        c.send("sing"); c.hear(Part.Text("I "))
        c.fail("The answer broke off.")
        assertTrue(c.answer?.state == Conversation.Answer.State.Failed("The answer broke off.") && c.answer?.received == true)
        c.take(newer = listOf(user(1, "sing"), reply(2, "I sang")), after = 0)
        assertFalse(c.isUnsettled)
        assertEquals(listOf("sing", "I sang"), lines(c))
    }
    @Test fun anAnswerThatBrokeOffCanBeAskedAgain() {
        val c = Conversation()
        c.send("dance", picture = true)
        c.hear(Part.Tool("a", "perform"))
        c.fail("No connection")
        assertEquals("nothing spins for ever", false, (c.answer?.parts?.first() as Part.Tool).ok)
        val cut = Row(2, 2.0, "interrupted", "agent", "Reply interrupted", parts = listOf(Part.Tool("a", "perform", ok = false, text = "No result received.")))
        c.take(newer = listOf(user(1, "dance"), cut), after = 0)
        assertEquals(listOf(Delivery.saved, Delivery.answering), deliveries(c))
        assertEquals(Conversation.Message("dance", true), c.retry(c.answer!!.id))
        assertEquals(listOf("dance", "Reply interrupted"), lines(c))
    }
    @Test fun aMessageThatNeverArrivedIsNotLost() {
        val c = Conversation()
        c.take(newer = listOf(user(1, "hi")), after = 0)
        c.send("first"); c.fail("Unreachable")
        assertEquals(listOf(Delivery.saved, Delivery.failed, Delivery.answering), deliveries(c))
        val lost = c.entries()[1].id
        c.send("second"); c.hear(Part.Text("Yes")); c.finish()
        c.take(newer = listOf(user(2, "second"), reply(3, "Yes")), after = 1)
        assertEquals(setOf("hi", "first", "second", "Yes"), lines(c).toSet())
        assertEquals(Delivery.failed, c.entries().first { it.id == lost }.delivery)
        assertTrue(c.retry(lost)?.text == "first" && "first" !in lines(c))
    }
    @Test fun stopping() {
        val c = Conversation()
        c.send("sing"); c.stop()
        assertEquals("an answer without words shows nothing", listOf(Delivery.sending), deliveries(c))
        c.take(newer = listOf(user(1, "sing")), after = 0)
        assertFalse(c.isUnsettled)
        c.send("sing"); c.hear(Part.Text("La ")); c.stop()
        c.take(newer = listOf(user(2, "sing")), after = 1)
        assertEquals("stays until the saved line is there", listOf("sing", "sing", "…La "), lines(c))
        c.take(newer = listOf(Row(3, 3.0, "interrupted", "agent", "Reply interrupted", parts = listOf(Part.Text("La ")))), after = 2)
        assertTrue(!c.isUnsettled && c.entries().size == 3)
        c.send("again"); c.stop(); c.take(newer = emptyList(), after = 3)
        assertEquals("it was stopped before it left", Delivery.failed, c.entries().last().delivery)
        c.hear(Part.Text("late"))
        assertEquals("a piece that comes too late changes nothing", "", c.answer?.text)
    }
    @Test fun takingBackAMessageThatNobodyAllowed() {
        val c = Conversation()
        c.send("secret", picture = true)
        assertEquals(Conversation.Message("secret", true), c.takeBack())
        assertTrue(c.entries().isEmpty() && !c.isUnsettled)
        c.send("hello"); c.hear(Part.Text("Quack"))
        assertNull("the dashboard has it already", c.takeBack())
    }
    @Test fun picturesAtTheTopBelongToTheQuestion() {
        val c = Conversation()
        c.send("what do you see?", picture = true)
        c.hear(Part.Pictures(listOf(Picture("k", "Duck camera"))))
        assertTrue(c.entries()[0].row.parts.size == 1 && c.answer!!.parts.isEmpty())
        c.hear(Part.Tool(name = "camera", images = listOf(Picture("l", "Now")), ok = true))
        c.hear(Part.Text("A cat"))
        assertTrue(c.entries()[0].row.parts.size == 1 && c.answer!!.parts.size == 2)
    }
    @Test fun paging() {
        val c = Conversation()
        c.take(newer = users(61..100), after = 0)
        assertTrue(c.more && c.cursor == 100)
        c.take(older = users(21..60))
        assertTrue(c.rows.map { it.id } == (21..100).toList() && c.more)
        c.take(older = users(1..20))
        assertTrue(c.rows.size == 100 && !c.more)
        // The same page twice changes nothing.
        c.take(older = users(1..20)); c.take(newer = users(100..101), after = 99)
        assertEquals((1..101).toList(), c.rows.map { it.id })
        // After a long time away a full page may hide a gap.
        c.take(newer = users(300..339), after = 101)
        assertTrue(c.rows.first().id == 300 && c.more)
        c.take(older = users(180..299))
        c.trim(over = 100, to = 50)
        assertTrue(c.rows.size == 50 && c.more && c.cursor == 339)
    }
    @Test fun onlyOneChannel() {
        val c = Conversation()
        c.take(newer = listOf(user(1, "hi"), user(2, "hey", "telegram"), reply(3, "Hello", "telegram"), reply(4, "Quack")), after = 0)
        c.send("more")
        assertEquals(listOf("hey", "Hello"), lines(c, Channel.telegram))
        assertEquals(listOf("hi", "Quack", "more", "…"), lines(c, Channel.chat))
    }
    @Test fun oneAnswerAtATime() {
        val c = Conversation()
        c.send("one"); c.send("two")
        assertEquals(listOf("one", "…"), lines(c))
    }
    @Test fun copying() {
        assertEquals("Quack", reply(1, "Quack").copyText)
        assertEquals("86%", Row(1, 0.0, "interrupted", "agent", "Reply interrupted", parts = listOf(Part.Tool(name = "status", ok = true, text = "86%"))).copyText)
    }
}

class DictationTests {
    @Test fun sentencesAreAdded() {
        val d = DictatedText("Please")
        d.hear("look"); d.hear("look left"); d.hear("look left then"); assertEquals("Please look left then", d.text)
        d.hear("Look left, then chirp.", final = true)
        d.hear(""); d.hear("And sit"); d.hear("", final = true)
        assertEquals("Please Look left, then chirp. And sit", d.text)
    }
    @Test fun aSilentRestartKeepsTheWords() {
        val d = DictatedText()
        d.hear("walk forward two"); d.hear("walk forward two steps"); d.hear("then"); d.hear("then sit down")
        assertEquals("walk forward two steps then sit down", d.text)
        val c = DictatedText()
        c.hear("Luke left"); c.hear("Look left"); assertEquals("Look left", c.text)
    }
}

class ThinkerRulesTests {
    @Test fun theBridgeCommandNamesTheDashboard() {
        fun bridge(url: String) = API(Dashboard(url.toHttpUrl(), "")).audioBridge("pip")
        assertEquals("python3 duck_audio.py wss://duck.example.com/ws/duck-audio/pip", bridge("https://duck.example.com"))
        assertEquals("python3 duck_audio.py ws://127.0.0.1:8104/ws/duck-audio/pip", bridge("http://127.0.0.1:8104"))
        assertEquals("python3 duck_audio.py ws://[fd00::1]:8104/ws/duck-audio/pip", bridge("http://[fd00::1]:8104"))
    }
    private fun agents(thinker: String = "", model: Boolean = true, device: String = "", people: String = "", voice: Boolean = false): AgentsInfo = JSON.parse(
        """{"locked":false,"model":$model,"voice":{"provider":"openai","active":$voice,"ready":true,"options":[],"devices":[$device]},
            "telegram":{"on":true,"state":"on","people":[$people]},"thinkers":{"duck":{"on":true,"state":"on","speak":true,$thinker"minutes":0}},"notes":[]}""",
    )!!.read(AgentsInfo)!!
    private val settings = read("config.json", Settings).copy(agentCamera = true, agentGestures = true, agentMoves = true)
    private fun duck(real: Boolean = true, keep: Boolean = false) =
        Duck(About("duck", "Pip", mode = if (real) Mode.robot else Mode.sim), Live(online = true, control = Control(keep = keep)))

    @Test fun theModel() {
        val none = ThinkerRules(agents(model = false), duck(), settings)
        assertTrue(none.think?.fix == ThinkerRules.Fix.settings && none.live != null)
        val other = ThinkerRules(agents("\"video\":false,"), duck(), settings)
        assertTrue(other.think == null && "GPT-6.3 Astra" in other.live.orEmpty() && !other.showsSenses)
        val ready = ThinkerRules(agents("\"video\":true,\"gestures\":true,"), duck(keep = true), settings)
        assertTrue(ready.gestures == null && ready.showsSenses && ready.canThinkNow)
    }
    @Test fun moving() {
        val info = agents("\"gestures\":true,")
        assertEquals(ThinkerRules.Fix.controls, ThinkerRules(info, duck(), settings).gestures?.fix)
        assertNull(ThinkerRules(info, duck(real = false), settings).gestures)
        assertEquals(ThinkerRules.Fix.settings, ThinkerRules(info, duck(keep = true), settings.copy(agentGestures = false)).gestures?.fix)
        assertEquals(ThinkerRules.Fix.settings, ThinkerRules(info, duck(keep = true), settings.copy(agentMoves = false)).gestures?.fix)
    }
    @Test fun theDucksOwnSenses() {
        val away = ThinkerRules(agents("\"video\":true,"), duck(), settings)
        assertTrue(away.senses?.fix == ThinkerRules.Fix.voice && away.speak?.fix == ThinkerRules.Fix.voice)
        val near = ThinkerRules(agents("\"video\":true,", device = """{"slug":"duck","name":"Pip","paired":true,"connected":true}"""), duck(), settings)
        assertTrue(near.senses == null && near.speak != null && near.speak?.fix == null && near.audio?.words == "Connected")
        assertEquals(ThinkerRules.Fix.settings, ThinkerRules(near.agents, duck(), settings.copy(agentCamera = false)).senses?.fix)
    }
    @Test fun whatNeedsAYes() {
        val on = ThinkerRules(agents("\"gestures\":true,"), duck(), null)
        val now = on.thinker!!.settings
        assertNull("nothing changed", on.question(before = now))
        assertNull("slower is cheaper", on.question(before = now.copy(minutes = 15)))
        assertNull(on.question(before = now.copy(minutes = 15, on = false)))
        val still = ThinkerRules(agents(), duck(), null)
        val next = still.thinker!!.settings
        assertTrue("walk by itself" in still.question(before = next.copy(gestures = true))!!)
        assertNull(ThinkerRules(still.agents, duck(real = false), null).question(before = next.copy(gestures = true)))
        assertTrue("21" in still.question(before = next.copy(senses = true))!!)
    }
    @Test fun words() {
        assertTrue(ThinkerSettings.turnsADay(0) == 21_600 && ThinkerSettings.turnsADay(15) == 96)
        val info = agents("\"telegram\":true,\"thinking\":true,")
        assertEquals(listOf("Thinking", "Nobody yet", "Ready"), listOf(info.thinkers["duck"]?.words, info.telegram.words, info.voice.words))
        val rules = ThinkerRules(info, duck(), null)
        assertTrue(rules.telegram?.fix == ThinkerRules.Fix.telegram && !rules.canThinkNow)
        val some = agents("\"telegram\":true,", people = """{"id":1,"name":"Ada"}""")
        assertEquals("1 person", some.telegram.words)
        assertNull(ThinkerRules(some, duck(), null).telegram)
        val later = info.thinkers["duck"]!!.copy(thinking = false, minutes = 15, next = System.currentTimeMillis() / 1000.0 + 600)
        assertTrue(later.words.startsWith("Next ") && later.words.any { it.isDigit() })
        assertNotNull(shortTime(instant(0.0)))
    }
}
