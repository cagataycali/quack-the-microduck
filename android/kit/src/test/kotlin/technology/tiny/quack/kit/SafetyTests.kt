package technology.tiny.quack.kit

import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A web server on this computer whose answers a test decides. Without an answer the request hangs. `hangsUp`: it closes the
 * connection after each answer without saying so before, as a server does that has waited long enough.
 */
class SafetyServer(private val hangsUp: Boolean = false, private val answer: (String) -> String?) {
    private val listener = ServerSocket(0, 200, InetAddress.getByName("127.0.0.1"))
    private val open = CopyOnWriteArrayList<java.net.Socket>()
    val requests = CopyOnWriteArrayList<String>()
    val url: HttpUrl = "http://127.0.0.1:${listener.localPort}".toHttpUrl()

    init {
        thread(isDaemon = true) {
            while (true) {
                val one = try { listener.accept() } catch (_: java.io.IOException) { break }
                open += one
                thread(isDaemon = true) { runCatching { serve(one) } }
            }
        }
    }
    fun stop() { listener.close(); open.forEach { it.close() } }
    private fun serve(one: java.net.Socket) {
        val from = one.getInputStream().buffered()
        while (true) {
            val head = StringBuilder()
            while (!head.endsWith("\r\n\r\n")) { val c = from.read(); if (c < 0) return; head.append(c.toChar()) }
            val size = Regex("content-length: *(\\d+)", RegexOption.IGNORE_CASE).find(head)?.groupValues?.get(1)?.toInt() ?: 0
            val text = head.toString() + from.readNBytes(size).decodeToString()
            requests += text
            val said = answer(text) ?: continue
            one.getOutputStream().run { write(said.encodeToByteArray()); flush() }
            if (hangsUp) return one.close()
        }
    }
    companion object {
        fun ok(body: String) = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.encodeToByteArray().size}\r\n\r\n$body"
        fun moved(to: String) = "HTTP/1.1 307 Moved\r\nLocation: $to\r\nContent-Length: 0\r\n\r\n"
        const val STOPPED = """{"ok":true,"message":"Drive stopped.","results":[]}"""
    }
}

/** The dashboard's sockets as the test says, and its HTTP as `answer` says. */
private class SafetyTransport(private val sockets: ScriptedTransport, private val answer: suspend (URLRequest) -> String) : Transport {
    override suspend fun data(request: URLRequest) = HTTPAnswer(answer(request).encodeToByteArray(), 200)
    override fun lines(request: URLRequest): Flow<String> = sockets.lines(request)
    override fun socket(request: URLRequest): Socket = sockets.socket(request)
}

class SafetyTests {
    /** A connected flock with one duck. `confirms`: the open link answers Stop. */
    private suspend fun CoroutineScope.linked(confirms: Boolean, http: suspend (URLRequest) -> String): Pair<Flock, ScriptedTransport> {
        val (_, sockets) = scriptedAPI { socket ->
            socket.onSend = { s, line ->
                val said = JSON.parse(line)
                if (confirms && said?.get("action")?.string == "stop") s.say(json("type" to "ack", "id" to said["id"], "message" to "Stopped over the link."))
            }
            socket.say("""{"type":"flock","ducks":[{"id":"duck","name":"duck","mode":"robot"}]}""")
            socket.say(json("type" to "state", "peer" to "p", "ducks" to mapOf("duck" to ScriptedFlock.duck())))
        }
        val flock = Flock(API(Dashboard("https://duck.invalid".toHttpUrl(), "x"), SafetyTransport(sockets, http)), this)
        flock.start()
        until("the link is open") { flock.connection == Flock.Connection.open }
        return flock to sockets
    }
    private suspend fun timed(limit: Double, job: suspend () -> Unit) {
        val start = Clock.now()
        job()
        assertTrue("It took ${Clock.now() - start} s", Clock.now() - start < limit)
    }

    // Stop

