package technology.tiny.quack.kit

import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.BufferedSink
import okio.ByteString
import okio.ByteString.Companion.toByteString

sealed interface SocketFrame {
    data class Text(val text: String) : SocketFrame
    class Data(val data: ByteArray) : SocketFrame
}

/** The socket ended. 4401 means this phone's key no longer works. */
class SocketClosed(val code: Int) : Exception("The connection ended ($code).")

interface Socket {
    /** Returns once the network has taken it. Throws [SocketClosed]. */
    suspend fun send(frame: SocketFrame)
    /** The next message. Throws [SocketClosed]. For one reader. */
    suspend fun receive(): SocketFrame
    /** Ends it now, also for whoever waits in [receive]. Never blocks. */
    fun close()
}

/** What the app asks for. Players and image loaders need [url] and [headers]; the headers hold the key, so never print them. */
class URLRequest(
    val url: HttpUrl,
    val method: String = "GET",
    val headers: Map<String, String> = emptyMap(),
    val body: ByteArray? = null,
    /** Seconds without any answer until it counts as lost. */
    val timeout: Double = 10.0,
)
class HTTPAnswer(val data: ByteArray, val status: Int)

/** How the app reaches a dashboard: the network, or the demo flock inside the app. */
interface Transport {
    /** Any status is an answer. Throws [QuackError.Unreachable] when there is none. */
    suspend fun data(request: URLRequest): HTTPAnswer
    /** The lines of a streamed answer. Throws [QuackError] when the status is not 200. */
    fun lines(request: URLRequest): Flow<String>
    fun socket(request: URLRequest): Socket
}

/** Why something did not work, in a sentence for the person. */
sealed class QuackError(message: String) : Exception(message, null, false, false) {
    /** The dashboard's own words. */
    data class Refused(val text: String) : QuackError(text)
    data object SignedOut : QuackError("This phone is no longer paired. Scan a new code from the dashboard.")
    data object Unreachable : QuackError("The dashboard cannot be reached. Check your connection.")
    data class Unexpected(val status: Int) : QuackError("The dashboard answered with an error ($status).")
    /** An answer came, but not one this app understands. */
    data object Unreadable : QuackError("The dashboard's answer could not be read. Update the dashboard or this app.")
    /** This would go to an AI service, and the person has not said yes to that yet. The app asks and does it again. */
    data class AskFirst(val sharing: Sharing) : QuackError(sharing.refusal())

    val asksFirst: Boolean get() = this is AskFirst
    val isForPhone: Boolean get() = asksFirst || this == Unreachable
    final override fun toString(): String = message.orEmpty()
}

/** What to show the person for any error. */
val Throwable.words: String get() = message?.takeIf { it.isNotBlank() } ?: "Something went wrong."

/** For the few things that must end properly although whoever began them is gone. */
internal val background = CoroutineScope(SupervisorJob() + Dispatchers.Default)

class NetworkTransport(
    /** Finished connections that stay open for the next request. */
    idle: Int = 5,
) : Transport {
    /**
     * When the last request began or ended. The dashboard's server closes a connection after 5 s without a request, and OkHttp
     * finds out only by sending the next one, which a command does not survive: see [SentOnce].
     */
    @Volatile private var used = Clock.now()
    private val client: OkHttpClient = OkHttpClient.Builder()
        // An answer of the agent or a rehearsal holds a connection for minutes. The others must not wait for it.
        .dispatcher(Dispatcher().apply { maxRequests = 128; maxRequestsPerHost = 64 })
        .connectionPool(ConnectionPool(idle, REST, TimeUnit.SECONDS))
        .followRedirects(false).followSslRedirects(false)
        .addInterceptor(SameAddress)
        .addInterceptor { chain ->
            // While the phone slept, the clock of OkHttp stood still, and so did the seconds of its connections.
            if (Clock.now() - used > REST) forgetNow()
            used = Clock.now()
            try { chain.proceed(chain.request()) } finally { used = Clock.now() }
        }
        .pingInterval(15, TimeUnit.SECONDS)
        .build()

    private fun call(request: URLRequest): Call = client(request).newCall(request.ready())
    private fun client(request: URLRequest): OkHttpClient {
        val time = (request.timeout * 1000).toLong().coerceAtLeast(1)
        return client.newBuilder().connectTimeout(minOf(time, 10_000), TimeUnit.MILLISECONDS)
            .readTimeout(time, TimeUnit.MILLISECONDS).writeTimeout(time, TimeUnit.MILLISECONDS).build()
    }

    override suspend fun data(request: URLRequest): HTTPAnswer = suspendCancellableCoroutine { out ->
        val call = call(request)
        out.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = out.resumeWithException(QuackError.Unreachable)
            override fun onResponse(call: Call, response: Response) {
                val answer = try { response.use { HTTPAnswer(it.body.bytes(), it.code) } } catch (_: IOException) { null }
                if (answer != null) out.resume(answer) else out.resumeWithException(QuackError.Unreachable)
            }
        })
    }

    override fun lines(request: URLRequest): Flow<String> = callbackFlow {
        val call = call(request)
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { close(QuackError.Unreachable) }
            override fun onResponse(call: Call, response: Response) {
                val problem = try {
                    response.use {
                        val source = it.body.source()
                        if (it.code != 200) {
                            source.request(65_536)
                            API.failure(it.code, source.buffer.readByteArray(minOf(65_536, source.buffer.size)))
                        } else {
                            while (true) {
                                val line = source.readUtf8Line() ?: break
                                if (line.isNotEmpty() && trySendBlocking(line).isFailure) break
                            }
                            null
                        }
                    }
                } catch (_: IOException) { QuackError.Unreachable }
                close(problem)
            }
        })
        awaitClose { call.cancel() }
    }

    override fun socket(request: URLRequest): Socket = NetworkSocket().also { it.start(client(request), request.ready()) }

    /**
     * Forgets the connections nobody uses now. The phone changed from Wi-Fi to mobile data or back: the old ones still
     * look open, and the next request would wait on one of them for nothing.
     */
    fun forgetConnections() { background.launch(Dispatchers.IO) { forgetNow() } }
    private fun forgetNow() = client.connectionPool.evictAll()

    private companion object {
        /** Seconds a connection is kept without a request. */
        const val REST = 4L
    }
}

