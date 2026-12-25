package technology.tiny.quack.kit

import java.io.File
import java.net.ServerSocket
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

/**
 * The real server of this repository as its owner deploys it, for as long as one test runs, for what would disturb the
 * tests that share the dashboard of scripts/kit.sh: phones, friends and settings. It has a simulated duck, an owner made up for the run, an
 * empty home folder (so no account of this computer is found) and no model key. It listens on this computer only.
 */
class OwnDashboard private constructor(val url: HttpUrl, val owner: API, private val server: Process, private val folder: File) {
    fun stop() {
        server.destroy()
        if (!server.waitFor(10, TimeUnit.SECONDS)) server.destroyForcibly().waitFor()
        folder.deleteRecursively()
    }
    /** As the owner shows a code in Settings → Phones. */
    suspend fun newLink(name: String): PairingLink {
        val answer = owner.call("POST", "/api/phones/pairing", JSON, json("name" to name))
        return (ScannedCode(answer["link"].string ?: "") as ScannedCode.Link).link
    }
    /** As a phone scans it. */
    suspend fun pair(name: String): Dashboard = newLink(name).claim()

    companion object {
        /** For as long as `test` runs. Left out when the live tests are. */
        suspend fun open(name: String = "Sky", test: suspend (OwnDashboard) -> Unit) {
            testDashboard()
            val place = start(name)
            try { test(place) } finally { place.stop() }
        }
        fun freePort(): Int = ServerSocket(0).use { it.localPort }
        suspend fun start(name: String): OwnDashboard {
            val url = "http://127.0.0.1:${freePort()}/".toHttpUrl()
            val secret = "${UUID.randomUUID()}${UUID.randomUUID()}"
            val folder = createTempDirectory("quack-own-").toFile()
            // The shell ends the server also when the test run dies.
            val script = """
                .venv/bin/python -m app --port ${url.port} >/dev/null 2>&1 & p=$!
                trap 'kill ${'$'}p 2>/dev/null; wait ${'$'}p; exit' TERM INT
                while kill -0 ${'$'}PPID 2>/dev/null && kill -0 ${'$'}p 2>/dev/null; do sleep 0.3; done
                kill ${'$'}p 2>/dev/null
            """.trimIndent()
            val made = ProcessBuilder("/bin/sh", "-c", script).directory(dashboardCode)
            // Nothing of the owner's own settings or model keys reaches this server.
            made.environment().run {
                clear()
                putAll(mapOf(
                    "HOME" to folder.path, "PATH" to "/usr/bin:/bin", "PYTHONDONTWRITEBYTECODE" to "1", "AWS_EC2_METADATA_DISABLED" to "true", "DUCK_DATA" to folder.path,
                    "DUCK_MODE" to "sim", "DUCK_NAME" to name, "DUCK_ORIGIN" to "http://127.0.0.1:${url.port}", "DUCK_OWNER_TOKEN" to secret,
                ))
            }
            val own = OwnDashboard(url, API(Dashboard(url, secret)), made.start(), folder)
            val limit = Clock.now() + 60
            while (maybe { own.owner.ping() } == null) {
                if (Clock.now() > limit || !own.server.isAlive) { own.stop(); throw AssertionError("The dashboard of this repository did not start") }
                delay(100)
            }
            return own
        }
    }
}
/** One test with a dashboard of its own. Left out when the live tests are. */
fun owning(name: String = "Sky", test: suspend CoroutineScope.(OwnDashboard) -> Unit) {
    testDashboard()
    alone(240.0) {
        val place = OwnDashboard.start(name)
        try { test(place) } finally { place.stop() }
    }
}
