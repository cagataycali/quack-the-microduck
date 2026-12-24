package technology.tiny.quack.kit

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import technology.tiny.quack.kit.DemoSide.Step

/** Someone who has said yes to everything that Quack asks. A local dashboard has no AI service to send it to. */
internal fun consenting(dashboard: Dashboard): API {
    val consent = Consent(MemoryDefaults())
    for (kind in SharedKind.entries) for (service in listOf(AIService.openAI, AIService.anthropic, AIService.google, AIService.amazon)) consent.allow(Sharing(kind, service), dashboard)
    return API(dashboard, consent = consent)
}

/**
 * Asks the real local dashboard and the demo the same things and compares what the answers look like: fields, kinds, status
 * and, where the words are fixed, the words. The real one is always right; when this fails, the demo has to change.
 */
class DemoShapeTests {
    private val real by lazy { DemoSide(consenting(localDashboard())) }
    private val demo by lazy { DemoTime().let { DemoSide(API(Dashboard.demo, DemoTransport(it)), it) } }
    private val sides get() = listOf(real, demo)
    private val wrong = mutableListOf<String>()
    /** One line for each difference, and all of them at once. */
    @After fun agree() = assertEquals("", wrong.filterNot { line -> ahead.any { Regex("[. ]${Regex.escape(it)}: only the demo has it$") in line } }.joinToString("\n"))
    /** Fields that are newer than the server in some branches. Then the demo is ahead of it, but only in these. */
    private val ahead by lazy {
        if (real.ask("GET", "/api/config").body["agent_tags"].isNull) listOf("agent_tags", "scanned", "beak", "depth.seen.at", "head_imu", "found", "talking") else emptyList()
    }

    /**
     * A local preview refuses a few things that a deployed dashboard does. The demo stands for a deployed one, so there its
     * answer has to look like `like`, which the real one does show.
     */
    private fun compareWithPreview(method: String, path: String, body: JSON? = null, like: String? = null) {
        val a = real.ask(method, path, body = body)
        val b = demo.ask(method, path, body = body)
        val what = "$method $path"
        if (a.status != 409 || "local preview" !in a.body["detail"].text) wrong += "$what: the real one can answer this now, so compare it directly"
        if (like == null) { if (b.status != 409 || b.body["detail"].string == null) wrong += "$what: ${b.body.line}"; return }
        if (b.status != 200) wrong += "$what: ${b.body.line}"
        wrong += DemoShape.differences(DemoShape.of(real.ask("GET", like).body), DemoShape.of(b.body)).map { "$what as $like · $it" }
    }
    private fun compare(what: String, a: DemoSide.Answer, b: DemoSide.Answer) {
        // A refusal and an answer have nothing in common that is worth listing.
        if (a.status != b.status) { wrong += "$what · status ${a.status} in the real one, ${b.status} in the demo (${a.body["detail"].text} / ${b.body["detail"].text})"; return }
        wrong += DemoShape.differences(DemoShape.of(a.body), DemoShape.of(b.body)).map { "$what · $it" }
        if (a.kind != b.kind) wrong += "$what · ${a.kind} in the real one, ${b.kind} in the demo"
        for (key in listOf("detail", "message")) {
            val x = real.plain(a.body[key].text)
            val y = demo.plain(b.body[key].text)
            if (x != y) wrong += "$what · $key “$x” in the real one, “$y” in the demo"
        }
    }
    /** Asks both. */
    private fun both(method: String, path: String, vararg query: Pair<String, String>, body: JSON? = null) =
        compare(listOfNotNull(method, path, query.joinToString { it.second }, body?.line).filter { it.isNotEmpty() }.joinToString(" "), real.ask(method, path, query.toMap(), body), demo.ask(method, path, query.toMap(), body))

