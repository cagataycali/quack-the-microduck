package technology.tiny.quack.kit

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The demo flock: a pretend dashboard inside the app that answers the same requests as a real one.
 * It lets people try Quack without a robot, and gives reviewers, screenshots and tests something to show.
 * Everything happens in `DemoWorld`; this only carries requests to it and answers back.
 */
class DemoTransport internal constructor(internal val world: DemoWorld) : Transport {
    /** `scenes` puts ducks into states that are hard to reach by hand, for screenshots and tests: see `DemoScene`. */
    constructor(seed: Long = 7, scenes: List<String> = DemoTransport.scenes) : this(DemoWorld(seed, scenes(scenes)))
    internal constructor(clock: DemoClock, vararg scenes: String) : this(DemoWorld(7, scenes(scenes.asList()), clock))

    override suspend fun data(request: URLRequest): HTTPAnswer = withContext(world.place) { world.answer(DemoRequest(request)).let { HTTPAnswer(it.body, it.status) } }

    override fun lines(request: URLRequest): Flow<String> = channelFlow {
        try {
            withContext(world.place) { world.chat(DemoRequest(request)) { trySend(it.line) } }
        } catch (no: DemoRefused) { throw QuackError.Refused(no.text) }
    }.buffer(Channel.UNLIMITED)

    override fun socket(request: URLRequest): Socket {
        val line = DemoLine()
        world.scope.launch { world.serve(line, DemoRequest(request)) }
        return DemoSocket(line)
    }

    companion object {
        val shared: DemoTransport by lazy { DemoTransport() }
        /** What draws the camera's pictures. The app names its own at launch; without one the demo has no camera. */
        @Volatile var painter: Painter? = null
        /** The scenes of [shared], for screenshots. Set them before anybody asks for it. */
        @Volatile var scenes: List<String> = emptyList()
        private fun scenes(names: List<String>) = DemoScene.entries.filterTo(mutableSetOf()) { it.name in names }
    }
}

internal val demoAddress = Dashboard.demo.url.toString().trimEnd('/')

internal class DemoRequest(request: URLRequest) {
    val method = request.method
    val whole = request.url.encodedPath
    /** "/api/ducks/plum" is ["ducks", "plum"]. */
    val path = request.url.pathSegments.filter { it.isNotEmpty() }.let { if (it.firstOrNull() == "api") it.drop(1) else it }
    val query = request.url.queryParameterNames.associateWith { request.url.queryParameter(it) ?: "" }
    val body = request.body?.let(JSON::parse) ?: JSON.Null
}
internal class DemoAnswer(val body: ByteArray, val status: Int = 200) {
    constructor(json: JSON, status: Int = 200) : this(json.line.encodeToByteArray(), status)
}

/** The app's end of a socket. */
private class DemoSocket(val line: DemoLine) : Socket {
    private fun closed() = SocketClosed(line.outbox.code ?: 1006)
    override suspend fun send(frame: SocketFrame) { if (!line.inbox.put(frame)) throw closed() }
    override suspend fun receive(): SocketFrame = line.outbox.next() ?: throw closed()
    override fun close() = line.end(1000)
}
/** The world's end: it reads `inbox` and answers with `tell`. */
internal class DemoLine {
    val inbox = DemoMailbox()
    val outbox = DemoMailbox()
    val isOpen: Boolean get() = outbox.code == null
    fun tell(json: JSON) { outbox.put(SocketFrame.Text(json.line)) }
    fun tell(data: ByteArray) { outbox.put(SocketFrame.Data(data)) }
    /** How everything is now. It takes the place of an older one that nobody has read yet, so a slow reader never acts on the past. */
    fun tellState(json: JSON) {
        // A screen that was forgotten without closing its line must not keep the demo running.
        if (outbox.missed > FORGOTTEN) end(1006) else outbox.put(SocketFrame.Text(json.line), state = true)
    }
    /** Whoever has not read what was sent before still gets it. */
    fun end(code: Int) { inbox.close(code); outbox.close(code) }

    private companion object {
        /** Half a minute of states. */
        const val FORGOTTEN = 450
    }
}
