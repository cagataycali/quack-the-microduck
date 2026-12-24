package technology.tiny.quack.kit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import java.time.Instant
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A picture the phone can draw. The app's own kind holds an Android bitmap. */
interface VideoImage {
    val width: Int
    val height: Int
    /** Its feed shows another one from now on. The memory of this one may serve a later picture. */
    fun replaced() {}
}
/** Turns a JPEG into something to draw. The app names its own at launch: `VideoDecoder.phone = …`. */
interface VideoDecoder {
    /** `largest` is the longest side a view needs, or null for the camera's own size. Null when it is no picture. */
    fun decode(jpeg: ByteArray, largest: Int?): VideoImage?
    /** The same picture, tiny and soft, to fill the room around it: down to a few pixels and up again costs next to nothing. */
    fun soften(image: VideoImage): VideoImage?

    companion object { @Volatile var phone: VideoDecoder? = null }
}

/** One picture of a duck's camera, decoded and ready to draw, with the AprilTags in it where somebody asked for them. */
class VideoFrame(val image: VideoImage, val glow: VideoImage?, val jpeg: ByteArray, val number: Int, val date: Instant, val tags: TagReading? = null) {
    /** Width divided by height. */
    val aspect: Double get() = image.width.toDouble() / maxOf(1, image.height)

    companion object {
        /**
         * Decodes away from the main thread: a picture is only drawn once it is ready. `header` is what the dashboard said
         * about its tags, null when nobody asked, and `last` what was drawn before.
         */
        suspend fun decode(jpeg: ByteArray, number: Int, largest: Int? = null, header: String? = null, last: TagReading? = null): VideoFrame? = withContext(Dispatchers.Default) {
            val decoder = VideoDecoder.phone ?: return@withContext null
            val image = runCatching { decoder.decode(jpeg, largest) }.getOrNull()?.takeIf { it.width > 0 && it.height > 0 } ?: return@withContext null
            VideoFrame(image, runCatching { decoder.soften(image) }.getOrNull(), jpeg, number, Instant.now(), header?.let { TagReading.steady(last, tags(it, image), Clock.now()) })
        }
        /** Tags measured in a picture of another size would be drawn beside the real ones. */
        private fun tags(header: String, image: VideoImage) =
            JSON.parse(header)?.get("apriltags")?.read(TagReading)?.takeIf { it.width == image.width && it.height == image.height }
    }
}

/**
 * A duck's camera, live. Every view of the same duck shares one feed; it runs while at least one of them holds it.
 *
 *     val feed = VideoFeed.shared(duck.id, flock)
 *     LaunchedEffect(feed) { feed.hold() }        LaunchedEffect(feed) { feed.readTags() }
 */
class VideoFeed(val duck: String, internal val api: API, private val scope: CoroutineScope, internal var timing: Timing = Timing()) {
    enum class State {
        /** No picture yet. */
        waiting,
        /** The picture shown is younger than a second. Driving by camera depends on it. */
        fresh,
        /** The picture shown is old. */
        stale,
        /** There was no picture for a while, so none is shown. */
        gone,
    }
    /** Seconds. */
    data class Timing(
        val stale: Double = 1.0,
        val gone: Double = 10.0,
        /** The dashboard closes after 5 s without a new picture: a duck may be reached over a phone's hotspot. Longer silence means a dead link. */
        val answer: Double = 6.5,
        val retry: Double = 0.4,
        val slowest: Double = 5.0,
        /** Swapping two views must not reconnect. */
        val linger: Double = 0.6,
        val tick: Double = 0.1,
    )
    var state by mutableStateOf(State.waiting); private set
    var frame by mutableStateOf<VideoFrame?>(null, referentialEqualityPolicy()); private set
    /** The longest side in pixels a view needs, for a watch or a widget. Null keeps the camera's own size. */
    var largest: Int? = null

