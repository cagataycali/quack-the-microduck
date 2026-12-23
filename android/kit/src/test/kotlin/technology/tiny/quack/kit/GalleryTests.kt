package technology.tiny.quack.kit

import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

typealias MovesReply = suspend (URLRequest) -> Pair<Int, String>

/** A dashboard that answers what a test tells it to. */
class MovesBoard(private val reply: MovesReply) : Transport {
    private val log = CopyOnWriteArrayList<URLRequest>()
    val asked: List<URLRequest> get() = log.toList()
    val paths: List<String> get() = asked.map { it.url.encodedPath }
    /** The ducks this dashboard has. */
    @Volatile var ducks: List<Duck> = emptyList()

    override suspend fun data(request: URLRequest): HTTPAnswer {
        log += request
        val (status, text) = reply(request)
        return HTTPAnswer(text.encodeToByteArray(), status)
    }
    override fun lines(request: URLRequest): Flow<String> = emptyFlow()
    /** Says who the ducks are and then how they are, as the dashboard does. */
    override fun socket(request: URLRequest): Socket = object : Socket {
        private var said: List<About>? = null
        override suspend fun send(frame: SocketFrame) {}
        override suspend fun receive(): SocketFrame {
            val now = ducks; val about = now.map { it.about }
            if (said != about) { said = about; return SocketFrame.Text(json("type" to "flock", "ducks" to about.map(::who)).line) }
            delay(20)
            return SocketFrame.Text(json("type" to "state", "peer" to "me", "ducks" to now.associate { it.id to how(it.live) }).line)
        }
        override fun close() {}
    }
    private fun who(a: About) = json("id" to a.id, "name" to a.name, "mode" to a.mode, "allow_motion" to a.allowMotion, "moves" to a.moves)
    private fun how(l: Live) = sparse(
        "online" to l.online, "error" to l.error, "seat" to l.seat, "games" to l.games,
        "control" to sparse("epoch" to 1, "stamp" to 1, "armed" to l.control.armed, "blocked" to l.control.blocked, "effect" to l.control.effect),
    )
}
fun movesBoard(reply: MovesReply): Pair<API, MovesBoard> = MovesBoard(reply).let { API(Dashboard("http://127.0.0.1:1".toHttpUrl(), ""), it) to it }
fun movesFolder(): File = Files.createTempDirectory("quack-tests-").toFile().apply { deleteOnExit() }

const val movesHub = "https://huggingface.co/datasets/a/b/resolve/main/"
const val movesGalleryAnswer = """
{"generated":"2026-12-22T08:55:40.618Z","stale":false,"policies":[
 {"id":"ada/microduck-first-one","description":"Lifts a foot","event":"","rollers":false,"mods":false,"license":"mit","likes":3,"downloads":10,
  "modified":"2026-09-01T00:00:00.000Z","video":"","poster":"","authorVideo":false,"simulator":"https://huggingface.co/spaces/x/y?move=ada%2Fone"},
 {"id":"bo/Microduck_second","description":"","event":"some-event","rollers":true,"mods":false,"license":"","likes":9,"downloads":2,
  "modified":"2026-11-01T00:00:00.000Z","video":"${movesHub}bo.mp4","poster":"${movesHub}bo.jpg","authorVideo":true,"simulator":"javascript:alert(1)"},
 {"id":"bo/Microduck_second","description":"twice"},
 {"id":"pollen-robotics/third","likes":"many","mods":true,"video":"http://huggingface.co/plain.mp4"},
 {"id":7}, {"name":"no id"}
]}
"""
const val movesClipsAnswer = """
{"ada/microduck-first-one":{"video":"${movesHub}ada.mp4","poster":"${movesHub}ada.jpg","webm":"","sha":"abc","authorVideo":false},
 "zoe/only-found-by-search":{"video":"${movesHub}zoe.mp4","poster":"","authorVideo":true},
 "eve/elsewhere":{"video":"https://huggingface.co.evil.example/x.mp4","poster":""}}
"""

class GalleryTests {
    private fun gallery() = Gallery.read(movesGalleryAnswer.encodeToByteArray(), movesClipsAnswer.encodeToByteArray())

