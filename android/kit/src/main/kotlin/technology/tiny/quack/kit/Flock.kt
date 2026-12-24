package technology.tiny.quack.kit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** A sensor view of the one selected duck. The dashboard only sends what somebody watches. */
enum class Sense { map, depth, pad, updates, diagnostics, imu }

/**
 * The live link to a dashboard and everything it says about its ducks. One per dashboard; every screen reads it.
 *
 * Everything it holds changes on the dispatcher of [scope], which is the main thread in the app. Read and call it there;
 * what suspends may be called from anywhere. The scope needs a `SupervisorJob`, and ending it ends the link.
 */
class Flock(val api: API, val scope: CoroutineScope, open: String? = null) {
    enum class Connection { off, connecting, open, lost, signedOut }

    var connection by mutableStateOf(Connection.off); private set
    var about by mutableStateOf<List<About>>(emptyList()); private set
    var live by mutableStateOf<Map<String, Live>>(emptyMap(), referentialEqualityPolicy()); private set
    private var still by mutableStateOf<Map<String, Live>>(emptyMap(), referentialEqualityPolicy())
    var grids by mutableStateOf<Map<String, Grid>>(emptyMap(), referentialEqualityPolicy()); private set
    /** Rises when somebody chats anywhere: time to load newer history. */
    var lastChat by mutableStateOf(0); private set
    /** Names of ducks in a call through their own microphone, and agents working now, in words. Empty when none. */
    var calls by mutableStateOf(""); private set
    var working by mutableStateOf(""); private set
    /** What the agents suggest to ask next. A new connection hears it before the first state, from an older dashboard never. */
    var chips by mutableStateOf(Chips()); private set
    /** This connection's name on the dashboard. Chat, voice and the Thinker need it to move a duck for this phone. */
    var peer by mutableStateOf(""); private set
    /** The duck shown alone, or null for the whole flock. */
    var open by mutableStateOf(open); private set
    /** Ducks left out while the whole flock is shown. */
    var left by mutableStateOf<Set<String>>(emptySet()); private set

    private class Stamp(val epoch: Int, val stamp: Double)
    private class Told(val select: List<String>, val watch: List<String>)

    private var socket: Socket? = null
    private var runner: Job? = null
    /** Ends the pause before the next try to connect. */
    private var nap: CompletableDeferred<Unit>? = null
    private var stamps = mapOf<String, Stamp>()
    private var lastState = Clock.now() - 60
    private var lag = Double.POSITIVE_INFINITY
    private val pending = mutableMapOf<String, CompletableDeferred<String>>()
    private val fresh = mutableSetOf<CompletableDeferred<Unit>>()
    private var serial = 0
    private val views = mutableMapOf<String, Sense>()
    private var told: Told? = null
    /** Called when driving must end at once: the link broke, Stop was pressed or another duck was chosen. */
    val onHalt = mutableMapOf<String, () -> Unit>()
    /** Called with the reason when the dashboard refuses something nobody waits for, such as a drive packet. */
    val onRefused = mutableMapOf<String, (String) -> Unit>()
    /** The last of the packets that nobody waits for. See [post]. */
    private var outbox: Job? = null
    /** The cameras of these ducks. See [VideoFeed.shared]. */
    internal val feeds = mutableMapOf<String, VideoFeed>()

    /** Where everything here happens. */
    internal val home: CoroutineContext get() = scope.coroutineContext[ContinuationInterceptor] ?: EmptyCoroutineContext

    // Ducks

    private val all: Flockmates get() = Flockmates(about, live, open, left)
    /**
     * The same ducks without joints, movement, sensors and map. A view that shows none of these reads this one, or it is
     * built again 15 times a second for nothing.
     */
    val calm: Flockmates get() = Flockmates(about, still, open, left)
    val ducks: List<Duck> get() = all.ducks
    fun duck(id: String): Duck? = all.duck(id)
    /** The one duck shown, when there is one. */
    val focus: Duck? get() = all.focus
    /** The ducks a command goes to. */
    val targets: List<Duck> get() = all.targets

    fun show(id: String?) { letGo(); open = id; tell() }
    fun toggle(id: String) { letGo(); left = if (id in left) left - id else left + id; tell() }
    /** Ask for a sensor while a screen shows it: `watch("map screen", Sense.map)`, and null when it closes. */
    fun watch(place: String, sense: Sense?) { if (sense == null) views.remove(place) else views[place] = sense; tell() }

    // The link