private fun URLRequest.ready(): Request {
    val all = Headers.Builder()
    // A character that does not belong into a header would end the app here.
    for ((name, value) in headers) all.addUnsafeNonAscii(name, value.filter { it >= ' ' })
    val type = headers.entries.firstOrNull { it.key.equals("Content-Type", true) }?.value?.let { runCatching { it.toMediaType() }.getOrNull() }
    val needed = method in listOf("POST", "PUT", "PATCH")
    return Request.Builder().url(url).headers(all.build())
        .method(method, if (body != null || needed) SentOnce(body ?: ByteArray(0), type) else null).build()
}

/** Once a part of a command is out it is never sent again by itself: the dashboard may have done it already. */
private class SentOnce(private val data: ByteArray, private val type: MediaType?) : RequestBody() {
    override fun contentType() = type
    override fun contentLength() = data.size.toLong()
    override fun isOneShot() = true
    override fun writeTo(sink: BufferedSink) { sink.write(data) }
}

/**
 * The key, the messages and the passwords people type are for this dashboard. When it sends a request on to another
 * address, nothing follows; the answer is then the redirect itself. Without encryption only the own network is reached.
 */
internal object SameAddress : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        var request = chain.request()
        if (!request.url.isHttps && !PairingLink.isLocal(request.url.host)) throw IOException("Not without encryption")
        repeat(5) {
            val answer = chain.proceed(request)
            val next = next(request, answer) ?: return answer
            answer.close()
            request = next
        }
        return chain.proceed(request)
    }
    private fun next(request: Request, answer: Response): Request? {
        if (answer.code !in listOf(301, 302, 303, 307, 308)) return null
        val to = answer.header("Location")?.let(request.url::resolve) ?: return null
        if (!allows(request.url, to)) return null
        val plain = answer.code < 307 && request.method !in listOf("GET", "HEAD")
        return request.newBuilder().url(to).apply { if (plain) get().removeHeader("Content-Type") }.build()
    }
    fun allows(from: HttpUrl, to: HttpUrl): Boolean = from.scheme == to.scheme && from.host == to.host && from.port == to.port
}

private class NetworkSocket : WebSocketListener(), Socket {
    // When nobody reads, the network has to wait: what is read late is of no use, and memory is not endless.
    private val inbox = Channel<SocketFrame>(256)
    private val ended = AtomicReference<SocketClosed?>()
    @Volatile private var opened = false
    private lateinit var line: WebSocket
    fun start(client: OkHttpClient, request: Request) { line = client.newWebSocket(request, this) }

    override suspend fun send(frame: SocketFrame) {
        val taken = when (frame) { is SocketFrame.Text -> line.send(frame.text); is SocketFrame.Data -> line.send(frame.data.toByteString()) }
        if (!taken) throw ended.get() ?: SocketClosed(1006)
        // OkHttp only puts it into a queue. Senders of sound and pictures must notice when the network is slow.
        while (line.queueSize() > 0) { ended.get()?.let { throw it }; delay(2) }
    }
    override suspend fun receive(): SocketFrame = inbox.receive()
    override fun close() {
        val first = end(1000)
        // A line that is not up yet, or whose queue is stuck, has nobody to say goodbye to.
        if (!opened || !line.close(1000, null)) return line.cancel()
        if (first) background.launch { delay(3000); line.cancel() }
    }
    private fun end(code: Int): Boolean {
        val why = SocketClosed(code)
        if (!ended.compareAndSet(null, why)) return false
        // What came before the end can still be read.
        inbox.close(why)
        return true
    }

    override fun onOpen(webSocket: WebSocket, response: Response) { opened = true; if (ended.get() != null) webSocket.close(1000, null) }
    override fun onMessage(webSocket: WebSocket, text: String) { inbox.trySendBlocking(SocketFrame.Text(text)) }
    override fun onMessage(webSocket: WebSocket, bytes: ByteString) { inbox.trySendBlocking(SocketFrame.Data(bytes.toByteArray())) }
    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { end(code); webSocket.close(1000, null) }
    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { end(code) }
    // A refused handshake arrives as an HTTP status, not as a close code.
    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { end(if (response?.code == 401 || response?.code == 403) 4401 else 1006) }
}
