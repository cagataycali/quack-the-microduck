package technology.tiny.quack.kit

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/**
 * What an answer looks like without its values: which keys, and which kind of thing under each. Several answers of one kind
 * are laid over each other, so a list says what any of its rows can hold.
 */
internal sealed class DemoShape(private val kind: String) {
    /** Null, or a list with nothing in it: nothing can be said about it. */
    data object Unknown : DemoShape("nothing")
    data object Bool : DemoShape("a yes or no")
    data object Number : DemoShape("a number")
    data object Text : DemoShape("text")
    data class Many(val of: DemoShape) : DemoShape("a list")
    data class Fields(val of: Map<String, DemoShape>) : DemoShape("an object")
    /** Different kinds in the same place, such as an effect that is a word or a number. */
    data object Mixed : DemoShape("different kinds")

    operator fun plus(b: DemoShape): DemoShape = when {
        this == Unknown -> b
        b == Unknown -> this
        this is Many && b is Many -> Many(of + b.of)
        this is Fields && b is Fields -> Fields((of.keys + b.of.keys).associateWith { (of[it] ?: Unknown) + (b.of[it] ?: Unknown) })
        else -> if (this == b) this else Mixed
    }

    companion object {
        fun of(json: JSON): DemoShape = when (json) {
            is JSON.Null -> Unknown
            is JSON.Bool -> Bool
            is JSON.Number -> Number
            is JSON.Text -> Text
            is JSON.Arr -> Many(json.items.map(::of).sum())
            is JSON.Obj -> Fields(json.entries.mapValues { of(it.value) })
        }
        fun Collection<DemoShape>.sum(): DemoShape = fold(Unknown as DemoShape, DemoShape::plus)
        /** Objects whose keys are ids or names instead of fields. Only what they hold is compared. */
        private val named = setOf("ducks", "thinkers", "names", "previews", "skills", "tallies")

        /** Everything in which the demo is unlike the real dashboard. Empty when they agree. */
        fun differences(real: DemoShape, demo: DemoShape, path: String = ""): List<String> = when {
            real == Unknown || demo == Unknown -> emptyList()
            real is Many && demo is Many -> differences(real.of, demo.of, "$path[]")
            real is Fields && demo is Fields ->
                if (path.substringAfterLast('.') in named) differences(real.of.values.sum(), demo.of.values.sum(), "$path.*")
                else (real.of.keys + demo.of.keys).sorted().flatMap { key ->
                    val at = if (path.isEmpty()) key else "$path.$key"
                    val x = real.of[key]
                    val y = demo.of[key]
                    if (x == null) listOf("$at: only the demo has it") else if (y == null) listOf("$at: the demo lacks it") else differences(x, y, at)
                }
            else -> if (real == demo) emptyList() else listOf("${path.ifEmpty { "the answer" }}: ${real.kind} in the real one, ${demo.kind} in the demo")
        }
    }
}

/** One of the two dashboards, asked in exactly the same way as the other. The demo's has a `time` of its own. */
internal class DemoSide(val api: API, private val time: DemoTime? = null) {
    /** A simulated duck, because that is what a local dashboard has. */
    val duck: String
    val name: String
    init { now { api.duckRecords() }.let { all -> (all.firstOrNull { it.id == "puddle" } ?: all[0]).let { duck = it.id; name = it.name } } }

    /** Runs to its end before the test goes on. */
    fun <T> now(ask: suspend () -> T): T = time?.run { ask() } ?: runBlocking { withTimeout(120_000) { ask() } }
    private val clock: Double get() = time?.uptime ?: Clock.now()
    private suspend fun pause(seconds: Double) = if (time != null) time.sleep(seconds) else delay((seconds * 1000).toLong())
    fun rest(seconds: Double) = now { pause(seconds) }
    private suspend fun until(what: String, met: suspend () -> Boolean) {
        val end = clock + 40
        while (!met()) { if (clock > end) throw AssertionError("Waited in vain for $what on $name"); pause(0.1) }
    }