    @Test fun readsWhatItUnderstandsAndDropsTheRest() = alone {
        val g = gallery()
        assertEquals(listOf("ada/microduck-first-one", "bo/Microduck_second", "pollen-robotics/third"), g.moves.map { it.id })
        assertEquals(listOf("First one", "Second", "Third"), g.moves.map { it.title })
        assertTrue(g.moves[0].clip?.sha == "abc" && g.moves[0].clip?.poster != null && g.moves[1].clip?.byAuthor == true)
        assertTrue("only links to Hugging Face are kept", g.moves[0].simulator != null && g.moves[1].simulator == null)
        assertTrue(g.moves[2].let { it.clip == null && it.likes == 0 && it.official && it.author == "Pollen Robotics" })
        assertTrue(g.clips.size == 2 && g.clips["zoe/only-found-by-search"] != null)
        assertNotNull(g.moves[0].date)
        assertNull("films are not needed", Gallery.read(movesGalleryAnswer.encodeToByteArray(), null).moves[0].clip)
        assertEquals(QuackError.Unreadable, failure { Gallery.read("<html>".encodeToByteArray(), null) })
    }
    @Test fun onlyHuggingFace() {
        for (good in listOf("https://huggingface.co/a", "https://us.aws.cdn.hf.co/x", "https://cdn-lfs.huggingface.co/x")) assertTrue(good, Hub.allows(good.toHttpUrlOrNull()))
        for (bad in listOf(
            "http://huggingface.co/a", "https://hf.co.example.com", "https://nothf.co", "https://me:pw@huggingface.co/a", "https://huggingface.co:8443/a", "file:///etc/hosts",
        )) assertFalse(bad, Hub.allows(bad.toHttpUrlOrNull()))
        assertFalse(Hub.allows(null))
    }
    @Test fun filters() {
        val moves = gallery().moves
        fun ids(saved: Set<String> = emptySet(), change: GalleryFilter.() -> GalleryFilter) = GalleryFilter().change().apply(moves, saved).map { it.owner }
        assertEquals(listOf("ada", "bo", "pollen-robotics"), ids { this })
        assertEquals(listOf("ada"), ids { copy(text = "FOOT  first") })
        assertEquals(listOf("ada"), ids { copy(text = "first-one") })
        assertEquals(emptyList<String>(), ids { copy(text = "foot second") })
        assertEquals(listOf("ada"), ids { copy(gear = GalleryFilter.Gear.feet) })
        assertEquals(listOf("bo"), ids { copy(gear = GalleryFilter.Gear.rollers) })
        assertEquals(listOf("pollen-robotics"), ids { copy(gear = GalleryFilter.Gear.modified) })
        assertEquals(listOf("pollen-robotics"), ids { copy(official = true) })
        assertEquals(listOf("ada", "bo"), ids { copy(filmed = true) })
        assertEquals(listOf("bo"), ids { copy(event = "some-event") })
        assertEquals(listOf("bo"), ids(setOf("bo/Microduck_second")) { copy(saved = true) })
        assertEquals(listOf("bo", "ada", "pollen-robotics"), ids { copy(order = GalleryFilter.Order.likes) })
        assertEquals(listOf("bo", "ada", "pollen-robotics"), ids { copy(order = GalleryFilter.Order.newest) })
        assertEquals("the gallery does not say how a move starts", emptyList<String>(), ids { copy(seated = true) })
    }
    @Test fun namesInAPersonsOrder() {
        assertEquals(listOf("a nod", "Hop 2", "hop 010", "Hop 11", "Hop on", "Zoom"), listOf("Zoom", "Hop 11", "Hop on", "hop 010", "a nod", "Hop 2").sortedWith(ByName()))
    }
    @Test fun keepsTheGallery() = alone {
        val dashboard = Dashboard("https://a.example".toHttpUrl(), ""); val place = movesFolder()
        val shelf = GalleryShelf(dashboard, place)
        assertNull(shelf.load())
        val g = gallery()
        shelf.save(g)
        assertEquals(g.moves, shelf.load()?.moves)
        assertEquals(g.clips, shelf.load()?.clips)
        assertNull("the demo has its own", GalleryShelf(Dashboard.demo, place).load())
    }
}

/** Answers instead of Hugging Face. */
class GalleryStandIn : Interceptor {
    private val log = CopyOnWriteArrayList<Request>()
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request().also { log += it }; val path = request.url.encodedPath
        val status = if (path.endsWith("away.mp4")) 302 else if (path.endsWith("gone.mp4")) 404 else 200
        val size = if (path.endsWith("huge.mp4")) GalleryMedia.largest.toInt() + 1 else if (status == 200) 1000 else 0
        return Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(status).message("").body(ByteArray(size) { 1 }.toResponseBody())
            .apply { if (status == 302) header("Location", if ("near" in path) "https://us.aws.cdn.hf.co/x.mp4" else "https://elsewhere.example/x.mp4") }.build()
    }
    fun asked(end: String): List<Request> = log.filter { it.url.encodedPath.endsWith(end) }
}

class GalleryMediaTests {
    private val hub = GalleryStandIn()
    private fun media(limit: Long = 1 shl 20) = GalleryMedia(movesFolder(), limit, hub)
    private fun at(name: String): HttpUrl = (movesHub + name).toHttpUrl()

    @Test fun fetchesOnceWithoutSayingWho() = alone {
        val media = media(); val url = at("once.mp4")
        val a = async { media.file(url) }; val b = async { media.file(url) }
        assertEquals(a.await(), b.await())
        media.file(url)
        val asked = hub.asked("once.mp4")
        assertEquals(1, asked.size)
        assertTrue(asked[0].header("User-Agent") == "Quack" && asked[0].header("Accept-Language") == "*")
        assertTrue(setOf("User-Agent", "Accept-Language", "Accept", "Accept-Encoding").containsAll(asked[0].headers.names()))
    }
    @Test fun savesDataUnlessSomebodyAsks() = alone {
        val media = media().apply { saving = { true } }
        assertTrue(failure { media.file(at("once.mp4")) } is QuackError)
        assertTrue(hub.asked("once.mp4").isEmpty())
        assertTrue("posters are small", media.file(at("once.jpg")).length() == 1000L)
        assertTrue("a tap on Play is a wish", media.file(at("once.mp4"), wanted = true).exists())
    }
    @Test fun refusesOtherPlaces() = alone {
        val media = media()
        for (bad in listOf("https://elsewhere.example/a.mp4", movesHub + "away.mp4", movesHub + "gone.mp4", movesHub + "huge.mp4")) {
            assertTrue(bad, failure { media.file(bad.toHttpUrl()) } is QuackError.Refused)
        }
        assertTrue(hub.asked("/x.mp4").isEmpty() && hub.asked("/a.mp4").isEmpty())
        assertTrue("its own file servers are fine", media.file(at("near-away.mp4")).exists())
    }
    @Test fun makesRoom() = alone {
        val media = media(limit = 2500)
        val urls = (0..<4).map { at("room-$it.mp4") }
        for (url in urls) { media.file(url); delay(20) }
        assertNull(media.kept(urls[0]))
        assertNotNull(media.kept(urls[3]))
    }
}
