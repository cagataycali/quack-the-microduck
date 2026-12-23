package technology.tiny.quack.kit

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingTests {
    private val good = "quack://pair?url=https%3A%2F%2Fduck.example.com&code=abc_-123"
    private val link = PairingLink(good)!!

    @Test fun readsTheDashboardsCode() {
        val read = (ScannedCode(good) as ScannedCode.Link).link
        assertTrue(read.host == "duck.example.com" && read.code == "abc_-123" && read.place == "duck.example.com")
        assertEquals(ScannedCode.Link(read), ScannedCode("  Here it is:\n$good\n"))
        assertNull(ScannedCode(good).advice)
        assertEquals("127.0.0.1:8112", PairingLink("quack://pair?url=http%3A%2F%2F127.0.0.1%3A8112&code=a")?.place)
    }
    @Test fun explainsOtherCodes() {
        val all = listOf(
            "https://duck.example.com/" to ScannedCode.Page("duck.example.com"), "duck.example.com" to ScannedCode.Page("duck.example.com"),
            "quack://pair?url=http%3A%2F%2Fduck.example.com&code=abc" to ScannedCode.Open("duck.example.com"),
            "quack://pair?url=https%3A%2F%2Fduck.example.com" to ScannedCode.Cut, "quack://pair" to ScannedCode.Cut, "quack://open/map" to ScannedCode.Cut,
            "WIFI:S:home;T:WPA;P:secret;;" to ScannedCode.Other, "hello there" to ScannedCode.Other, "" to ScannedCode.Other, "3.5 kg" to ScannedCode.Other,
        )
        for ((text, kind) in all) {
            assertEquals(text, kind, ScannedCode(text))
            assertTrue(text, !kind.advice.isNullOrEmpty())
        }
    }

    private class Fixed(val status: Int, val body: String) : Transport {
        override suspend fun data(request: URLRequest): HTTPAnswer {
            assertTrue(request.url.encodedPath == "/api/phones/claim" && request.method == "POST")
            if (status == 0) throw QuackError.Unreachable
            return HTTPAnswer(body.encodeToByteArray(), status)
        }
        override fun lines(request: URLRequest): Flow<String> = emptyFlow()
        override fun socket(request: URLRequest): Socket = throw AssertionError("No socket is needed")
    }
    @Test fun claims() = alone {
        val got = link.claim(Fixed(200, """{"token":"t","id":"1","name":"Pocket","dashboard":"Pond","url":"https://duck.example.com"}"""))
        assertTrue(got.name == "Pocket" && got.dashboard == "Pond" && got.url == link.url && got.token == "t")
    }
    @Test fun saysWhatWentWrong() = alone {
        val host = "duck.example.com"
        val all = listOf(
            Triple(404, """{"detail":"This pairing code was already used or has run out. Show a new one in Settings."}""", PairingProblem.Used),
            Triple(404, """{"detail":"Not Found"}""", PairingProblem.NotQuack(host)), Triple(404, "<html>", PairingProblem.NotQuack(host)),
            Triple(200, "<html>Welcome</html>", PairingProblem.NotQuack(host)), Triple(200, """{"token":""}""", PairingProblem.NotQuack(host)),
            Triple(429, """{"detail":"Too many attempts"}""", PairingProblem.TooMany), Triple(502, "", PairingProblem.Down(host)),
            Triple(530, "error code: 1033", PairingProblem.Down(host)), Triple(0, "", PairingProblem.Unreachable(host)),
        )
        for ((status, body, problem) in all) {
            assertEquals("$status $body", problem, failure { link.claim(Fixed(status, body)) })
            assertTrue(problem.title.isNotEmpty() && problem.words == problem.advice && problem.advice.isNotEmpty())
        }
    }
    @Test fun aUsedCodeNeedsANewScan() {
        assertFalse(PairingProblem.Used.canRetry)
        assertTrue(PairingProblem.Unreachable("a").canRetry && PairingProblem.LocalNetwork("a").canRetry)
    }
    @Test fun ownNetworkGetsItsOwnAdvice() {
        assertTrue("same network" in PairingProblem.Unreachable("10.0.0.5:8098").advice)
        assertFalse("same network" in PairingProblem.Unreachable("duck.example.com").advice)
    }
    @Test fun aClosedPortIsSilent() = alone {
        val near = PairingLink("quack://pair?url=http%3A%2F%2F127.0.0.1%3A9&code=a")!!
        assertEquals(PairingPath.silent, near.path(within = 1.0))
        // The phone knows why, where a connection only stays silent.
        fun phone(online: Boolean, local: Boolean) = object : PhoneNetwork { override val isOnline = online; override val mayReachLocal = local }
        try {
            PhoneNetwork.phone = phone(online = true, local = false)
            assertEquals(PairingPath.denied, near.path(within = 1.0))
            PhoneNetwork.phone = phone(online = false, local = true)
            assertEquals(PairingPath.offline, near.path(within = 1.0))
        } finally { PhoneNetwork.phone = null }
    }
}

