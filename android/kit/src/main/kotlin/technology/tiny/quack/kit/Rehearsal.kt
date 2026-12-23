package technology.tiny.quack.kit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay

/** A move played once by the dashboard's physics simulator: did it stay up, and every moment of it. */
data class Practice(
    val name: String,
    /** How long the move itself takes. The replay also shows two seconds of standing afterwards. */
    val seconds: Double,
    val ok: Boolean,
    /** Metres walked, and metres its feet left the floor. */
    val travel: Double,
    val height: Double,
    /** The dashboard's own words. */
    val text: String,
    val hz: Double,
    /** x, y and height against the start, the trunk's quaternion w x y z, then 15 joints. */
    val frames: List<List<Double>>,
) {
    val length: Double get() = maxOf(0, frames.size - 1) / hz
    /** The simulated duck at a moment of the rehearsal, for the 3D twin. */
    fun duck(at: Double, color: Shell = Shell.cream): Duck? {
        if (frames.isEmpty()) return null
        val f = frames[near(at * hz).coerceIn(frames.indices)]
        val live = Live(online = true, simPose = listOf(f[0], f[1], 0.0), simBody = f.subList(2, 7), joints = f.subList(7, f.size), control = Control())
        return Duck(About("rehearsal", "Simulated duck", color, Mode.sim), live)
    }
    val facts: List<String> get() = MoveFacts.effect(travel, height)

    companion object : Reads<Practice> {
        private const val width = 22
        override fun read(json: JSON): Practice? = Practice(
            json["name"].string ?: "", json["seconds"].double ?: 0.0, json["ok"].bool ?: return null, json["travel"].double ?: 0.0, json["height"].double ?: 0.0,
            json["text"].string ?: "", maxOf(1.0, json["hz"].double ?: 50.0), json["frames"].array.orEmpty().mapNotNull { it.doubles }.filter { it.size == width },
        )
    }
}

/** What a move does, in few words. */
object MoveFacts {
    /** The dot stays with what comes before it, so no line begins with one. A number stays with its unit too. */
    const val dot = "\u00A0· "
    fun length(seconds: Double): String = String.format(Locale.ROOT, "%.1f\u00A0s", seconds)
    private fun distance(metres: Double) = if (metres < 1) "${near(metres * 100)}\u00A0cm" else String.format(Locale.ROOT, "%.1f\u00A0m", metres)
    /** Small values are noise of the simulator, not a walk or a jump. The dashboard draws the line at the same place. */
    fun effect(travel: Double, height: Double): List<String> =
        listOfNotNull(if (travel >= 0.05) "moves ${distance(travel)}" else null, if (height >= 0.01) "${distance(height)} off the floor" else null)
}
/** "2.8 s · moves 35 cm" */
val Move.facts: String get() = (listOf(MoveFacts.length(seconds)) + MoveFacts.effect(travel, height)).joinToString(MoveFacts.dot)

/** Rehearses a move and returns the whole replay. */
suspend fun API.practise(lesson: API.Lesson): Practice = call("POST", "/api/moves/rehearse", Practice, lesson, mapOf("frames" to "true"), timeout = 150.0)
/** A real duck fetches the move itself and restarts its walking software, so this may take minutes. */
suspend fun API.teach(lesson: API.Lesson): API.Learned = call("POST", "/api/moves", API.Learned, lesson, timeout = 300.0)

/** For a move without an end: for how long, and in which direction. */
data class MoveOptions(
    val seconds: Double = usual,
    /** Forward, left and turn. */
    val command: List<Double> = listOf(0.0, 0.0, 0.0),
) {
    constructor(policy: Policy) : this(command = policy.command.takeIf { it.size == 3 } ?: listOf(0.0, 0.0, 0.0))
    companion object {
        /** The dashboard's own choice when nobody says otherwise. */
        const val usual = 4.0
    }
}

/** Rehearses one move and teaches it to ducks. It lives on when its page closes, because teaching can take minutes. */
class MoveTrainer(val policy: Policy, private val flock: Flock) {
    /** `since` is a moment of [Clock]. */
    sealed interface Phase {
        data object Idle : Phase
        data class Rehearsing(val since: Double) : Phase
        /** It fell over, and a real duck would do it: a person has to say yes. */
        data class Asking(val ducks: List<String>) : Phase
        data class Teaching(val ducks: List<String>, val since: Double) : Phase
        /** The answer got lost on the way. Watching whether the ducks know it. */
        data class Checking(val ducks: List<String>, val since: Double) : Phase
    }
    var phase by mutableStateOf<Phase>(Phase.Idle); private set
    var practice by mutableStateOf<Practice?>(null); private set
    /** What happened to each duck the last time. */
    var results by mutableStateOf<List<Outcome>>(emptyList()); private set
    var trouble by mutableStateOf<String?>(null); private set
    private var choice by mutableStateOf(MoveOptions(policy))
    /** Another choice is another rehearsal. */
    var options: MoveOptions
        get() = choice
        set(value) { if (value != choice) { choice = value; practice = null; results = emptyList(); trouble = null } }
    /** Told when a rehearsal or a lesson ends, well or badly or by [cancel], also after the page closed. */
    var onDone: (() -> Unit)? = null
    private var job: Job? = null
    internal var patience = 60

