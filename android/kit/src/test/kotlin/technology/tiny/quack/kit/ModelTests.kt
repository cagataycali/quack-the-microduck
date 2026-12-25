package technology.tiny.quack.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelTests {
    @Test fun flockAndState() {
        val about = (Packet.parse(fixture("flock.json")) as Packet.Flock).ducks
        assertTrue(about.first().id == "duck" && about.first().moves.size == 3 && "curious" in about.first().expressions)
        val s = Packet.parse(fixture("state.json")) as Packet.State
        val duck = Duck(about[0], s.ducks.getValue("duck"))
        assertTrue(duck.battery == 86 && duck.live.joints?.size == 15 && duck.live.depth?.seen?.mm?.size == 64)
        assertTrue(duck.live.map?.seen?.pose != null && duck.live.control.epoch >= 0 && s.peer.isNotEmpty())
        val d = Packet.parse(fixture("state-driving.json")) as Packet.State
        assertTrue(d.ducks.getValue("duck").let { it.control.driving && it.move!!.applied[0] > 0 })
    }
    @Test fun grid() {
        val (duck, g) = Packet.parse(fixture("grid.json")) as Packet.Map
        assertEquals("duck", duck)
        assertTrue(g.cells.size == g.width * g.height && g.floorArea > 0)
        val area = g.seenArea
        assertTrue(area.cols.count() <= g.width + 40 && area.rows.count() > 4)
        assertEquals(Grid.Spot(2, 3), g.cell(g.origin[0] + g.res * 2.5, g.origin[1] + g.res * 3.5))
    }
    @Test fun answers() {
        val yes = Packet.parse(fixture("ack.json")) as Packet.Answer
        val no = Packet.parse(fixture("error.json")) as Packet.Answer
        assertTrue(yes.ok && !no.ok && "yaw 20" in yes.message && "does not have that move" in no.message)
        val s = read("config.json", Settings)
        assertTrue(s.reach.head("yaw") == -170.0..170.0 && "chirp" in s.sounds && s.agent?.current?.id == "local")
        val a = read("agents.json", AgentsInfo)
        assertTrue(a.voice.options.size == 3 && a.thinkers["duck"]?.on == false)
        val runs = read("runs.json", Runs)
        assertTrue(runs.runs.size == 2 && runs.enabled)
        assertTrue(read("moves.json", API.Page).moves.any { it.name == "ground_pick" && it.official })
        assertTrue(read("log.json", API.Rows).rows.isNotEmpty())
        val links = read("firmware.json", API.Links)
        assertTrue(links.sim && links.tags.size == 7)
        assertEquals(Mode.sim, fixtureJSON("ducks.json")["ducks"].list(DuckRecord)?.first()?.mode)
        assertNotNull(fixtureJSON("guests.json")["friends"].list(Friend))
    }
    @Test fun chatStream() {
        val parts = fixture("chat-stream.ndjson").lines().filter { it.isNotEmpty() }.fold(emptyList<Part>()) { all, line -> Part.add(JSON.parse(line)!!.read(Part)!!, all) }
        assertEquals(2, parts.size)
        val tool = parts[0] as Part.Tool
        assertTrue(tool.ok == true && tool.name == "perform")
        assertEquals("Finished look left, chirp", (parts[1] as Part.Text).text)
        assertEquals(parts, parts.map { Part.read(JSON.parse(it.json.line)!!) })
    }
    @Test fun itsReasoningStaysBesideTheWords() {
        val talk = Conversation(); talk.send("Fetch it")
        for (line in listOf(
            """{"type":"reasoning","text":"The basket is behind the chair."}""", """{"type":"reasoning","text":"So I turn first."}""",
            """{"type":"text","text":"On my "}""", """{"type":"text","text":"way"}""",
        )) talk.hear(JSON.parse(line)!!.read(Part)!!)
        val parts = listOf(Part.Reasoning("The basket is behind the chair."), Part.Reasoning("So I turn first."), Part.Text("On my way"))
        assertEquals(parts, talk.answer?.parts)
        assertEquals("On my way", talk.answer?.text)
        assertEquals(parts, parts.map { Part.read(JSON.parse(it.json.line)!!) })
    }
    @Test fun pairing() {
        assertEquals("duck.example.com", PairingLink("quack://pair?url=https%3A%2F%2Fduck.example.com&code=abc")?.url?.host)
        assertNotNull(PairingLink("quack://pair?url=http%3A%2F%2F192.168.1.5%3A8098&code=abc"))
        for (bad in listOf(
            "quack://pair?url=http%3A%2F%2Fduck.example.com&code=abc", "https://duck.example.com", "quack://pair?url=https%3A%2F%2Fa.b",
            "quack://pair?url=https%3A%2F%2Fme%3Apw%40a.b&code=x", "",
        )) assertNull(bad, PairingLink(bad))
    }
    @Test fun wholeNumbersStayWhole() {
        assertEquals("""{"a":1,"b":0.5}""", json("a" to 1, "b" to 0.5).line)
        assertEquals("""{"a":"\"ü\n","b":[null,true]}""", json("a" to "\"ü\n", "b" to listOf(null, true)).line)
    }
    @Test fun numbersThatDoNotFit() {
        assertEquals(listOf(Int.MAX_VALUE, -Int.MAX_VALUE, 0, 3, -3, 2), listOf(1e19, -1e300, Double.NaN, 2.5, -2.5, 2.4).map(::near))
        assertNull(JSON.of(1e10).int)
        assertEquals(10_000_000_000, JSON.of(1e10).long)
        assertEquals(JSON.Null, JSON.parse("[NaN]")!![0])
        assertNull(JSON.parse("{"))
        // Nonsense may say nothing, but it must not end the app.
        JSON.parse("[".repeat(100_000))
        JSON.parse("[".repeat(5000) + "]".repeat(5000))?.line
    }
    @Test fun theKeyIsNeverPrinted() {
        val d = Dashboard.demo.copy(token = "very-secret")
        assertFalse("very-secret" in "$d ${API(d).file("/x")}")
        assertEquals(d, Dashboard.read(d.json))
    }
}