/** Pairing against the real server code. Keys never go into an assertion that prints them. */
class PairingLiveTests {
    /** One server for all of it, because starting one takes longer than the tests. */
    @Test fun pairing() = owning("Pond") { place ->
        fun guess(code: String) = PairingLink(place.url, code)
        // The code as the dashboard shows it, read as the camera hands it over.
        val link = place.newLink("Pocket")
        assertTrue(link.place == "127.0.0.1:${place.url.port}" && link.isLocal)
        assertEquals(PairingPath.ready, link.path(within = 2.0))
        val phone = link.claim()
        assertTrue("it has a key of its own", phone.token.length >= 32 && phone.token != place.owner.dashboard.token)
        assertTrue(phone.name == "Pocket" && phone.dashboard == "Pond" && phone.url == link.url && phone.id.isNotEmpty())

        // One use only.
        assertEquals(PairingProblem.Used, failure { link.claim() })
        assertEquals(PairingProblem.Used, failure { guess("never-given").claim() })

        // The key opens HTTP and the live link, and moves the duck.
        val api = API(phone)
        assertEquals("Pond", api.settings().name)
        val flock = Flock(api, this)
        flock.start()
        until("the link is open", 20.0) { flock.connection == Flock.Connection.open && flock.about.isNotEmpty() }
        val duck = flock.about[0].id
        Remote.takeControls(duck, flock)
        assertTrue("20" in flock.send("head", mapOf("yaw" to 20, "pitch" to 0, "roll" to 0, "neck" to 0), ids = listOf(duck)))

        // It is not the owner's: phones are the owner's business.
        assertTrue(failure { api.data("/api/phones") } is QuackError)
        val known = place.owner.get("/api/phones", JSON).array!!
        assertEquals(listOf("Pocket" to phone.id), known.map { it["name"].string to it["id"].string })

        // Removed on the dashboard: the open link ends and the app says it is no longer paired.
        place.owner.data("/api/phones/" + phone.id, method = "DELETE")
        until("the phone is signed out", now = { flock.connection }) { flock.connection == Flock.Connection.signedOut }
        assertEquals(QuackError.SignedOut, failure { api.settings() })
        // So does a link that is opened only now.
        val late = Flock(api, this)
        late.start()
        until("the new link is refused", now = { late.connection }) { late.connection == Flock.Connection.signedOut }

        // Pairing again gives a new key.
        val again = API.pair(place.newLink("Pocket"))
        assertTrue("it is a new key", again.token != phone.token && again.id != phone.id)
        assertEquals("Pond", API(again).settings().name)

        // Too many tries are refused.
        var last: Throwable = PairingProblem.Used
        var tries = 0
        while (last == PairingProblem.Used && tries < 100) { tries += 1; last = failure { guess("guess").claim() } }
        assertTrue("$last after $tries", last == PairingProblem.TooMany && tries > 3)
        // Even a good code waits then, and is not used up by it.
        val good = place.newLink("Late")
        assertEquals(PairingProblem.TooMany, failure { good.claim() })

        // A stopped dashboard is unreachable.
        place.stop()
        assertEquals(PairingProblem.Unreachable(good.place), failure { good.claim() })
        assertEquals(PairingPath.silent, good.path(within = 1.0))
    }
}