    internal var viewers = 0; private set
    /** The views that want the AprilTags. One is enough to ask for them. */
    internal var readers = 0; private set
    /** False for a dashboard from before the AprilTags. It may have been updated by the time the camera is opened again. */
    var readsTags by mutableStateOf(true); private set
    private var runner: Job? = null
    private var clock: Job? = null
    private var ending: Job? = null
    private var socket: Socket? = null
    private var asked: Double? = null
    private var last = Clock.now()
    private var count = 0

    companion object {
        /** The one feed of this duck. It lives as long as the flock. */
        fun shared(duck: String, on: Flock): VideoFeed = on.feeds.getOrPut(duck) { VideoFeed(duck, on.api, on.scope) }
    }

    /** Keeps the feed running until the caller is cancelled, which `LaunchedEffect` does when the view goes away. */
    suspend fun hold(): Nothing = withContext(scope.coroutineContext[ContinuationInterceptor] ?: EmptyCoroutineContext) {
        viewers += 1
        ending?.cancel(); ending = null
        if (runner == null) start()
        try { awaitCancellation() } finally {
            viewers -= 1
            if (viewers == 0) scope.begin({ ending = it }) {
                pause(timing.linger)
                if (viewers == 0) stop()
            }
        }
    }
    /** Asks for the AprilTags with each picture until the caller is cancelled. Reading them takes the dashboard some work, so only a large view does. */
    suspend fun readTags(): Nothing = withContext(scope.coroutineContext[ContinuationInterceptor] ?: EmptyCoroutineContext) {
        readers += 1
        try { awaitCancellation() } finally { readers -= 1 }
    }
    private suspend fun pause(seconds: Double) = delay((seconds * 1000).toLong())
    private fun start() {
        readsTags = true
        state = State.waiting; put(null); last = Clock.now()
        scope.begin({ runner = it }) { run() }
        scope.begin({ clock = it }) { while (true) { pause(timing.tick); look() } }
    }
    private fun stop() {
        runner?.cancel(); runner = null
        clock?.cancel(); clock = null
        socket?.close(); socket = null
        asked = null; put(null); state = State.waiting
        Snapshot.sendApplyNotifications()
    }
    private fun put(next: VideoFrame?) {
        val old = frame
        frame = next
        old?.image?.replaced(); old?.glow?.replaced()
    }
    /** Says how old the picture is and gives up on a link that went silent. */
    private fun look() {
        val now = Clock.now()
        asked?.let { if (now - it > timing.answer) { asked = null; socket?.close() } }
        val age = now - last
        if (age > timing.gone) { state = State.gone; put(null) } else if (age > timing.stale && state == State.fresh) state = State.stale
        Snapshot.sendApplyNotifications()
    }

    private suspend fun run() {
        var pause = timing.retry
        while (true) {
            val socket = api.socket("/ws/video", mapOf("duck" to duck))
            this.socket = socket
            var code = 1006
            var wish = "next"
            try {
                while (true) {
                    // Asking only after the last picture is shown keeps the feed at the speed of the link, never behind it.
                    asked = Clock.now()
                    wish = if (readers > 0 && readsTags) "tags" else "next"
                    socket.send(SocketFrame.Text(wish))
                    // What the dashboard says about the tags comes just before the picture it is about.
                    var header: String? = null
                    var answer = socket.receive()
                    while (answer !is SocketFrame.Data) { header = (answer as SocketFrame.Text).text; answer = socket.receive() }
                    asked = null
                    val next = VideoFrame.decode(answer.data, count + 1, largest, header.takeIf { wish == "tags" }, frame?.tags) ?: break
                    count += 1
                    last = Clock.now(); put(next); state = State.fresh
                    Snapshot.sendApplyNotifications()
                    pause = timing.retry
                }
            } catch (closed: SocketClosed) { code = closed.code } catch (e: CancellationException) { throw e } catch (_: Exception) {
            } finally { socket.close() }
            asked = null
            // The phone was removed: the live link says so and the app returns to pairing.
            if (code == 4401) return
            if (code == 1008 && wish == "tags") { readsTags = false; continue }
            pause(pause)
            pause = minOf(timing.slowest, pause * 1.7)
        }
    }
}