    /** Connects. When it is waiting to try again, for example because the app or the network came back, it tries now. */
    fun start() {
        if (runner != null) { nap?.complete(Unit); return }
        connection = Connection.connecting
        runner = scope.begin({ runner = it }) { run() }
    }
    /** Lets go of the dashboard, for example in the background. With an older dashboard a real duck's motion ends with it, unless it is kept on. */
    fun stop() {
        runner?.cancel(); runner = null
        socket?.close()
        drop(Connection.off)
    }

    private suspend fun run() {
        var pause = 0.4
        while (true) {
            val socket = api.socket("/ws")
            this.socket = socket
            lastState = Clock.now()
            val watchdog = scope.launch {
                // Silence means a dead link, even when the socket still looks open. The demo flock lives in this app, so
                // it is only slow.
                var heard = lastState; var quiet = 0.0; var at = Clock.now()
                while (this@Flock.socket === socket) {
                    delay(350)
                    // Coming back late means that this app was held up, and what came in meanwhile is still to be read.
                    val now = Clock.now(); val awake = minOf(now - at, 0.6); at = now
                    if (heard == lastState) quiet += awake else { heard = lastState; quiet = minOf(now - heard, awake) }
                    val patience = if (connection == Connection.open && !api.dashboard.isDemo) 1.8 else 8.0
                    if (this@Flock.socket === socket && quiet > patience) { socket.close(); break }
                }
            }
            var code = 1006
            try {
                while (true) {
                    val frame = socket.receive() as? SocketFrame.Text ?: continue
                    val packet = withContext(Dispatchers.Default) { Packet.parse(frame.text) } ?: continue
                    if (packet is Packet.State) pause = 0.4
                    take(packet)
                }
            } catch (closed: SocketClosed) { code = closed.code } catch (e: CancellationException) { throw e } catch (_: Exception) {
            } finally { watchdog.cancel(); socket.close() }
            if (this.socket !== socket) return
            if (code == 4401) { drop(Connection.signedOut); runner = null; return }
            drop(Connection.lost)
            val nap = CompletableDeferred<Unit>().also { this.nap = it }
            val hurried = withTimeoutOrNull((pause * 1000).toLong()) { nap.await() } != null
            this.nap = null
            pause = if (hurried) 0.4 else minOf(5.0, pause * 2)
        }
    }
    private fun drop(to: Connection) {
        letGo()
        socket = null; peer = ""; calls = ""; working = ""; told = null; lag = Double.POSITIVE_INFINITY; stamps = emptyMap()
        live = emptyMap(); still = emptyMap(); chips = Chips()
        connection = to
        val waiting = pending.values.toList(); pending.clear()
        waiting.forEach { it.completeExceptionally(QuackError.Unreachable) }
        wake()
        Snapshot.sendApplyNotifications()
    }
    private fun letGo() = onHalt.values.toList().forEach { it() }
    private fun wake() { val all = fresh.toList(); fresh.clear(); all.forEach { it.complete(Unit) } }

    private fun take(packet: Packet) {
        when (packet) {
            is Packet.Flock -> {
                // Everything finds a duck by its id, so the second one with the same id cannot be told apart.
                about = packet.ducks.distinctBy { it.id }
                tell()
            }
            is Packet.Suggested -> chips = packet.chips
            is Packet.Map -> grids = grids + (packet.duck to packet.grid)
            is Packet.State -> {
                lastState = Clock.now()
                peer = packet.peer
                stamps = packet.ducks.mapValues { Stamp(it.value.control.epoch, it.value.control.stamp) }
                // Late messages come in a burst after the app was held up. Only one that arrived about as fast as the
                // fastest says how the duck is now.
                val behind = packet.ducks.values.firstOrNull()?.control?.stamp?.let { Clock.now() - it }
                if (behind != null) lag = minOf(lag, behind)
                lastChat = packet.chat; calls = packet.calls; working = packet.working
                put(packet.ducks)
                connection = Connection.open
                tell()
                // Last: on the main thread whoever waits goes on at once, and would still read the state before this one.
                if (behind == null || behind - lag < 0.3) wake()
            }
            is Packet.Answer -> {
                val job = pending.remove(packet.id)
                if (job == null) { if (!packet.ok && packet.id.isEmpty()) onRefused.values.toList().forEach { it(packet.message) } }
                else if (packet.ok) job.complete(packet.message) else job.completeExceptionally(QuackError.Refused(packet.message))
            }
        }
        // Without a screen, as in a service, nobody else tells the watchers of these values that they changed.
        Snapshot.sendApplyNotifications()
    }
    private fun put(ducks: Map<String, Live>) {
        // These two change with every message; leaving them out spares idle screens a redraw.
        val now = ducks.mapValues { (_, one) -> one.copy(t = 0.0, control = one.control.copy(stamp = 0.0)) }
        if (now == live) return
        live = now
        val calm = now.mapValues { it.value.calmed }
        if (calm != still) still = calm
    }
    private fun tell() {
        val socket = socket ?: return
        if (connection != Connection.open) return
        val now = Told(calm.targets.map { it.id }, views.values.map { it.name }.distinct().sorted())
        val old = told
        if (old?.select == now.select && old.watch == now.watch) return
        told = now
        post(socket, listOfNotNull(
            json("select" to now.select).line.takeIf { old?.select != now.select },
            json("watch" to now.watch).line.takeIf { old?.watch != now.watch },
        ))
    }
    /**
     * Packets that nobody waits for leave one after another, because sending gives way to others: a drive packet must
     * never overtake its release, nor "watch nothing" the map that a screen asked for after it.
     */
    private fun post(socket: Socket, lines: List<String>) {
        val before = outbox
        outbox = scope.launch {
            before?.join()
            try { for (line in lines) socket.send(SocketFrame.Text(line)) } catch (e: CancellationException) { throw e } catch (_: Exception) {}
        }
    }

