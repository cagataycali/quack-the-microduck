package technology.tiny.quack.kit

import java.util.Locale
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.math.max
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** States that are hard to reach by hand, for screenshots and tests. They are about the real duck unless they say otherwise. */
@Suppress("EnumEntryName")
internal enum class DemoScene {
    /** Its motion is switched on. */
    armed,
    offline, fallen, held, asleep, low, sitting,
    /** It plays with the ball, or walks around by itself. `driving` is about the simulated ducks. */
    playing, wandering, driving,
    /** Nothing has been said yet, no agent is on. */
    fresh,
}

/**
 * The pretend dashboard: three ducks, the rooms they live in and everything their dashboard would remember.
 * It moves fifteen times a second while somebody is connected, and not at all otherwise.
 *
 * Everything in it, and in the files that extend it, happens in [place], one thing at a time.
 */
internal class DemoWorld(
    val seed: Long,
    val scenes: Set<DemoScene> = emptySet(),
    val clock: DemoClock = DemoClock.Phone,
    /** Its clock does not wait: every step follows at once. */
    val rushed: Boolean = false,
) {
    val place = clock.line()
    val scope = CoroutineScope(SupervisorJob() + place)

    val content = DemoContent
    val store = DemoStore(clock)
    val random = DemoRandom(seed)
    var ducks = listOf<DemoDuck>()
    val peers = mutableMapOf<String, DemoPeer>()
    /** Who a simulated duck is when it does something by itself. */
    val itself = DemoPeer("itself", null)
    var preferences = DemoPreferences()
    val agents = DemoAgents()
    /** What the agents suggest, by duck and under "" for the whole flock. */
    var chips = mapOf<String, DemoOffer>()
    val takes = DemoTakes()
    val firmware = mutableMapOf<String, DemoFirmware>()
    var friends = listOf<Friend>()
    var runs = listOf<DemoRun>()
    val captures = mutableMapOf<String, DemoCapture>()
    var runSettings = DemoRunSettings()
    /** The agent's turn that asks for something right now, so that its runs say who it was. */
    var asking: DemoTurn? = null
        private set
    /** Runs from before this demo began: see DemoPast.kt. */
    var past: Deferred<DemoPast>? = null
    var remembered = false
    /** In a world that only acts out the past, somebody presses Stop then. */
    var stopAt = Double.POSITIVE_INFINITY

    /** The demo's clock follows the phone's in fixed steps, so every run of the app goes the same way. */
    var now = clock.uptime
        private set
    val began = now
    var nextStroke = now + 70
    var beats = 0
        private set
    private var lines = 0
    /** The time that commands are stamped with. */
    val real: Double get() = if (rushed) now else clock.uptime
    private var loop: Job? = null
    private var waiting = mutableListOf<Continuation<Unit>>()

    private var furnished = false
    /** Nothing is made before somebody asks: most people never open the demo. */
    fun open() { if (!furnished) { furnished = true; furnish() } }

    // Time

    val isRunning: Boolean get() = loop != null
    private fun start() {
        if (loop != null || rushed) return
        now = max(now, clock.uptime)
        loop = scope.launch {
            while (lines > 0) {
                // After the app was held up it goes on from here instead of racing through what it missed.
                if (clock.uptime - now > 1) now = clock.uptime - BEAT
                // Just after its installation an app can be too slow to catch up at all, and the camera and the map wait for this.
                repeat(3) { if (now + BEAT <= clock.uptime) beat() }
                clock.sleep(max(0.004, now + BEAT - clock.uptime))
            }
            loop = null
            // Nobody is left to see how a run goes on, and its clock stands still from here.
            for (d in ducks) endRun(d, "idle")
            wake()
        }
    }
    private fun beat() {
        now += BEAT
        beats += 1
        for (d in ducks) { d.tick(now, now - began, BEAT); supervise(d) }
        if (beats % 5 == 0) lookAround()
        if (now >= stopAt) { stopAt = Double.POSITIVE_INFINITY; for (d in ducks) stop(d, "operator") }
        recordAll()
        live()
        report()
        wake()
    }
    private fun wake() { val all = waiting; waiting = mutableListOf(); for (one in all) one.resume(Unit) }
    /**
     * Waits for the next step of the world. False when it has stopped because nobody is connected. Being cancelled does
     * not end the wait, so that whoever makes a duck do something can still bring that to its end.
     */
    suspend fun nextBeat(): Boolean {
        if (rushed) { beat(); return true }
        if (loop == null) return false
        suspendCoroutine { waiting += it }
        return loop != null
    }

    // Connections

    suspend fun serve(line: DemoLine, request: DemoRequest) {
        if (!line.isOpen) return
        open()
        lines += 1
        start()
        try {
            when (request.whole) {
                "/ws" -> control(line)
                "/ws/video" -> video(line, request.query["duck"] ?: "")
                "/ws/voice" -> voice(line)
                "/ws/thinker" -> thinker(line)
                else -> line.end(4404)
            }
        } finally {
            line.end(1000)
            lines -= 1
        }
    }
    private suspend fun control(line: DemoLine) {
        // In order of arrival, so the newest screen is the one that gets kept controls back.
        val peer = DemoPeer(String.format(Locale.ROOT, "%06d-", beats) + random.key(), line)
        peers[peer.id] = peer
        dress()
        report(peer)
        while (true) hear((line.inbox.next() as? SocketFrame.Text ?: break).text, peer)
        leave(peer)
    }
    private fun hear(text: String, peer: DemoPeer) {
        val line = peer.line ?: return
        val packet = JSON.parse(text) ?: JSON.Null
        packet["select"].array?.let { wanted -> peer.selected = ducks.map { it.id }.filter { JSON.Text(it) in wanted }; return }
        packet["watch"].array?.let { wanted -> peer.views = wanted.mapNotNull { it.string }.filter { it in SENSORS }; return }
        val to = packet["to"].fields
        val id = packet["id"].string
        val command = DemoCommand.read(packet)
        if (to == null || id == null || command == null) return line.tell(json("type" to "error", "message" to "Invalid command"))
        val results = ducks.filter { it.id in to }.map { d ->
            try {
                Outcome(d.id, d.name, true, perform(d, peer, command.copy(epoch = to[d.id]?.get(0)?.int ?: -1, stamp = to[d.id]?.get(1)?.double ?: 0.0)))
            } catch (no: DemoRefused) { Outcome(d.id, d.name, false, no.text) }
        }
        if (results.isEmpty()) return line.tell(json("type" to "error", "id" to id, "message" to "That duck is not on this dashboard"))
        if (command.action == "stop") report()
        val good = results.all { it.ok }
        if (!good || id.isNotEmpty()) line.tell(json("type" to if (good) "ack" else "error", "id" to id, "message" to summary(results), "results" to json(results)))
    }

    /** Everybody hears of a change before its answer arrives, so the next state after Stop is a stopped one. */
    fun report() { for (peer in peers.values) report(peer) }
    private fun report(peer: DemoPeer) {
        val line = peer.line?.takeIf { it.isOpen } ?: return
        val flock = JSON.of(ducks.map(::aboutJSON))
        if (flock != peer.shownFlock) { peer.shownFlock = flock; line.tell(json("type" to "flock", "ducks" to flock)) }
        val chips = chipsJSON()
        if (chips != peer.shownChips) { peer.shownChips = chips; line.tell(chips) }
        val alone = peer.selected.size == 1
        val shown = if (alone && "map" in peer.views) duck(peer.selected[0]) else null
        if (shown != null && peer.shownMap != "${shown.id} ${shown.map.version}") {
            peer.shownMap = "${shown.id} ${shown.map.version}"
            line.tell(json("type" to "grid", "duck" to shown.id, "grid" to shown.map.json(Pose(shown.x, shown.y, shown.yaw))))
        }
        line.tellState(
            json(
                "type" to "state", "peer" to peer.id, "chat" to store.lastChat, "mind" to 0, "calls" to calls, "working" to working,
                "ducks" to ducks.associate { it.id to liveJSON(it, peer, alone && it.id in peer.selected) },
            ),
        )
    }

    fun duck(id: String): DemoDuck? = ducks.firstOrNull { it.id == id }
    fun need(id: String): DemoDuck = (if (id.isEmpty()) ducks.firstOrNull() else duck(id)) ?: throw DemoRefused("That duck is not on this dashboard")
    /** What `work` asks for belongs to this turn of an agent. */
    inline fun <T> asked(turn: DemoTurn?, work: () -> T): T { asking = turn; try { return work() } finally { asking = null } }

    companion object {
        const val BEAT = 1.0 / 15
        val SENSORS = setOf("map", "depth", "pad", "updates", "diagnostics", "imu")

        fun json(results: List<Outcome>): JSON = JSON.of(results.map { json("id" to it.id, "name" to it.name, "ok" to it.ok, "text" to it.text) })
        /** One sentence about several ducks: those with the same answer together. */
        fun summary(results: List<Outcome>): String = results.singleOrNull()?.text
            ?: results.groupBy({ it.text }, { it.name }).entries.joinToString(" ") { (text, who) -> "${who.joinToString()}: ${text.removeSuffix(".")}." }
    }
}