    @Test fun reading() {
        for (path in listOf(
            "/api/health", "/api/config", "/api/agents", "/api/memory", "/api/ducks", "/api/guests", "/api/log", "/api/chat/history", "/api/runs", "/api/firmware/{duck}", "/api/nothing",
            "/api/firmware/nobody", "/api/runs/none", "/api/chat/images/none", "/api/sounds/chirp/0",
        )) both("GET", path)
        for (path in listOf("/api/state", "/api/recordings", "/api/camera/snapshot")) { both("GET", path, "duck" to "{duck}"); both("GET", path, "duck" to "nobody") }
    }
    /** The simulated duck of a test cannot look for things by name, and says so in the same words. */
    @Test fun lookingFor() {
        for (words in listOf(listOf("sock"), emptyList(), List(21) { "sock" })) both("PUT", "/api/look/{duck}", body = json("words" to words))
        both("PUT", "/api/look/{duck}", body = json("words" to "sock"))
        both("PUT", "/api/look/{duck}", body = json("words" to listOf("sock"), "more" to true))
        both("PUT", "/api/look/nobody", body = json("words" to listOf("sock")))
    }
    @Test fun moves() {
        both("GET", "/api/moves", "q" to "", "slot" to "", "mode" to "walk", "skip" to "0")
        both("GET", "/api/moves/gallery")
        both("DELETE", "/api/moves/{duck}/nothing")
    }
    @Test fun settings() {
        both("PUT", "/api/config", body = json("personality" to "Calm", "agent_gestures" to true, "agent_moves" to true, "agent_camera" to true))
        both("PUT", "/api/config", body = json("personality" to 4))
        both("POST", "/api/models/options", body = json("provider" to "nobody"))
        both("GET", "/api/log")
    }
    @Test fun ducks() {
        fun form(name: String, mode: String = "sim", host: String = "", setup: String = "") = json("name" to name, "color" to "sky", "mode" to mode, "host" to host, "setup" to setup, "allow_motion" to false)
        both("POST", "/api/ducks", body = form("Pepper"))
        for (bad in listOf(form("Pepper"), form("  "), form("stop"))) both("POST", "/api/ducks", body = bad)
        for (bad in listOf(form("Basil", "robot"), form("Basil", "robot", "no way/"), form("Basil", "robot", "basil.local", "hello"))) compareWithPreview("POST", "/api/ducks", bad)
        both("PUT", "/api/ducks/pepper", body = form("Thyme"))
        both("PUT", "/api/ducks/nobody", body = form("Thyme"))
        both("DELETE", "/api/ducks/pepper")
        both("DELETE", "/api/ducks/pepper")
    }
    @Test fun friendsAndNotes() {
        fun visit(name: String, vararg ducks: String) = json("name" to name, "ducks" to ducks.toList(), "control" to true, "supervised" to true, "hours" to 24)
        for (bad in listOf(visit("", "nobody"), visit("Ada"))) both("POST", "/api/guests", body = bad)
        compareWithPreview("POST", "/api/guests", visit("Ada", "nobody"))
        both("DELETE", "/api/guests/99999")
        both("POST", "/api/notes", body = json("text" to ""))
        val made = sides.map { side -> side.ask("POST", "/api/notes", body = json("text" to "The cat sleeps at noon")).also { answer -> side.known["note"] = "${answer.body["notes"].array?.first { it["text"].string == "The cat sleeps at noon" }?.get("id")?.int}" } }
        compare("a note", made[0], made[1])
        both("GET", "/api/notes")
        both("GET", "/api/notes", "q" to "cat", "page" to "1", "size" to "10")
        both("GET", "/api/notes", "page" to "0")
        both("PUT", "/api/notes/{note}", body = json("text" to "The cat sleeps at one", "about" to "The cat", "important" to true))
        both("PUT", "/api/notes/{note}", body = json("private" to false))
        both("PUT", "/api/notes/{note}", body = json("text" to ""))
        both("PUT", "/api/notes/99999", body = json("important" to true))
        both("DELETE", "/api/notes/{note}")
        both("DELETE", "/api/notes/99999")
    }
    @Test fun learning() {
        compareWithPreview("PUT", "/api/memory", json("reflect" to true), "/api/agents")
        both("PUT", "/api/memory", body = json("reflect" to "often"))
        compareWithPreview("POST", "/api/memory/past", like = "/api/agents")
        both("DELETE", "/api/memory/past")
    }
    /** Nothing here switches an agent on, so no model is ever asked. */
    @Test fun agents() {
        val off = json("on" to false, "minutes" to 5, "gestures" to true, "telegram" to false, "photos" to false, "senses" to false, "speak" to true)
        both("PUT", "/api/agents/thinker/{duck}", body = off.with("minutes" to 4))
        both("POST", "/api/agents/device/{duck}/stop")
        both("DELETE", "/api/agents/telegram/people/99999")
        compareWithPreview("PUT", "/api/agents/thinker/{duck}", off, "/api/agents")
        compareWithPreview("PUT", "/api/agents/thinker/nobody", off)
        compareWithPreview("POST", "/api/agents/thinker/{duck}/now")
        compareWithPreview("PUT", "/api/agents/voice", json("provider" to "gemini", "model" to "", "voice" to ""), "/api/agents")
        compareWithPreview("PUT", "/api/agents/voice", json("provider" to "nobody", "model" to "", "voice" to ""))
        compareWithPreview("PUT", "/api/agents/telegram", json("on" to false), "/api/agents")
        compareWithPreview("POST", "/api/agents/telegram/link")
    }
    /** What a simulated duck can be asked. The rest exists only on a real one, which a test never touches. */
    @Test fun firmware() {
        for (call in listOf("robot.health", "robot.vetbook", "map.wipe", "robot.enable", "system.info", "photo.list", "nobody.knows")) both("POST", "/api/firmware/{duck}", body = json("call" to call, "params" to json(), "peer" to ""))
        both("POST", "/api/firmware/{duck}/get-up", body = json("peer" to ""))
        both("POST", "/api/firmware/{duck}/report")
        both("GET", "/api/firmware/{duck}/jobs/none")
        both("GET", "/api/firmware/{duck}/photos/none")
    }
    /** A short drive makes a run on both sides, which is then read, rated and deleted. */
    @Test fun runs() {
        for (side in sides) { side.settle(); side.makeRun() }
        both("GET", "/api/runs")
        both("GET", "/api/runs/{run}")
        fun review(task: String, outcome: String, note: String) = both("POST", "/api/runs/{run}", body = json("task" to task, "outcome" to outcome, "note" to note))
        review("Two steps", "success", "Well done")
        review("Two steps", "great", "")
        review(" ", "success", "")
        for (path in listOf("/api/runs/none", "/api/runs/{run}/camera/90000", "/api/runs/{run}/video", "/api/runs/{run}/sound", "/api/runs/hub")) both("GET", path)
        both("POST", "/api/runs/settings", body = json("enabled" to true, "camera" to true, "audio" to true, "text" to true))
        both("POST", "/api/runs/settings", body = json("enabled" to true))
        both("DELETE", "/api/runs/{run}")
        both("DELETE", "/api/runs/none")
    }
    @Test fun recordings() {
        val duck = "duck" to "{duck}"
        both("POST", "/api/recordings/stop", duck)
        both("POST", "/api/recordings", duck)
        both("POST", "/api/recordings", duck)
        for (side in sides) side.rest(1.0)
        both("POST", "/api/recordings/stop", duck)
        for (side in sides) side.findTake()
        both("GET", "/api/recordings/{take}", duck)
        both("DELETE", "/api/recordings/{take}", duck)
        both("GET", "/api/recordings/none", duck)
    }
    @Test fun stopping() {
        fun all(duck: String) = json("ducks" to listOf(duck), "source" to "button", "release" to false)
        val (a, b) = sides.map { it.ask("POST", "/api/control/stop", body = all(it.duck)) }
        compare("stop", a, b)
        both("POST", "/api/control/stop", body = all("nobody"))
    }