    val busy: Boolean get() = phase != Phase.Idle && phase !is Phase.Asking
    val isTeaching: Boolean get() = phase is Phase.Teaching || phase is Phase.Checking

    internal fun lesson(ducks: List<String> = emptyList(), anyway: Boolean = false): API.Lesson {
        val lesson = API.Lesson(policy, ducks, anyway)
        return if (policy.endless && options != MoveOptions(policy)) lesson.copy(seconds = options.seconds, command = options.command) else lesson
    }
    /** The move as the duck knows it, when it is this very version. */
    fun known(by: About): Move? = by.moves.firstOrNull { it.source == policy.source }
    /** It knows this move in another version. */
    fun outdated(on: About): Boolean = known(on) == null && on.moves.any { it.origin?.id == policy.id }

    fun rehearse() {
        if (!busy) run(Phase.Rehearsing(Clock.now())) { practise() }
    }
    /** Teaches ducks, after a rehearsal when there was none yet. When it falls there and one of them is real, it asks first. */
    fun teach(ids: List<String>) {
        if (busy || ids.isEmpty()) return
        run(if (practice == null) Phase.Rehearsing(Clock.now()) else Phase.Teaching(ids, Clock.now())) {
            if (practice == null) practise()
            if (practice?.ok == false && ids.any { flock.duck(it)?.isReal == true }) phase = Phase.Asking(ids) else learn(ids, anyway = false)
        }
    }
    /** The person was warned that it fell and wants it on these ducks all the same. */
    fun teachAnyway(ids: List<String>) {
        if (!busy && ids.isNotEmpty() && practice?.ok == false) run(Phase.Teaching(ids, Clock.now())) { learn(ids, anyway = true) }
    }
    /** Stops waiting for a rehearsal, or takes the question back. Teaching cannot be stopped half-way. */
    fun cancel() {
        if (isTeaching) return
        val waited = busy
        val running = job
        job = null; phase = Phase.Idle
        running?.cancel()
        if (waited) onDone?.invoke()
    }

    /** `first` is set at once, so a second tap finds it busy. */
    private fun run(first: Phase, work: suspend () -> Unit) {
        trouble = null; results = emptyList(); phase = first
        var mine: Job? = null
        flock.scope.begin({ job = it; mine = it }) {
            var why: String? = null
            try { work() } catch (e: CancellationException) {
                // Whoever cancelled it has moved on, perhaps to another rehearsal. Otherwise the whole connection ended.
                if (job === mine) { phase = Phase.Idle; onDone?.invoke() }
                throw e
            } catch (e: Exception) { why = e.words }
            if (job !== mine) return@begin
            trouble = why
            if (phase !is Phase.Asking) phase = Phase.Idle
            onDone?.invoke()
        }
    }
    private suspend fun practise() { practice = flock.api.practise(lesson()) }
    private suspend fun learn(ids: List<String>, anyway: Boolean) {
        val since = Clock.now()
        val before = ids.associateWith { id -> flock.duck(id)?.let { known(it.about) } }
        phase = Phase.Teaching(ids, since)
        try { results = flock.api.teach(lesson(ids, anyway)).results } catch (_: QuackError.Unreachable) {
            // The dashboard goes on without us. Its ducks tell whether it worked.
            phase = Phase.Checking(ids, since)
            results = settled(ids, before)
        }
    }
    private suspend fun settled(ids: List<String>, before: Map<String, Move?>): List<Outcome> {
        val found = linkedMapOf<String, Outcome>()
        var left = patience
        while (found.size < ids.size && left-- > 0) {
            for (id in ids - found.keys) {
                val duck = flock.duck(id) ?: continue
                val move = known(duck.about)?.takeIf { it != before[id] } ?: continue
                found[id] = Outcome(id, duck.name, true, "${duck.name} learned ${move.label}.")
            }
            if (found.size < ids.size) delay(1000)
        }
        return found.values + (ids - found.keys).map {
            Outcome(it, flock.duck(it)?.name ?: it, false, "The connection broke while it was learning. It may still finish; look again in a minute.")
        }
    }
}
