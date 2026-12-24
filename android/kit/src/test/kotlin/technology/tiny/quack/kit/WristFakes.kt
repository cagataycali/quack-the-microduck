package technology.tiny.quack.kit

import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import okhttp3.HttpUrl.Companion.toHttpUrl

/** A dashboard made of the recorded messages: it streams states, remembers what it was sent and can fall silent. */
class WristBoard : Transport {
    class Asked(val path: String, val body: JSON)
    val sent = CopyOnWriteArrayList<JSON>()
    val asked = CopyOnWriteArrayList<Asked>()
    @Volatile var down = false
    @Volatile var status = 200
    @Volatile var change: (Map<String, JSON>) -> Map<String, JSON> = { it }
    fun sent(action: String): List<JSON> = sent.filter { it["action"].string == action }
    fun asked(path: String): List<Asked> = asked.filter { it.path == path }

    fun live(): JSON {
        val duck = STATE["ducks"]["duck"].fields!!
        val control = duck.getValue("control").fields!! + ("stamp" to JSON.of(Clock.now()))
        return JSON.of(STATE.fields!! + ("ducks" to mapOf("duck" to change(duck + ("control" to JSON.of(control))))))
    }
    private fun note(request: URLRequest): String {
        val path = "/" + request.url.pathSegments.joinToString("/")
        asked += Asked(path, request.body?.let(JSON::parse) ?: JSON.Null)
        return path
    }
    override suspend fun data(request: URLRequest): HTTPAnswer {
        val path = note(request)
        if (down) throw QuackError.Unreachable
        val body = when (path) {
            "/api/ducks" -> fixture("ducks.json")
            "/api/agents", "/api/agents/thinker/duck" -> fixture("agents.json")
            "/api/config" -> fixture("config.json")
            "/api/state" -> JSON.of(FLOCK["ducks"][0].fields!! + live()["ducks"]["duck"].fields!!).line
            "/api/control/stop" -> """{"ok":true,"message":"Drive stopped","results":[]}"""
            else -> "{}"
        }
        return HTTPAnswer(body.encodeToByteArray(), status)
    }
    override fun lines(request: URLRequest): Flow<String> = flow {
        note(request)
        if (down) throw QuackError.Unreachable
        fixture("chat-stream.ndjson").lines().filter { it.isNotEmpty() }.forEach { emit(it) }
    }
    override fun socket(request: URLRequest): Socket = WristFakeSocket(this)

    private companion object {
        val STATE = fixtureJSON("state.json")
        val FLOCK = fixtureJSON("flock.json")
    }
}
class WristFakeSocket(private val board: WristBoard) : Socket {
    private val waiting = ConcurrentLinkedQueue(listOf(fixture("flock.json")))
    @Volatile private var closed = false
    override suspend fun send(frame: SocketFrame) {
        val json = (frame as? SocketFrame.Text)?.let { JSON.parse(it.text) } ?: return
        board.sent += json
        val id = json["id"].string
        if (!id.isNullOrEmpty()) waiting += json("type" to "ack", "id" to id, "message" to "Done ${json["action"].string}").line
    }
    override suspend fun receive(): SocketFrame {
        if (closed) throw SocketClosed(1006)
        waiting.poll()?.let { return SocketFrame.Text(it) }
        delay(40)
        if (closed) throw SocketClosed(1006)
        return SocketFrame.Text(board.live().line)
    }
    override fun close() { closed = true }
}

/** The two devices side by side. */
class WristFakePipe(private val relay: WristRelay) : WristPipe {
    override var reachable = true
    /** Seconds until the watch knows that the phone is near, or null when it knows already. */
    var finds: Double? = null
    override suspend fun found(within: Double): Boolean {
        finds?.let { delay((minOf(it, within) * 1000).toLong()); reachable = it <= within; finds = null }
        return reachable
    }
    /** Messages vanish without an error, as they do when the phone goes out of range in the middle. */
    var mute = false
    val asked = mutableListOf<WristAsk>()
    override suspend fun ask(ask: WristAsk, within: Double): WristAnswer {
        asked += ask
        if (mute) { delay((within * 1000).toLong()); throw QuackError.Unreachable }
        // What travels is data, so everything must survive the trip.
        val heard = WristWire.open(WristAsk, WristWire.pack(ask)) ?: throw AssertionError("Lost on the way: $ask")
        val answer = relay.answer(heard)
        return WristWire.open(WristAnswer, WristWire.pack(answer)) ?: throw AssertionError("Lost on the way back: $answer")
    }
    override fun tell(ask: WristAsk, failed: () -> Unit) {
        if (!mute && ask is WristAsk.Walk) relay.drive((WristWire.open(WristAsk, WristWire.pack(ask)) as WristAsk.Walk).drive)
    }
}

/** A phone with the app and a watch. `had` is what the watch was paired with before. */
class TwoDevices(scope: CoroutineScope, paired: Boolean = true, had: Dashboard? = null) {
    val board = WristBoard()
    val flock = Flock(API(dashboard, board), scope, open = "duck")
    val drive = Drive(flock)
    private val settings = read("config.json", Settings)
    val relay = WristRelay(WristRelay.Phone({ flock }, { drive }, { settings }, { flock.show(it) }), scope)
    val pipe = WristFakePipe(relay)
    var saved: Dashboard? = if (paired) had ?: dashboard else null
    val defaults = MemoryDefaults()
    val watch = WristModel(scope, WristModel.Store({ saved }, { saved = it }, defaults), transport = board)

    init { Glance.clear(); watch.pipe = pipe }
    suspend fun connect() {
        flock.start()
        until { flock.connection == Flock.Connection.open && flock.about.isNotEmpty() }
    }
    suspend fun start() { connect(); watch.refresh() }
    fun end() { watch.close(); flock.stop(); Glance.clear() }

    companion object {
        val dashboard = Dashboard("https://duck.example.com".toHttpUrl(), "secret", "1", "Phone", "Home")
        suspend fun with(scope: CoroutineScope, paired: Boolean = true, had: Dashboard? = null, test: suspend (TwoDevices) -> Unit) {
            val both = TwoDevices(scope, paired, had)
            try { test(both) } finally { both.end() }
        }
        /** A press on a busy computer takes its own time, but a duck may never walk on for longer than this. */
        suspend fun until(seconds: Double = 3.0, met: () -> Boolean) {
            val limit = Clock.now() + seconds
            while (!met()) {
                if (Clock.now() > limit) throw AssertionError("Waited $seconds s in vain")
                delay(5)
            }
        }
    }
}