    class Answer(val status: Int, val body: JSON, val kind: String)
    fun ask(method: String, path: String, query: Map<String, String> = emptyMap(), body: JSON? = null): Answer = now {
        val answer = api.transport.data(api.request(filled(path), query.mapValues { filled(it.value) }, method, body?.line?.encodeToByteArray(), 60.0))
        val json = JSON.parse(answer.data)
        Answer(answer.status, json ?: JSON.Null, if (json != null) "JSON" else answer.data.take(4).toByteArray().decodeToString())
    }
    /** What `{run}` and `{take}` in a path stand for on this side. */
    val known = mutableMapOf<String, String>()
    private fun filled(text: String) = known.entries.fold(text.replace("{duck}", duck)) { all, (key, own) -> all.replace("{$key}", own) }
    /** The other tests share the real duck: it stands still, and its controls are off, before one begins. */
    fun settle() = now {
        api.stop(listOf(duck))
        until("a duck at rest") { api.state(duck).live.control.run { !driving && effect == null && combo == null } }
    }
    /** Walks a step, and waits until the run of it can be read. */
    fun makeRun() {
        talk(listOf(Step("arm", wait = 0.4), Step("combo", "steps" to listOf("walk forward 1", "look left"), wait = 3.5)))
        now {
            until("a run of the walk") {
                val list = api.get("/api/runs", JSON, mapOf("duck" to duck))
                val run = list["runs"].array.orEmpty().firstOrNull { it["title"].text.startsWith("walk forward 1") }
                (list["active"].array?.isEmpty() == true && run != null).also { if (it) known["run"] = run!!["id"].text }
            }
        }
    }
    fun findTake() { known["take"] = ask("GET", "/api/recordings", mapOf("duck" to duck)).body["takes"][0]["id"].string ?: "missing" }
    /** The two ducks have different names and know different moves, which must not count as a difference. */
    fun plain(text: String) = text.replace(name, "The duck").replace(Regex("Its moves are [^.]*\\."), "Its moves are these.")

    class Step(val action: String, vararg fields: Pair<String, Any?>, val wait: Double) { val fields = json(*fields) }
    class Talk(val shapes: Map<String, DemoShape>, val replies: List<String>)
    /** Sends commands over the live link, one after another, and keeps everything that comes back. */
    fun talk(script: List<Step>): Talk = now {
        val socket = api.socket("/ws")
        val shapes = sortedMapOf<String, DemoShape>()
        val replies = mutableListOf<String>()
        var latest: JSON = JSON.Null
        suspend fun next(): JSON {
            val packet = JSON.parse((socket.receive() as SocketFrame.Text).text)!!
            val type = packet["type"].string ?: "?"
            var seen = packet
            // The other ducks of the demo include one that is shown as a real one.
            if (type == "flock") seen = json("type" to "flock", "ducks" to packet["ducks"].array.orEmpty().filter { it["id"].string == duck })
            if (type == "state") { latest = packet["ducks"][duck]; seen = packet.with("ducks" to mapOf(duck to latest)) }
            shapes[type] = (shapes[type] ?: DemoShape.Unknown) + DemoShape.of(seen)
            return packet
        }
        suspend fun watch(seconds: Double) { val end = clock + seconds; while (clock < end) next() }
        try {
            while (latest.isNull) next()
            socket.send(SocketFrame.Text(json("select" to listOf(duck)).line))
            socket.send(SocketFrame.Text(json("watch" to Sense.entries).line))
            watch(0.6)
            for ((n, step) in script.withIndex()) {
                var packet = step.fields.with("action" to step.action, "id" to "$n")
                if (packet["to"].isNull) packet = packet.with("to" to mapOf(duck to listOf(latest["control"]["epoch"], latest["control"]["stamp"])))
                socket.send(SocketFrame.Text(packet.line))
                val end = clock + 8
                var reply: JSON = JSON.Null
                while (reply.isNull && clock < end) next().let { if (it["id"].string == "$n" || it["type"].string == "error") reply = it }
                replies += "${step.action} ${step.fields.line} → ${reply["type"].string ?: "no answer"}: ${plain(reply["message"].text)}"
                watch(step.wait)
            }
        } finally { socket.close() }
        Talk(shapes, replies)
    }
    /** The first message on another socket after saying `hello`, or the code it closed with. */
    fun greet(path: String, hello: String): String = now {
        val socket = api.socket(path, mapOf("duck" to duck))
        try {
            socket.send(SocketFrame.Text(hello))
            (socket.receive() as? SocketFrame.Text)?.let { plain(JSON.parse(it.text)!!.line) } ?: "bytes"
        } catch (closed: SocketClosed) { "closed ${closed.code}" } finally { socket.close() }
    }
}
