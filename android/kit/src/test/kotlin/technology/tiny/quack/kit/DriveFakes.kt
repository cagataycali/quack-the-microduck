package technology.tiny.quack.kit

import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference
import javax.imageio.ImageIO
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertNotNull
import org.junit.Assert.fail

/** One test on one thread, as on the phone's main thread. Everything it started in its scope ends with it. */
fun alone(seconds: Double = 120.0, test: suspend CoroutineScope.() -> Unit): Unit = runBlocking {
    VideoDecoder.phone = TestDecoder
    val broken = AtomicReference<Throwable?>()
    val all = CoroutineScope(coroutineContext + SupervisorJob() + CoroutineExceptionHandler { _, e -> broken.compareAndSet(null, e) })
    try { withTimeout((seconds * 1000).toLong()) { all.test() } } finally { all.cancel() }
    broken.get()?.let { throw AssertionError("A job ended with an error", it) }
}

/** Waits for a state, never for a time: a busy computer takes its own. `what` says what never came, with how it is instead. */
suspend fun until(what: String, seconds: Double = 10.0, now: () -> Any? = { "" }, met: () -> Boolean) {
    val limit = Clock.now() + seconds
    while (!met()) {
        if (Clock.now() > limit) throw AssertionError("Waited $seconds s in vain until $what. ${now()}")
        delay(5)
    }
}
/** The same without a text or with the time first. The line of the test then has to say what it waited for. */
suspend fun until(met: () -> Boolean) = until("the condition of this line is met", met = met)
suspend fun until(seconds: Double, what: String = "the condition of this line is met", met: () -> Boolean) = until(what, seconds, met = met)

/** One test with a flock that it plays the dashboard for. */
fun scripted(ducks: Map<String, JSON> = mapOf("duck" to ScriptedFlock.duck()), real: Boolean = false, test: suspend CoroutineScope.(ScriptedFlock) -> Unit) = alone {
    val s = ScriptedFlock.make(this, ducks, real)
    try { test(s) } finally { s.stop() }
}
/** The error that `job` ends with. */
suspend fun failure(job: suspend () -> Unit): Throwable {
    try { job() } catch (e: Exception) { return e }
    throw AssertionError("It should have failed")
}

/** Real answers of the dashboard, shared with the tests of the iPhone app. */
fun fixture(name: String): String = File("../../ios/Packages/QuackKit/Tests/QuackKitTests/Fixtures", name).readText()
fun fixtureJSON(name: String): JSON = JSON.parse(fixture(name))!!
fun <T : Any> read(name: String, kind: Reads<T>): T = fixtureJSON(name).read(kind).also { assertNotNull(name, it) }!!

/** The dashboard's code, which the live tests start: this repository, or what DUCK_THE_MINI names. */
val dashboardCode: File = (System.getenv("DUCK_THE_MINI")?.let(::File) ?: File("../..")).canonicalFile

/** A socket the test plays the dashboard for. */
class ScriptedSocket(val path: String) : Socket {
    private val inbox = Channel<SocketFrame>(Channel.UNLIMITED)
    private val ended = AtomicReference<Int?>()
    private val out = CopyOnWriteArrayList<String>()
    /** Called with everything the app sends. */
    @Volatile var onSend: ((ScriptedSocket, String) -> Unit)? = null

    val sent: List<String> get() = out.toList()
    val isClosed: Boolean get() = ended.get() != null
    fun packets(action: String): List<JSON> = sent.mapNotNull(JSON::parse).filter { it["action"].string == action }
    fun say(frame: SocketFrame) { inbox.trySend(frame) }
    fun say(text: String) = say(SocketFrame.Text(text))
    fun say(json: JSON) = say(json.line)
    fun end(code: Int) { if (ended.compareAndSet(null, code)) inbox.close(SocketClosed(code)) }
    override suspend fun send(frame: SocketFrame) {
        if (frame !is SocketFrame.Text) return
        ended.get()?.let { throw SocketClosed(it) }
        out += frame.text
        onSend?.invoke(this, frame.text)
        // The real one also gives way to others while the network takes it.
        yield()
    }
    override suspend fun receive(): SocketFrame = inbox.receive()
    override fun close() = end(1000)
}
class ScriptedTransport(private val onOpen: (ScriptedSocket) -> Unit) : Transport {
    private val all = CopyOnWriteArrayList<ScriptedSocket>()
    val sockets: List<ScriptedSocket> get() = all.toList()
    override suspend fun data(request: URLRequest): HTTPAnswer = throw QuackError.Unreachable
    override fun lines(request: URLRequest): Flow<String> = emptyFlow()
    override fun socket(request: URLRequest): Socket =
        ScriptedSocket(request.url.encodedPath + (request.url.encodedQuery?.let { "?$it" } ?: "")).also { all += it; onOpen(it) }
}
fun scriptedAPI(onOpen: (ScriptedSocket) -> Unit): Pair<API, ScriptedTransport> {
    val t = ScriptedTransport(onOpen)
    return API(Dashboard("https://duck.invalid".toHttpUrl(), "x", UUID.randomUUID().toString()), t) to t
}