    @Test fun liveLink() {
        val script = listOf(
            Step("fly", wait = 0.0), Step("head", "to" to mapOf("nobody" to listOf(0, 0)), wait = 0.0), Step("arm", wait = 0.2), Step("head", "yaw" to 20, "pitch" to 5, "roll" to 0, "neck" to 0, wait = 0.3), Step("head", "yaw" to 400, wait = 0.1),
            Step("mouth", "level" to 0.5, wait = 0.2), Step("mouth", "level" to 3, wait = 0.1), Step("pose", "height" to -10, "roll" to 0, "pitch" to 5, wait = 0.3), Step("aim", "x" to 0.2, "y" to 0.1, "aspect" to 1.33, wait = 0.3),
            Step("sound", "name" to "chirp", wait = 0.6), Step("sound", "name" to "moo", wait = 0.1), Step("light", "on" to true, "name" to "red", "level" to 0.5, wait = 0.2), Step("volume", "level" to 0.4, wait = 0.2), Step("photo", wait = 0.3),
            Step("move", "name" to "nonexistent", wait = 0.1), Step("express", "name" to "nonexistent", wait = 0.1), Step("express", "name" to "yes", wait = 2.4), Step("drive", "x" to 0.5, "speed" to 0.2, wait = 0.4), Step("release", wait = 0.4),
            Step("play", "name" to "solo", "on" to true, "alone" to true, wait = 0.8), Step("play", "name" to "solo", "on" to false, wait = 0.5), Step("play", "name" to "ball", "on" to true, wait = 0.5), Step("play", "name" to "ball", "on" to false, wait = 0.5),
            Step("play", "name" to "chess", "on" to true, wait = 0.1), Step("combo", "steps" to listOf("look left", "chirp"), wait = 2.5), Step("combo", "steps" to listOf("fly to the moon"), wait = 0.1), Step("combo", "steps" to emptyList<String>(), wait = 0.1),
            Step("combo", "steps" to listOf("walk forward 1", "look right"), wait = 0.5), Step("head", "yaw" to 0, wait = 0.1), Step("stop", wait = 0.4), Step("head", "yaw" to 0, wait = 0.1), Step("arm", "keep" to true, wait = 0.3), Step("seat", "on" to true, wait = 3.0),
            Step("drive", "x" to 0.5, wait = 0.2), Step("seat", "on" to false, wait = 3.0), Step("stop", wait = 0.2),
        )
        for (side in sides) side.settle()
        val (a, b) = sides.map { it.talk(script) }
        for (type in (a.shapes.keys + b.shapes.keys).sorted()) {
            if (type == "chips" && !realHasChips) continue
            wrong += DemoShape.differences(a.shapes[type] ?: DemoShape.Unknown, b.shapes[type] ?: DemoShape.Unknown).map { "$type · $it" }
            if (type !in a.shapes || type !in b.shapes) wrong += "$type comes from only one of them"
        }
        for ((x, y) in a.replies zip b.replies) if (x != y) wrong += "real: $x · demo: ${y.substringAfterLast(" → ")}"
    }
    /** The suggestions are newer than the server in some branches. Then the demo is ahead of it, and this test says so. */
    private val realHasChips by lazy { real.ask("DELETE", "/api/chips").status == 200 }
    @Test fun chips() {
        assumeTrue("This server has no suggestions yet", realHasChips)
        both("DELETE", "/api/chips")
        both("DELETE", "/api/chips", "duck" to "{duck}")
        both("DELETE", "/api/chips", "duck" to "nobody")
    }
    @Test fun otherSockets() {
        for ((path, hello) in listOf("/ws/voice" to "nobody", "/ws/thinker" to "{}", "/ws/video" to "next", "/ws/video" to "tags", "/ws/video" to "hello")) {
            val (a, b) = sides.map { it.greet(path, hello) }
            if (a != b) wrong += "$path after “$hello”, in the real one: $a, in the demo: $b"
        }
    }
    @Test fun chatting() {
        // Without a model the dashboard understands simple requests by itself. With one, asking would cost money.
        assertEquals("local", real.now { real.api.settings() }.agent?.provider)
        for (side in sides) side.settle()
        fun lines(side: DemoSide, text: String): Map<String, DemoShape> = side.now {
            val all = sortedMapOf<String, DemoShape>()
            val body = json("message" to text, "peer" to "", "picture" to false).line.encodeToByteArray()
            side.api.transport.lines(side.api.request("/api/chat/stream", method = "POST", body = body, timeout = 60.0)).collect { line ->
                if (line.isNotEmpty()) JSON.parse(line)!!.let { all[it["type"].text] = (all[it["type"].text] ?: DemoShape.Unknown) + DemoShape.of(it) }
            }
            all
        }
        for (text in listOf("Battery?", "Look left then chirp")) {
            val (a, b) = sides.map { lines(it, text) }
            for (type in a.keys intersect b.keys) wrong += DemoShape.differences(a.getValue(type), b.getValue(type)).map { "$type after “$text” · $it" }
            assertTrue("${a.keys} / ${b.keys}", "done" in a && "done" in b && "text" in b)
        }
        both("GET", "/api/chat/history")
        for (side in sides) assertEquals("Invalid request", side.now { failure { lines(side, "") } }.let { (it as QuackError).words })
    }
}
