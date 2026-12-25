package technology.tiny.quack.kit

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.withContext

/** Everything the dashboard answers over HTTP. See ios/docs/API.md. Call it from any thread. */
class API(
    val dashboard: Dashboard,
    transport: Transport? = null,
    /** What may go to an AI service because of this device. See [Sharing]. */
    val consent: Consent = Consent.phone,
) {
    val transport: Transport = transport ?: transport(dashboard)

    fun request(path: String, query: Map<String, String> = emptyMap(), method: String = "GET", body: ByteArray? = null, timeout: Double = 10.0): URLRequest {
        // The address of the dashboard stays, whatever the path says: some paths come from the dashboard's answers.
        val url = dashboard.url.newBuilder().encodedPath("/").query(null).fragment(null).addPathSegments(path.removePrefix("/"))
        for ((name, value) in query.toSortedMap()) url.addQueryParameter(name, value)
        val headers = buildMap {
            if (body != null) put("Content-Type", "application/json")
            // A phone that is about to pair has no key yet; it asks from the dashboard's own origin instead.
            if (dashboard.token.isEmpty()) put("Origin", dashboard.url.toString().trimEnd('/')) else put("Authorization", "Bearer " + dashboard.token)
        }
        return URLRequest(url.build(), method, headers, body, timeout)
    }
    fun socket(path: String, query: Map<String, String> = emptyMap()): Socket {
        val ready = request(path, query)
        // What goes through these two is sound and pictures for an AI service.
        val kind = when (path) { "/ws/voice" -> SharedKind.voice; "/ws/thinker" -> SharedKind.live; else -> null }
        return if (kind == null || dashboard.isDemo) transport.socket(ready) else AskedSocket(kind, this) { transport.socket(ready) }
    }

    suspend fun data(path: String, query: Map<String, String> = emptyMap(), method: String = "GET", body: ByteArray? = null, timeout: Double = 10.0): ByteArray {
        val answer = transport.data(request(path, query, method, body, timeout))
        if (answer.status !in 200..299) throw failure(answer.status, answer.data)
        return answer.data
    }
    /** `api.get("/api/config", Settings)` */
    suspend fun <T : Any> get(path: String, kind: Reads<T>, query: Map<String, String> = emptyMap(), timeout: Double = 10.0): T = call("GET", path, kind, null, query, timeout)
    /** `api.call("POST", "/api/notes", AgentsInfo, json("text" to text))`. The body is anything [JSON.of] takes. */
    suspend fun <T : Any> call(method: String, path: String, kind: Reads<T>, body: Any? = null, query: Map<String, String> = emptyMap(), timeout: Double = 10.0): T {
        val sent = body?.let { JSON.of(it).line.encodeToByteArray() }
        val answer = data(path, query, method, sent, timeout)
        // Long answers take their time, and the caller may be the one who draws.
        return withContext(Dispatchers.Default) { JSON.parse(answer)?.read(kind) } ?: throw QuackError.Unreadable
    }
    /** The address of something the dashboard serves, with this phone's key, for players and image loaders. */
    fun file(path: String, query: Map<String, String> = emptyMap()): URLRequest = request(path, query, timeout = 60.0)

    companion object {
        val network: NetworkTransport by lazy { NetworkTransport() }
        /**
         * Stop has connections of its own, and a new one each time: the others may all be waiting, and one that was open
         * before may be dead without knowing.
         */
        internal val brake: NetworkTransport by lazy { NetworkTransport(idle = 0) }
        /** Another demo flock than the usual one, for tests. */
        @Volatile var demo: Transport? = null
        internal fun transport(dashboard: Dashboard): Transport = if (dashboard.isDemo) demo ?: DemoTransport.shared else network

        internal fun failure(status: Int, body: ByteArray): QuackError {
            if (status == 401) return QuackError.SignedOut
            return JSON.parse(body)?.get("detail")?.string?.let(QuackError::Refused) ?: QuackError.Unexpected(status)
        }

        /** Trades a pairing code for this phone's own key. The code works once. [PairingLink.claim] says more when it fails. */
        suspend fun pair(link: PairingLink, transport: Transport? = null): Dashboard {
            val a = API(Dashboard(link.url, ""), transport).call("POST", "/api/phones/claim", JSON, json("code" to link.code))
            return Dashboard(link.url, a["token"].string ?: throw QuackError.Unreadable, a["id"].string ?: "", a["name"].string ?: "", a["dashboard"].string ?: "Quack")
        }
    }

    // Control

    data class Stopped(val ok: Boolean, val message: String, val results: List<Outcome>) {
        companion object : Reads<Stopped> {
            override fun read(json: JSON): Stopped? = Stopped(json["ok"].bool ?: return null, json["message"].string ?: "", json["results"].list(Outcome) ?: emptyList())
        }
    }
    /** Stops ducks at once; an empty list stops them all. `release` also switches their motion off. */
    suspend fun stop(ducks: List<String> = emptyList(), release: Boolean = false): Stopped {
        val api = if (transport is NetworkTransport) API(dashboard, brake, consent) else this
        return api.call("POST", "/api/control/stop", Stopped, json("ducks" to ducks, "source" to "button", "release" to release), timeout = 6.0)
    }
    suspend fun state(duck: String = ""): Duck = get("/api/state", { all -> About.read(all)?.let { Duck(it, Live.read(all) ?: Live()) } }, one(duck))
    suspend fun snapshot(duck: String = ""): ByteArray = data("/api/camera/snapshot", one(duck))
    /** What to look for in this duck's picture from now on, for everybody. An empty list means everything. */
    suspend fun lookFor(words: List<String>, duck: String): Found = call("PUT", "/api/look/$duck", Found, json("words" to words))
    private fun one(duck: String) = if (duck.isEmpty()) emptyMap() else mapOf("duck" to duck)

    // Agents and chat

    data class Rows(val rows: List<Row>) {
        companion object : Reads<Rows> { override fun read(json: JSON): Rows? = json["rows"].list(Row)?.let(::Rows) }
    }
    /**
     * The answer to a message, piece by piece. It is asked when somebody collects it. `peer` is [Flock.peer]: without it the
     * agent can talk but not move a real duck.
     */
    fun ask(message: String, peer: String, picture: Boolean = false): Flow<Part> = flow {
        permit(message)
        val body = json("message" to message, "peer" to peer, "picture" to picture).line.encodeToByteArray()
        var done = false
        emitAll(transport.lines(request("/api/chat/stream", method = "POST", body = body, timeout = 90.0)).transformWhile { line ->
            if (line.isEmpty()) return@transformWhile true
            when (val part = JSON.parse(line)?.read(Part) ?: throw QuackError.Unreadable) {
                is Part.Failed -> throw QuackError.Refused(part.why)
                Part.Busy -> {}
                else -> { done = part == Part.Done; emit(part) }
            }
            !done
        })
        if (!done) throw QuackError.Refused("The answer broke off. Try again.")
    }.flowOn(Dispatchers.Default)
    suspend fun history(before: Int = 0, after: Int = 0): List<Row> = get("/api/chat/history", Rows, mapOf("before" to "$before", "after" to "$after")).rows
    suspend fun log(after: Int = 0): List<Row> = get("/api/log", Rows, mapOf("after" to "$after")).rows
    suspend fun picture(key: String): ByteArray = data("/api/chat/images/$key", timeout = 20.0)

    suspend fun agents(): AgentsInfo = get("/api/agents", AgentsInfo)
    suspend fun set(thinker: ThinkerSettings, duck: String): AgentsInfo {
        // Reads how it is now only when there may be something to ask.
        if (unasked(thinker, null) != null) unasked(thinker, agents().thinkers[duck]?.settings)?.let { sharing ->
            consent.want(SharedKind.thinker)
            throw QuackError.AskFirst(sharing)
        }
        return call("PUT", "/api/agents/thinker/$duck", AgentsInfo, thinker)
    }
    suspend fun thinkNow(duck: String) { permit(SharedKind.thinker); call("POST", "/api/agents/thinker/$duck/now", JSON) }
    /** `voice` is the provider, `sound` its voice. A null key keeps the saved one. */
    suspend fun set(voice: String, model: String = "", sound: String = "", apiKey: String? = null): AgentsInfo =
        call("PUT", "/api/agents/voice", AgentsInfo, sparse("provider" to voice, "model" to model, "voice" to sound, "api_key" to apiKey))
    suspend fun set(telegram: Boolean, token: String? = null): AgentsInfo = call("PUT", "/api/agents/telegram", AgentsInfo, sparse("on" to telegram, "token" to token), timeout = 20.0)
    suspend fun telegramLink(): JSON = call("POST", "/api/agents/telegram/link", JSON, timeout = 20.0)
    suspend fun remove(telegramPerson: Long): AgentsInfo = call("DELETE", "/api/agents/telegram/people/$telegramPerson", AgentsInfo)
    /** A call through the duck's own microphone and speaker. */
    suspend fun startDuckCall(duck: String, peer: String): AgentsInfo {
        permit(SharedKind.voice)
        return call("POST", "/api/agents/device/$duck/start", AgentsInfo, json("peer" to peer), timeout = 20.0)
    }
    suspend fun stopDuckCall(duck: String): AgentsInfo = call("POST", "/api/agents/device/$duck/stop", AgentsInfo, timeout = 20.0)
    /** Every agent reads the notes with each question. */
    suspend fun remember(text: String): AgentsInfo { permit(SharedKind.messages); return call("POST", "/api/notes", AgentsInfo, json("text" to text)) }
    suspend fun forget(note: Int): AgentsInfo = call("DELETE", "/api/notes/$note", AgentsInfo)

    // Settings, ducks and friends

    suspend fun settings(): Settings = get("/api/config", Settings)
    suspend fun save(preferences: Preferences): Settings = call("PUT", "/api/config", Settings, preferences, timeout = 30.0)
    suspend fun models(choice: ModelChoice): JSON = call("POST", "/api/models", JSON, choice, timeout = 30.0)
    suspend fun modelOptions(choice: ModelChoice): Generation = call("POST", "/api/models/options", Generation, choice, timeout = 30.0)

    suspend fun duckRecords(): List<DuckRecord> = get("/api/ducks", ducks)
    suspend fun change(id: String, form: DuckForm): List<DuckRecord> = call("PUT", "/api/ducks/$id", ducks, form, timeout = 20.0)
    suspend fun remove(duck: String): List<DuckRecord> = call("DELETE", "/api/ducks/$duck", ducks, timeout = 20.0)
    private val ducks = Reads { it["ducks"].list(DuckRecord) }

    suspend fun friends(): List<Friend> = get("/api/guests", friends)
    /** Returns the link to send to the friend. */
    suspend fun invite(name: String, ducks: List<String>, control: Boolean, supervised: Boolean, hours: Int): String? =
        call("POST", "/api/guests", JSON, json("name" to name, "ducks" to ducks, "control" to control, "supervised" to supervised, "hours" to hours))["url"].string
    suspend fun endVisit(id: Int): List<Friend> = call("DELETE", "/api/guests/$id", friends)
    private val friends = Reads { it["friends"].list(Friend) }

    // Moves, runs and recordings

    data class Page(val moves: List<Policy>, val more: Boolean) {
        companion object : Reads<Page> { override fun read(json: JSON): Page? = Page(json["moves"].list(Policy) ?: return null, json["more"].bool ?: false) }
    }
    data class Rehearsal(val name: String, val seconds: Double, val ok: Boolean, val travel: Double, val height: Double, val text: String) {
        companion object : Reads<Rehearsal> {
            override fun read(json: JSON): Rehearsal? =
                Rehearsal(json["name"].string ?: "", json["seconds"].double ?: 0.0, json["ok"].bool ?: return null, json["travel"].double ?: 0.0, json["height"].double ?: 0.0, json["text"].string ?: "")
        }
    }
    data class Learned(val results: List<Outcome>, val names: Map<String, String>, val message: String) {
        companion object : Reads<Learned> {
            private val name = Reads { it.string }
            override fun read(json: JSON): Learned? = Learned(json["results"].list(Outcome) ?: return null, json["names"].dictionary(name) ?: emptyMap(), json["message"].string ?: "")
        }
    }
    data class Lesson(
        val id: String,
        val sha: String,
        val seconds: Double?,
        val command: List<Double>,
        val ducks: List<String> = emptyList(),
        /** Teach it even though it fell over in its rehearsal. */
        val anyway: Boolean = false,
    ) : Writes {
        constructor(policy: Policy, ducks: List<String> = emptyList(), anyway: Boolean = false) : this(policy.id, policy.sha, policy.seconds, policy.command, ducks, anyway)
        override val json: JSON get() = sparse("id" to id, "sha" to sha, "seconds" to seconds, "command" to command, "ducks" to ducks, "anyway" to anyway)
    }
    suspend fun searchMoves(text: String = "", slot: String = "", mode: String = "walk", skip: Int = 0): Page =
        get("/api/moves", Page, mapOf("q" to text, "slot" to slot, "mode" to mode, "skip" to "$skip"), timeout = 60.0)
    suspend fun gallery(): JSON = get("/api/moves/gallery", JSON, timeout = 60.0)
    suspend fun rehearse(lesson: Lesson): Rehearsal = call("POST", "/api/moves/rehearse", Rehearsal, lesson, timeout = 150.0)
    suspend fun learn(lesson: Lesson): Learned = call("POST", "/api/moves", Learned, lesson, timeout = 150.0)
    suspend fun forget(move: String, duck: String): String = call("DELETE", "/api/moves/$duck/$move", JSON)["message"].string ?: ""

    suspend fun runs(offset: Int = 0, duck: String = "", outcome: String = ""): Runs = get("/api/runs", Runs, mapOf("offset" to "$offset", "duck" to duck, "outcome" to outcome))
    suspend fun run(id: String): JSON = get("/api/runs/$id", JSON, timeout = 30.0)
    suspend fun review(id: String, task: String, outcome: String, note: String): Run = call("POST", "/api/runs/$id", Run, json("task" to task, "outcome" to outcome, "note" to note))
    suspend fun delete(run: String) { call("DELETE", "/api/runs/$run", JSON) }
    suspend fun runSettings(enabled: Boolean, camera: Boolean, audio: Boolean, text: Boolean) {
        call("POST", "/api/runs/settings", JSON, json("enabled" to enabled, "camera" to camera, "audio" to audio, "text" to text))
    }
    suspend fun recordings(duck: String): JSON = get("/api/recordings", JSON, mapOf("duck" to duck))
    suspend fun record(duck: String, on: Boolean): JSON = call("POST", if (on) "/api/recordings" else "/api/recordings/stop", JSON, query = mapOf("duck" to duck), timeout = 30.0)

    // Care: the robot's own firmware

    data class Links(
        val sim: Boolean,
        val radio: Boolean,
        /** "wifi", "bluetooth" or "". */
        val link: String,
        val why: String,
        val receiver: String,
        val host: String,
        val locked: Boolean,
        val tags: Map<String, String>,
    ) {
        companion object : Reads<Links> {
            private val name = Reads { it.string }
            override fun read(json: JSON): Links? = Links(
                json["sim"].bool ?: return null, json["radio"].bool ?: false, json["link"].string ?: "", json["why"].string ?: "", json["receiver"].string ?: "",
                json["host"].string ?: "", json["locked"].bool ?: false, json["tags"].dictionary(name) ?: emptyMap(),
            )
        }
    }
    suspend fun links(duck: String): Links = get("/api/firmware/$duck", Links, timeout = 20.0)
    /** Calls the robot's firmware by name and waits for the result, however long it takes. */
    suspend fun firmware(duck: String, call: String, params: JSON = json(), peer: String = ""): JSON =
        settle(duck, call("POST", "/api/firmware/$duck", JSON, json("call" to call, "params" to params, "peer" to peer), timeout = 40.0))
    suspend fun getUp(duck: String, peer: String): String =
        settle(duck, call("POST", "/api/firmware/$duck/get-up", JSON, json("peer" to peer), timeout = 40.0))["reason"].string ?: "Getting up"
    suspend fun use(policy: Policy, slot: String, duck: String): String =
        settle(duck, call("POST", "/api/firmware/$duck/slot", JSON, json("slot" to slot, "id" to policy.id, "sha" to policy.sha), timeout = 40.0))["text"].string ?: ""
    suspend fun report(duck: String): JSON = settle(duck, call("POST", "/api/firmware/$duck/report", JSON, timeout = 40.0))
    private suspend fun settle(duck: String, first: JSON): JSON {
        var answer = first
        while (true) {
            val job = answer["job"].string ?: return answer["result"]
            currentCoroutineContext().ensureActive()
            answer = get("/api/firmware/$duck/jobs/$job", JSON, timeout = 40.0)
        }
    }
}