    // Commands

    internal val isStale: Boolean get() = socket == null || connection != Connection.open || Clock.now() - lastState > 1

    /** Waits for the next state that is current, at most `within` seconds. */
    suspend fun nextState(within: Double = 2.0) = withContext(home) {
        val next = CompletableDeferred<Unit>()
        fresh += next
        try { withTimeoutOrNull((within * 1000).toLong()) { next.await() } } finally { fresh -= next }
        Unit
    }

    /**
     * Sends a command to the chosen ducks and returns the dashboard's answer in words.
     *
     *     flock.send("express", mapOf("name" to "curious"), to = Duck::free)
     *
     * Actions and their parameters are in ios/docs/API.md. `ids` overrides which ducks are meant.
     */
    suspend fun send(action: String, params: Map<String, Any?> = emptyMap(), ids: List<String>? = null, to: (Duck) -> Boolean = Duck::ready): String = withContext(home) {
        // Stop needs no current state, so it never waits for one.
        val now = action == "stop"
        if (!now && isStale && socket != null) nextState()
        val socket = socket
        if (socket == null || !now && isStale) throw QuackError.Unreachable
        val meant = (if (ids != null) ducks.filter { it.id in ids } else targets).filter(to)
        if (meant.isEmpty()) throw QuackError.Refused(whyNot ?: "No duck is ready for that.")
        serial += 1
        val id = serial.toString()
        val line = packet(action, params, meant, id)
        val answer = CompletableDeferred<String>().also { pending[id] = it }
        val sender = scope.launch {
            try { socket.send(SocketFrame.Text(line)) } catch (e: CancellationException) { throw e } catch (_: Exception) { answer.completeExceptionally(QuackError.Unreachable) }
            delay(4000)
            answer.completeExceptionally(QuackError.Refused("The duck did not confirm that."))
        }
        try { answer.await() } finally { pending.remove(id); sender.cancel() }
    }
    /**
     * Sends without waiting for an answer and without queueing: driving, where late is worse than never.
     * Returns false when it could not be sent.
     */
    internal fun fire(action: String, params: Map<String, Any?> = emptyMap(), to: (Duck) -> Boolean = { true }): Boolean {
        val everyone = action == "release"
        val socket = socket ?: return false
        if (!everyone && isStale) return false
        val meant = if (everyone) ducks else targets.filter(to)
        if (meant.isEmpty()) return false
        post(socket, listOf(packet(action, params, meant, "")))
        return true
    }
    private fun packet(action: String, params: Map<String, Any?>, meant: List<Duck>, id: String): String {
        val to = meant.associate { duck -> duck.id to (stamps[duck.id]?.let { listOf(it.epoch, it.stamp) } ?: listOf(duck.live.control.epoch, 0)) }
        return JSON.of(params + mapOf("action" to action, "id" to id, "to" to to)).line
    }
    /** Why the chosen ducks cannot act, in the dashboard's words. */
    val whyNot: String?
        get() {
            if (connection != Connection.open) return QuackError.Unreachable.words
            val targets = calm.targets
            for (duck in targets) {
                if (duck.ready) continue
                val c = duck.live.control
                if (!duck.live.online) return duck.live.error.ifEmpty { "${duck.name} is offline." }
                if (!c.blocked.isNullOrEmpty()) return c.blocked
                if (c.effect != null || c.combo != null) return "${duck.name} is still busy: ${duck.performing}."
                if (c.busy) return if (c.guest) "${c.holder ?: "A friend"} has the controls." else "Another screen has the controls."
                if (!c.armed) return "Switch motion on first."
            }
            return if (targets.isEmpty()) "Choose a duck first." else null
        }

