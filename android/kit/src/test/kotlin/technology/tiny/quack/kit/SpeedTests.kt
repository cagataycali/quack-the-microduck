package technology.tiny.quack.kit

import androidx.compose.runtime.snapshots.SnapshotStateObserver
import kotlin.time.measureTime
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the app may do 15 times a second, and what it may not. */
class SpeedTests {
    /** Three ducks that walk: every message has other joints, another place, another current and another age. */
    private fun state(n: Int, mood: String = "walk", ducks: Int = 3): String {
        val x = n * 0.01
        val joints = List(15) { x + it * 0.1 }
        val duck = json(
            "online" to true, "policy" to mood, "joints" to joints, "targets" to joints, "velocities" to joints, "currents_ma" to joints, "head" to listOf(0.1, 0.2, x, 0),
            "sim_pose" to listOf(x, 0, x), "sim_body" to listOf(0.1, 1, 0, 0, x), "t" to x, "loop" to mapOf("hz" to 50 + x, "missed" to 0),
            "move" to mapOf("applied" to listOf(x, 0, 0), "requested" to listOf(0.2, 0, 0), "limited_by" to emptyList<String>()),
            "safety" to mapOf("fallen" to false, "picked_up" to false, "limp" to false, "gravity" to listOf(x, 0, -1)),
            "health" to mapOf(
                "healthy" to true, "cpu_temp_c" to 50 + x, "motors" to mapOf("max_c" to 40 + x, "hottest" to "left knee"),
                "battery" to mapOf("percent" to 86 + x / 100, "volts" to 7.9 - x / 100),
            ),
            "readiness" to mapOf("homed" to true, "enabled" to true), "seat" to false, "camera" to true, "recording" to x,
            "control" to mapOf("epoch" to 1, "stamp" to x, "armed" to true, "blocked" to ""),
        )
        return json("type" to "state", "peer" to "me", "chat" to 0, "calls" to "", "working" to "", "ducks" to (0 until ducks).associate { "duck$it" to duck }).line
    }
    private fun flock(vararg ids: String) =
        json("type" to "flock", "ducks" to ids.map { mapOf("id" to it, "name" to it.titled, "color" to "cream", "mode" to "sim") }).line

    private suspend fun CoroutineScope.link(about: String, first: String, open: String? = null): Pair<Flock, ScriptedSocket> {
        val (api, line) = scriptedAPI { it.say(about); it.say(first) }
        val flock = Flock(api, this, open)
        flock.start()
        until("the link is open") { flock.connection == Flock.Connection.open && flock.about.isNotEmpty() }
        return flock to line.sockets.first()
    }

    /** Counts how often a view that reads `what` would be built again. */
    private class Built(private val what: () -> Unit) {
        var times = 0; private set
        private val observer = SnapshotStateObserver { it() }
        // Always the same function: the observer would count for each new one as well.
        private val changed: (Built) -> Unit = { times += 1; read() }
        init { observer.start(); read() }
        private fun read() { observer.observeReads(this, changed, what) }
        fun stop() { observer.stop(); observer.clear() }
    }

    @Test fun calmReadersAreLeftAlone() = alone {
        val (flock, socket) = link(flock("duck0", "duck1", "duck2"), state(0))
        val live = Built { flock.targets.map { it.mood.text } }
        val calm = Built { flock.calm.targets.map { it.mood.text }; flock.calm.duck("duck1")?.battery; flock.calm.focus?.name; flock.whyNot }
        suspend fun send(n: Int, mood: String = "walk") {
            socket.say(state(n, mood))
            until("message $n is there") { flock.duck("duck2")?.simPose?.first() == n * 0.01 }
        }
        for (n in 1..20) send(n)
        assertTrue("${live.times} and ${calm.times}", live.times >= 15 && calm.times == 0)
        // What it does and how it is still arrives at once, also there.
        send(21, "sit")
        assertEquals(1, calm.times)
        assertEquals(flock.targets.map { it.mood.text }, flock.calm.targets.map { it.mood.text })
        assertEquals(listOf(true, true, true), flock.calm.targets.map { it.ready })
        assertEquals(flock.targets.map { it.battery }, flock.calm.targets.map { it.battery })
        live.stop(); calm.stop(); flock.stop()
    }

    @Test fun aDuckThatIsNamedTwiceOrLeaves() = alone {
        val (flock, socket) = link(flock("duck0", "duck1", "duck1"), state(0, ducks = 2), open = "duck1")
        assertTrue(flock.about.map { it.id } == listOf("duck0", "duck1") && flock.focus?.id == "duck1")
        flock.fire("drive", mapOf("x" to 1))
        // Its screen is open while it goes away.
        socket.say(flock("duck0")); socket.say(state(1, ducks = 1))
        until("it left") { flock.live.size == 1 }
        assertTrue(flock.duck("duck1") == null && flock.calm.duck("duck1") == null && flock.calm.ducks.size == 1 && flock.focus?.id == "duck0")
        flock.stop()
    }

    /** Prints what one message costs. It asserts only that nothing is lost; a time would fail on a busy computer. */
    @Test fun costOfAMessage() {
        val text = state(3)
        var parsed: Packet? = null
        repeat(300) { parsed = Packet.parse(text) }
        val decode = measureTime { repeat(100) { parsed = Packet.parse(text) } }
        val ducks = (parsed as Packet.State).ducks
        val calm = measureTime { repeat(100) { for (one in ducks.values) one.calmed == one } }
        println("SPEED ${text.length} characters, decode ${decode / 100}, calm copy and comparison ${calm / 100}")
        assertEquals(3, ducks.size)
    }
}