    @Test fun stopDoesNotWaitBehindSlowRequests() = alone {
        val server = SafetyServer { if (it.startsWith("POST /api/control/stop")) SafetyServer.ok(SafetyServer.STOPPED) else null }
        val api = API(Dashboard(server.url, "x"))
        // Every connection the app allows itself to one address is taken, and more are waiting.
        val slow = List(70) { n -> launch { maybe { api.data("/slow/$n", timeout = 20.0) } } }
        until("all connections are taken", now = { server.requests.size }) { server.requests.size >= 64 }
        timed(2.0) { assertEquals("Drive stopped.", api.stop().message) }
        slow.forEach { it.cancel() }
        server.stop()
    }
    @Test fun stopUsesTheOpenLinkWhenHTTPHangs() = alone {
        val (flock, sockets) = linked(confirms = true) { awaitCancellation() }
        timed(2.0) { assertEquals("Stopped over the link.", flock.halt()) }
        assertEquals(1, sockets.sockets[0].packets("stop").size)
        flock.stop()
    }
    /** The dashboard stops once for each Stop it gets. A second one, arriving late, would pause controls just resumed. */
    @Test fun oneStopIsSentOnce() = alone {
        val asked = AtomicInteger()
        val (flock, sockets) = linked(confirms = true) { asked.incrementAndGet(); throw QuackError.Unreachable }
        assertEquals("Stopped over the link.", flock.halt())
        // The second way would have begun after 0.3 s.
        delay(600)
        assertEquals(0, asked.get())
        assertEquals(1, sockets.sockets[0].packets("stop").size)
        flock.stop()
    }
    @Test fun stopFollowsOverHTTPWhenTheLinkStaysSilent() = alone {
        val asked = AtomicInteger()
        val (flock, sockets) = linked(confirms = false) { asked.incrementAndGet(); SafetyServer.STOPPED }
        timed(1.5) { assertEquals("Drive stopped.", flock.halt()) }
        assertEquals(1, asked.get())
        assertEquals(1, sockets.sockets[0].packets("stop").size)
        flock.stop()
    }
    @Test fun stopUsesHTTPWhenTheLinkIsDead() = alone {
        val (flock, sockets) = linked(confirms = false) { SafetyServer.STOPPED }
        // The link still looks open, but nothing has come for a while and nothing answers.
        until("the link is stale") { flock.isStale }
        timed(1.0) { assertEquals("Drive stopped.", flock.halt()) }
        until("the link was tried too") { sockets.sockets[0].packets("stop").size == 1 }
        flock.stop()
    }
    @Test fun stopSaysWhenNothingConfirmed() = alone {
        val (flock, _) = linked(confirms = false) { throw QuackError.Refused("Stop unconfirmed. The robot did not answer.") }
        flock.stop()
        assertEquals("Stop unconfirmed. The robot did not answer.", flock.halt())
    }
    /** The link can only stop. It must not answer for a release that has not happened. */
    @Test fun releaseIsConfirmedOverHTTP() = alone {
        val (flock, sockets) = linked(confirms = true) { delay(100); SafetyServer.STOPPED }
        assertEquals("Drive stopped.", flock.halt(release = true))
        assertTrue(sockets.sockets[0].packets("stop").isEmpty())
        flock.stop()
    }

    /** The phone slept a while, and the server closed the connection that still looks open here. */
    @Test fun aCommandAfterASleepArrives() = alone {
        val server = SafetyServer(hangsUp = true) { SafetyServer.ok("{}") }
        val api = API(Dashboard(server.url, "x"), NetworkTransport())
        val real = Clock.nanos
        try {
            repeat(3) {
                api.call("POST", "/api/config", JSON, json("n" to it))
                val now = Clock.nanos
                Clock.nanos = { now() + 60_000_000_000 }
            }
        } finally { Clock.nanos = real }
        assertEquals(3, server.requests.size)
        server.stop()
    }

    // Asking first

    private val moves = listOf(Move("hop", "Hop"), Move("back-flip", "Backflip", about = "Jumps over backwards", trusted = false))
    @Test fun tripsAndFallsAreAskedAbout() {
        fun asks(step: String) = Steps.question(listOf("look left", step), "Pip", moves) != null
        val risky = listOf(
            "go to the kitchen", "Please walk back to 1.00 -2.13", "return to door", "come to me", "go to back door", "explore", "explore the room", "look all around", "survey",
            "back-flip", "Back flip", "backflip", "do the flip trick", "flips",
        )
        val plain = listOf(
            "walk forward 2", "walk to the left 2", "go back 1", "go to the right", "turn left 90 degrees", "look up", "hop", "sit", "wait 1", "curious", "come here", "",
        )
        for (step in risky) assertTrue(step, asks(step))
        for (step in plain) assertTrue(step, !asks(step))
        assertEquals("Pip will walk by itself: go to the kitchen.", Steps.question(listOf("Go to the kitchen"), "Pip", emptyList())?.text)
        val about = About("a", "Pip", mode = Mode.robot, moves = moves)
        assertNotNull(Steps.question(listOf("explore"), Duck(about)))
        assertNull("a simulated duck needs no floor", Steps.question(listOf("explore"), Duck(about.copy(mode = Mode.sim))))
    }
    /** Shortcuts, widgets and the assistant: nothing is sent to a real duck before a person agreed. */
    @Test fun nothingIsSentBeforeAYes() = scripted(real = true) { s ->
        Remote.shared = s.flock
        try {
            s.socket.onSend = { socket, line -> JSON.parse(line)?.get("id")?.string?.let { socket.say(json("type" to "ack", "id" to it, "message" to "Started.")) } }
            assertTrue(failure { Remote.run(listOf("explore")) } is Steps.Question)
            assertTrue(s.socket.packets("combo").isEmpty())
            Remote.run(listOf("explore"), sure = true)
            Remote.run(listOf("walk forward 1"))
            assertEquals(2, s.socket.packets("combo").size)
        } finally { Remote.shared = null }
    }