/** A flock whose state the test decides. It repeats the state as a dashboard does. */
class ScriptedFlock private constructor(scope: CoroutineScope, ducks: Map<String, JSON>, private val real: Boolean) {
    val transport: ScriptedTransport
    val flock: Flock
    var ducks: Map<String, JSON> = ducks
        set(value) { val others = value.keys != field.keys; field = value; if (others) socket.say(about()); tell() }
    val socket: ScriptedSocket get() = transport.sockets.last { it.path == "/ws" }
    private val beat: Job
    private var beats = 0

    init {
        val (api, transport) = scriptedAPI { it.say(about()) }
        this.transport = transport
        flock = Flock(api, scope)
        flock.start()
        beat = scope.launch { while (true) { tell(); beats += 1; delay(50) } }
    }
    private fun about() = json("type" to "flock", "ducks" to ducks.keys.sorted().map { mapOf("id" to it, "name" to it, "mode" to if (real) "robot" else "sim") })
    private fun tell() { transport.sockets.lastOrNull { it.path == "/ws" }?.say(json("type" to "state", "peer" to "p", "ducks" to ducks)) }
    fun stop() { beat.cancel(); flock.stop() }
    /** Lets some time pass, to see that nothing happens: as much as the dashboard needs for so many messages. */
    suspend fun pass(messages: Int) { val until = beats + messages; until("$messages messages came") { beats >= until } }

    companion object {
        fun duck(epoch: Int = 1, armed: Boolean = true, seat: Boolean = false, blocked: String? = null): JSON = json(
            "online" to true, "seat" to seat, "games" to emptyList<String>(), "readiness" to mapOf("sitting" to seat),
            "control" to mapOf("epoch" to epoch, "stamp" to 1, "armed" to armed, "blocked" to blocked),
        )
        suspend fun make(scope: CoroutineScope, ducks: Map<String, JSON> = mapOf("duck" to duck()), real: Boolean = false): ScriptedFlock =
            ScriptedFlock(scope, ducks, real).also { s -> until("the scripted link is open", now = { s.flock.connection }) { s.flock.connection == Flock.Connection.open && s.flock.targets.isNotEmpty() } }
    }
}

/** Decodes with Java's own means, as the app does with Android's. */
object TestDecoder : VideoDecoder {
    class Image(val pixels: BufferedImage) : VideoImage {
        override val width: Int get() = pixels.width
        override val height: Int get() = pixels.height
    }
    override fun decode(jpeg: ByteArray, largest: Int?): VideoImage? {
        val whole = ImageIO.read(jpeg.inputStream()) ?: return null
        val most = maxOf(whole.width, whole.height)
        return if (largest == null || most <= largest) Image(whole) else Image(drawn(whole, whole.width * largest / most, whole.height * largest / most))
    }
    override fun soften(image: VideoImage): VideoImage = Image(drawn(drawn((image as Image).pixels, 8, 8), 64, 64))
    private fun drawn(from: BufferedImage, width: Int, height: Int) =
        BufferedImage(width, height, BufferedImage.TYPE_INT_RGB).also { to -> to.createGraphics().run { drawImage(from, 0, 0, width, height, null); dispose() } }
}
fun picture(width: Int = 64, height: Int = 48): ByteArray {
    val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
    image.createGraphics().run { color = Color(230, 153, 26); fillRect(0, 0, width, height); dispose() }
    return ByteArrayOutputStream().also { if (!ImageIO.write(image, "jpeg", it)) fail("No JPEG writer") }.toByteArray()
}
