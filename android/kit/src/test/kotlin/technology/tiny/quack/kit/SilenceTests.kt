package technology.tiny.quack.kit

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the link counts as dead: after silence of the dashboard, not while this app itself was too busy to listen. */
class SilenceTests {
    private class Line {
        val sockets = CopyOnWriteArrayList<ScriptedSocket>()
        private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        private val scope = CoroutineScope(SupervisorJob() + main)
        private val flock = Flock(scriptedAPI { sockets += it }.first, scope)
        @Volatile var talks = true
        private val dashboard = thread(isDaemon = true) {
            while (!Thread.interrupted()) {
                if (talks) sockets.lastOrNull()?.say(json("type" to "state", "peer" to "p", "ducks" to emptyMap<String, Any>()))
                try { Thread.sleep(50) } catch (_: InterruptedException) { break }
            }
        }
        suspend fun <T> main(job: Flock.() -> T): T = withContext(main) { flock.job() }
        suspend fun opens() {
            repeat(100) { if (main { connection } == Flock.Connection.open) return; delay(50) }
            throw AssertionError("It never connected")
        }
        fun end() { dashboard.interrupt(); scope.cancel(); main.close() }
    }

    private fun line(job: suspend Line.() -> Unit) = runBlocking {
        val line = Line()
        try { line.main { start() }; line.opens(); line.job() } finally { line.end() }
    }

    @Test fun aBusyAppIsNoSilence() = line {
        main { Thread.sleep(3000) }
        delay(600)
        assertEquals("the first link still stands", 1, sockets.size)
        assertEquals(Flock.Connection.open, main { connection })
    }

    @Test fun silenceEndsTheLink() = line {
        talks = false
        delay(1200)
        assertEquals("it waits a moment", 1, sockets.size)
        delay(2300)
        assertTrue("it tried again", sockets.size > 1)
    }
}