    // Keep controls on

    private fun off(keep: Boolean) = json("online" to true, "control" to mapOf("epoch" to 1, "stamp" to 1, "armed" to false, "keep" to keep))
    @Test fun oneKeptDuckDoesNotKeepTheOthersOn() = scripted(mapOf("a" to off(true), "b" to off(false), "c" to off(false)), real = true) { s ->
        s.socket.onSend = { socket, line -> JSON.parse(line)?.takeIf { it["action"].string == "arm" }?.let { socket.say(json("type" to "ack", "id" to it["id"], "message" to "On.")) } }
        fun asked() = s.socket.packets("arm").map { it["keep"].bool to it["to"].fields!!.keys }
        s.flock.enable(ids = listOf("a", "b", "c"))
        assertEquals(listOf(true to setOf("a"), false to setOf("b", "c")), asked())
        // Said by a person it goes to all of them at once.
        s.flock.enable(keep = false, ids = listOf("a", "b"))
        assertEquals(false to setOf("a", "b"), asked().drop(2).single())
    }

    // The key

    @Test fun theKeyStaysWithItsDashboard() = alone {
        val other = SafetyServer { SafetyServer.ok("{}") }
        val home = SafetyServer { if (" /near" in it) SafetyServer.moved("/here") else if (" /here" in it) SafetyServer.ok("{}") else SafetyServer.moved("${other.url}stolen") }
        val api = API(Dashboard(home.url, "secret-key"))
        assertEquals(QuackError.Unexpected(307), failure { api.data("/far", method = "POST", body = """{"password":"secret"}""".encodeToByteArray()) })
        assertTrue(failure { api.transport.lines(api.request("/far")).collect { } } is QuackError)
        assertTrue(failure { api.socket("/ws").receive() } is SocketClosed)
        assertEquals(3, home.requests.size)
        assertEquals(0, other.requests.size)
        // At home a redirect is an ordinary thing.
        assertArrayEquals("{}".encodeToByteArray(), api.data("/near"))
        home.stop(); other.stop()
    }
    /** Only the own network goes without encryption, whatever a kept or changed address says. */
    @Test fun noKeyLeavesWithoutEncryption() = alone {
        val api = API(Dashboard("http://duck.invalid".toHttpUrl(), "secret-key"))
        assertEquals(QuackError.Unreachable, failure { api.data("/api/config") })
        assertTrue("secret-key" !in "${api.dashboard}")
    }
}

/** Against a local dashboard with a simulated duck. */
class SafetyLiveTests {
    /** The dashboard closes a connection after 5 s. Somebody who reads a page for a moment and then taps Save must get through. */
    @Test fun aCommandAfterAPauseArrives() = alone {
        val api = API(localDashboard())
        for (seconds in listOf(4.8, 5.5, 8.0)) {
            api.settings()
            delay((seconds * 1000).toLong())
            api.call("POST", "/api/control/stop", API.Stopped, json("ducks" to emptyList<String>(), "source" to "button", "release" to false))
        }
    }
    @Test fun whatFollowsAStopIsNotUndone() = alone {
        val flock = Flock(API(localDashboard()), this)
        flock.start()
        until("the link is open") { flock.connection == Flock.Connection.open && flock.ducks.firstOrNull()?.live?.online == true }
        val id = flock.ducks[0].id
        fun epoch() = flock.duck(id)?.live?.control?.epoch ?: -1
        repeat(3) {
            flock.nextState()
            val before = epoch()
            val said = flock.halt()
            assertTrue(said, !said.startsWith("Stop unconfirmed"))
            until("the Stop shows") { epoch() > before }
            // A second one over HTTP would have come by then.
            delay(500)
            assertEquals("The dashboard stopped more than once", before + 1, epoch())
            until("the controls can come back") { flock.duck(id)?.canEnable == true }
            flock.enable(ids = listOf(id))
            until("the duck is ready") { flock.duck(id)?.ready == true }
        }
        flock.stop()
    }
}
