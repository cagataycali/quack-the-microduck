package technology.tiny.quack.kit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.time.Instant
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

/**
 * Work with the robots' firmware that outlives a screen: an update goes on while you look at the map, and every page
 * shows its last answer at once when you come back. It works in the scope of the [flock] and ends with it.
 */
class CareDesk(val flock: Flock) {
    /** Something that is being done to a duck now. */
    data class Job(
        val id: Int,
        val duck: String,
        val topic: CareTopic,
        /** "Updating to 1.5.0" */
        val doing: String,
        val since: Instant = Instant.now(),
    )
    /** How the last job of a page ended. */
    data class Note(val text: String, val bad: Boolean)
    data class Answer(val json: JSON, val date: Instant)
    private data class Page(val duck: String, val topic: CareTopic)
    private data class Question(val duck: String, val call: String, val params: JSON)

    var jobs by mutableStateOf<List<Job>>(emptyList()); private set
    private var notes by mutableStateOf<Map<Page, Note>>(emptyMap())
    private var answers by mutableStateOf<Map<Question, Answer>>(emptyMap())
    /** The page that is open now, so its results are not told twice. */
    var open: CareTopic? = null
    /** Called when a job ends, so a screen elsewhere can say so. */
    var onEnd: ((Job, Note) -> Unit)? = null
    private val tasks = mutableMapOf<Int, kotlinx.coroutines.Job>()
    private var serial = 0

    // Asking

    /** The last answer, for showing something before the new one comes. */
    fun last(duck: String, call: String, params: JSON = nothing): Answer? = answers[Question(duck, call, params)]
    /** Puts an answer in place without asking again, after a change that said what it did. */
    fun keep(json: JSON, call: String, params: JSON = nothing, of: String) { answers = answers + (Question(of, call, params) to Answer(json, Instant.now())) }
    /** Asks the robot and remembers what it said. */
    suspend fun ask(duck: String, call: String, params: JSON = nothing): JSON {
        val json = flock.api.patiently(duck, call, params, flock.peer)
        // The question holds the password of a Wi-Fi network, and nobody looks at the answer again.
        if (call != "net.connect") withContext(flock.home) { keep(json, call, params, duck) }
        return json
    }

    // Jobs

    fun job(duck: String, topic: CareTopic): Job? = jobs.firstOrNull { it.duck == duck && it.topic == topic }
    fun jobs(of: String): List<Job> = jobs.filter { it.duck == of }
    fun note(duck: String, topic: CareTopic): Note? = notes[Page(duck, topic)]
    fun clearNote(duck: String, topic: CareTopic) { notes = notes - Page(duck, topic) }

    /**
     * Does something that goes on when the screen closes. One thing at a time per duck and page.
     * `work` returns what to say at the end; an empty text says nothing.
     */
    fun start(doing: String, duck: String, topic: CareTopic, work: suspend () -> String): Boolean {
        if (job(duck, topic) != null) return false
        serial += 1
        val job = Job(serial, duck, topic, doing)
        clearNote(duck, topic)
        jobs = jobs + job
        flock.scope.begin({ tasks[job.id] = it }) {
            var note: Note? = null
            try { note = work().takeIf { it.isNotEmpty() }?.let { Note(it, bad = false) } }
            catch (_: CancellationException) {} catch (e: Exception) { note = Note(e.words, bad = true) }
            jobs = jobs.filter { it.id != job.id }
            tasks.remove(job.id)
            if (note != null) { notes = notes + (Page(duck, topic) to note); onEnd?.invoke(job, note) }
        }
        return true
    }

    private fun end() {
        val all = tasks.values.toList()
        // One that was cancelled before it began does not clear up after itself.
        tasks.clear(); jobs = emptyList()
        all.forEach { it.cancel() }
    }

    companion object {
        private val nothing = json()
        private var current: CareDesk? = null
        /** The desk of this dashboard. A new dashboard gets a new one. */
        fun of(flock: Flock): CareDesk {
            current?.let { if (it.flock === flock) return it }
            current?.end()
            return CareDesk(flock).also { current = it }
        }
    }
}

/**
 * Calls the robot's firmware and waits as long as it takes, also through a tunnel, a lift or a locked phone: the
 * dashboard keeps the job, so a lost answer to "is it done?" is only asked again.
 */
suspend fun API.patiently(duck: String, name: String, params: JSON = json(), peer: String = "", pause: Duration = 2.seconds): JSON =
    wait(duck, call("POST", "/api/firmware/$duck", JSON, json("call" to name, "params" to params, "peer" to peer), timeout = 40.0), pause)

internal suspend fun API.wait(duck: String, first: JSON, pause: Duration = 2.seconds): JSON {
    var answer = first
    var lost = 0
    while (true) {
        // `started` without a result: the robot went away in the middle, as it does when it restarts.
        val job = answer["job"].string ?: return answer["result"]
        currentCoroutineContext().ensureActive()
        try {
            answer = get("/api/firmware/$duck/jobs/$job", JSON, timeout = 40.0)
            lost = 0
        } catch (e: QuackError) {
            // "Gone": it ended and told us, but the answer never arrived.
            if (e == QuackError.Refused("That job is gone")) throw QuackError.Refused(CareWords.away)
            if (e != QuackError.Unreachable) throw e
            lost += 1
            if (lost >= 60) throw QuackError.Refused(CareWords.away)
            delay(pause)
        }
    }
}

// The robot's photos

/** Fetches a photo from the robot to the dashboard, then from there. A small one comes quickly, a whole one can take a while over Bluetooth. */
suspend fun API.photo(duck: String, name: String, small: Boolean): ByteArray {
    val path = "/api/firmware/$duck/photos/$name"
    val query = if (small) mapOf("preview" to "1") else emptyMap()
    try { return data(path, query, timeout = 20.0) } catch (_: QuackError) {}
    patiently(duck, "photo.get", json("name" to name, "preview" to small))
    return data(path, query, timeout = 40.0)
}

/** The support report as a file's contents. */
suspend fun API.supportReport(duck: String): ByteArray {
    val report = wait(duck, call("POST", "/api/firmware/$duck/report", JSON, timeout = 40.0))
    return pretty.encodeToString(JsonElement.serializer(), pretty.parseToJsonElement(report.sorted.line)).encodeToByteArray()
}
private val pretty = Json { prettyPrint = true }
private val JSON.sorted: JSON
    get() = when (this) {
        is JSON.Obj -> JSON.Obj(entries.toSortedMap().mapValues { it.value.sorted })
        is JSON.Arr -> JSON.Arr(items.map { it.sorted })
        else -> this
    }