    /** Stops ducks now, over whichever way works. An empty list stops all of them. */
    suspend fun halt(ids: List<String> = emptyList(), release: Boolean = false): String = try { brake(ids, release) } catch (e: CancellationException) { throw e } catch (e: Exception) {
        if (e.words.startsWith("Stop unconfirmed")) e.words else "Stop unconfirmed. ${e.words}"
    }
    /**
     * Stops over the open link and over HTTP. The second way follows as soon as the first fails, or stays silent for a
     * moment. Not both at once: the dashboard would stop twice, and the later one would undo what a person did in between.
     */
    internal suspend fun brake(ids: List<String>, release: Boolean = false): String {
        if (!scope.isActive) return api.stop(ids, release).message
        return withContext(home) {
            letGo()
            val answers = Channel<Result<String>>(Channel.UNLIMITED)
            // A link that has been silent may be dead, so then nothing waits.
            val second = CompletableDeferred<Unit>()
            if (isStale && !release) second.complete(Unit) else scope.launch { delay(300); second.complete(Unit) }
            // They belong to the flock and not to whoever asked: a screen that closes must not take its Stop with it.
            fun way(waits: Boolean, stop: suspend () -> String) = scope.launch {
                val answer = try { if (waits) second.await(); Result.success(stop()) } catch (e: Exception) { Result.failure(if (e is CancellationException) QuackError.Unreachable else e) }
                answers.trySend(answer)
            }
            // Only HTTP can also switch motion off, so it goes first then.
            val ways = listOf(
                way(waits = release) { send("stop", ids = ids.ifEmpty { ducks.map { it.id } }) { true } },
                way(waits = !release) { api.stop(ids, release).message },
            )
            var why: Throwable = QuackError.Unreachable
            repeat(ways.size) {
                val answer = answers.receive()
                second.complete(Unit)
                answer.onSuccess { said -> ways.forEach { it.cancel() }; return@withContext said }
                // The one that comes second may hear "already pending" at once, so the last answer tells most.
                answer.onFailure { if (it != QuackError.Unreachable) why = it }
            }
            throw why
        }
    }
    /**
     * Switches motion on, for everybody and until somebody switches it off. Only an older dashboard asks for `keep`: there
     * motion would else end with this connection.
     */
    suspend fun enable(keep: Boolean? = null, ids: List<String>? = null): String = withContext(home) {
        val meant = if (ids != null) ducks.filter { it.id in ids } else targets
        suspend fun arm(ids: List<String>, keep: Boolean) = send("arm", mapOf("keep" to keep), ids, Duck::canEnable)
        val (kept, others) = meant.filter { it.canEnable }.partition { it.live.control.keep }
        val answer = if (keep == null && kept.isNotEmpty() && others.isNotEmpty()) {
            // Every duck stays as it was: one that is kept on must not switch that on for the others.
            arm(kept.map { it.id }, true) + " " + arm(others.map { it.id }, false)
        } else arm(meant.map { it.id }, keep ?: kept.isNotEmpty())
        // The next command needs the new epoch.
        nextState()
        answer
    }
}

/**
 * Starts a job that is known before it begins. On the main thread a new coroutine runs at once, and it may already end
 * what it belongs to.
 */
internal fun CoroutineScope.begin(keep: (Job) -> Unit, block: suspend CoroutineScope.() -> Unit): Job =
    launch(start = CoroutineStart.LAZY, block = block).also { keep(it); it.start() }

/** A message of `/ws`. */
sealed interface Packet {
    data class Flock(val ducks: List<About>) : Packet
    data class Map(val duck: String, val grid: Grid) : Packet
    data class Suggested(val chips: Chips) : Packet
    data class State(val peer: String, val chat: Int, val calls: String, val working: String, val ducks: kotlin.collections.Map<String, Live>) : Packet
    data class Answer(val id: String, val ok: Boolean, val message: String) : Packet

    companion object {
        /** Takes its time with a map: call it away from the main thread. */
        fun parse(text: String): Packet? {
            val j = JSON.parse(text) ?: return null
            return when (val type = j["type"].string) {
                "flock" -> j["ducks"].list(About)?.let(::Flock)
                "grid" -> j["grid"].read(Grid)?.let { Map(j["duck"].string ?: "", it) }
                "chips" -> Suggested(Chips.read(j))
                "state" -> State(j["peer"].string ?: "", j["chat"].int ?: 0, j["calls"].string ?: "", j["working"].string ?: "", j["ducks"].dictionary(Live) ?: return null)
                "ack", "error" -> Answer(j["id"].string ?: "", type == "ack", j["message"].string ?: "")
                else -> null
            }
        }
    }
}
