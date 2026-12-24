package technology.tiny.quack.kit

import java.time.Instant

/** How far a duck's head and body go. Degrees, and millimetres for height. `speed` is metres a second. */
data class Reach(val head: Map<String, List<Double>>, val body: Map<String, List<Double>>, val speed: Double) : Writes {
    fun head(axis: String): ClosedFloatingPointRange<Double> = range(head[axis])
    fun body(axis: String): ClosedFloatingPointRange<Double> = range(body[axis])
    override val json: JSON get() = json("head" to head, "body" to body, "speed" to speed)

    companion object : Reads<Reach> {
        private fun range(v: List<Double>?) = if (v != null && v.size == 2 && v[0] < v[1]) v[0]..v[1] else -1.0..1.0
        val usual = Reach(
            head = mapOf("neck" to listOf(-90.0, 60.0), "pitch" to listOf(-90.0, 90.0), "yaw" to listOf(-170.0, 170.0), "roll" to listOf(-25.0, 25.0)),
            body = mapOf("height" to listOf(-25.0, 10.0), "roll" to listOf(-15.0, 15.0), "pitch" to listOf(-15.0, 15.0)), speed = 0.4,
        )
        private val ends = Reads { it.doubles }
        override fun read(json: JSON): Reach? =
            Reach(json["head"].dictionary(ends) ?: return null, json["body"].dictionary(ends) ?: return null, json["speed"].double ?: return null)
    }
}
data class Generation(
    val levels: List<String> = emptyList(),
    val output: Int? = null,
    val canSetVerbosity: Boolean = false,
    val fastSupported: Boolean = false,
    val tier: String = "",
    val effort: String = "",
    val verbosity: String = "",
) {
    companion object : Reads<Generation> {
        override fun read(json: JSON): Generation? = if (json.fields == null) null else Generation(
            json["levels"].strings ?: emptyList(), json["output"].int, json["can_set_verbosity"].bool ?: false, json["fast_supported"].bool ?: false,
            json["tier"].string ?: "", json["effort"].string ?: "", json["verbosity"].string ?: "",
        )
    }
}
data class Provider(
    val id: String,
    val label: String,
    val model: String,
    /** "required", "optional" or "" when it takes none. */
    val key: String,
    val hasKey: Boolean,
    val url: String?,
    val region: String?,
    val generation: Generation,
) {
    companion object : Reads<Provider> {
        // Who gets what the person says is worked out from this, so half a provider must not pass as a whole one.
        override fun read(json: JSON): Provider? = Provider(
            json["id"].string ?: return null, json["label"].string ?: return null, json["model"].string ?: return null, json["key"].string ?: return null,
            json["has_key"].bool ?: return null, json["url"].string, json["region"].string, json["generation"].read(Generation) ?: return null,
        )
    }
}
/** The answer of `GET /api/config`. */
data class Settings(
    val name: String = "Quack",
    val id: String = "",
    val origin: String = "",
    val sounds: List<String> = emptyList(),
    val lights: List<String> = emptyList(),
    val preview: Boolean = false,
    /** Expressions that also sit the duck down. */
    val withPosture: List<String> = emptyList(),
    val reach: Reach = Reach.usual,
    val agent: Agent? = null,
    val personality: String = "",
    val agentGestures: Boolean = false,
    val agentMoves: Boolean = false,
    val agentCamera: Boolean = false,
    /** Answers NFC tags without being asked. Older dashboards cannot, and leave this out. */
    val agentTags: Boolean? = null,
) {
    data class Agent(val provider: String, val locked: Boolean, val options: List<Provider>) {
        val current: Provider? get() = options.firstOrNull { it.id == provider }
        companion object : Reads<Agent> {
            override fun read(json: JSON): Agent? = Agent(json["provider"].string ?: return null, json["locked"].bool ?: return null, json["options"].every(Provider) ?: return null)
        }
    }
    companion object : Reads<Settings> {
        override fun read(json: JSON): Settings? = if (json.fields == null) null else Settings(
            json["name"].string ?: "Quack", json["id"].string ?: "", json["origin"].string ?: "", json["sounds"].strings ?: emptyList(), json["lights"].strings ?: emptyList(),
            json["preview"].bool ?: false, json["with_posture"].strings ?: emptyList(), json["reach"].read(Reach) ?: Reach.usual, json["agent"].read(Agent),
            json["personality"].string ?: "", json["agent_gestures"].bool ?: false, json["agent_moves"].bool ?: false, json["agent_camera"].bool ?: false, json["agent_tags"].bool,
        )
    }
}
/** `PUT /api/config`. Leave `agent` out to keep the model. */
data class Preferences(val personality: String, val agentGestures: Boolean, val agentMoves: Boolean, val agentCamera: Boolean?, val agentTags: Boolean?, val agent: ModelChoice? = null) : Writes {
    constructor(s: Settings, agent: ModelChoice? = null) : this(s.personality, s.agentGestures, s.agentMoves, s.agentCamera, s.agentTags, agent)
    override val json: JSON
        get() = sparse("personality" to personality, "agent_gestures" to agentGestures, "agent_moves" to agentMoves, "agent_camera" to agentCamera, "agent_tags" to agentTags, "agent" to agent)
}
/** `POST /api/ducks` and `PUT /api/ducks/{id}`. An empty `setup` keeps the saved one. */
data class DuckForm(
    val name: String,
    val color: Shell = Shell.cream,
    val mode: Mode = Mode.sim,
    val host: String = "",
    val setup: String = "",
    val allowMotion: Boolean = true,
) : Writes {
    constructor(record: DuckRecord) : this(record.name, record.color, record.mode, record.host, allowMotion = record.allowMotion)
    override val json: JSON get() = json("name" to name, "color" to color, "mode" to mode, "host" to host, "setup" to setup, "allow_motion" to allowMotion)
    /** The setup code is a secret of the duck. */
    override fun toString(): String = "$name, $mode"
    companion object
}
/** The model the agents use. Null leaves a value as it is; `apiKey` is only ever sent, never read back. */
data class ModelChoice(
    val provider: String,
    val model: String = "",
    val apiKey: String? = null,
    val url: String? = null,
    val region: String? = null,
    val effort: String? = null,
    val tier: String? = null,
    val verbosity: String? = null,
) : Writes {
    override val json: JSON
        get() = sparse("provider" to provider, "model" to model, "api_key" to apiKey, "url" to url, "region" to region, "effort" to effort, "tier" to tier, "verbosity" to verbosity)
    override fun toString(): String = "$provider $model"
}
/** A duck as the owner set it up (`GET /api/ducks`). */
data class DuckRecord(
    val id: String,
    val name: String,
    val color: Shell,
    val mode: Mode,
    val host: String,
    val robotID: String,
    val hasSetup: Boolean,
    val allowMotion: Boolean,
    /** Set up on the dashboard's own computer; it can only be changed there. */
    val locked: Boolean,
) {
    companion object : Reads<DuckRecord> {
        override fun read(json: JSON): DuckRecord? {
            val id = json["id"].string ?: return null
            return DuckRecord(
                id, json["name"].string ?: id, json["color"].one() ?: Shell.cream, json["mode"].one() ?: Mode.robot, json["host"].string ?: "",
                json["robot_id"].string ?: "", json["has_setup"].bool ?: false, json["allow_motion"].bool ?: false, json["locked"].bool ?: false,
            )
        }
    }
}
data class Friend(
    val id: Int,
    val name: String,
    val ducks: List<String>,
    val control: Boolean,
    val supervised: Boolean,
    val hours: Double,
    val joined: Boolean,
    val expires: Double,
    val seen: Double,
    val online: Boolean,
) {
    companion object : Reads<Friend> {
        override fun read(json: JSON): Friend? = Friend(
            json["id"].int ?: return null, json["name"].string ?: "", json["ducks"].strings ?: emptyList(), json["control"].bool ?: false, json["supervised"].bool ?: false,
            json["hours"].double ?: 0.0, json["joined"].bool ?: false, json["expires"].double ?: 0.0, json["seen"].double ?: 0.0, json["online"].bool ?: false,
        )
    }
}
/** A learned policy on the Hugging Face Hub. */
data class Policy(
    val id: String,
    val sha: String = "",
    val name: String = "",
    val label: String = "",
    val about: String = "",
    val author: String = "",
    val url: String = "",
    val slot: String = "",
    val mode: String = "walk",
    val likes: Int = 0,
    val official: Boolean = false,
    val seconds: Double? = null,
    val seated: Boolean = false,
    val command: List<Double> = emptyList(),
    val problem: String = "",
    val video: String = "",
) {
    companion object : Reads<Policy> {
        override fun read(json: JSON): Policy? {
            val name = json["name"].string ?: ""
            return Policy(
                json["id"].string ?: return null, json["sha"].string ?: "", name, json["label"].string ?: name.titled, json["about"].string ?: "", json["author"].string ?: "",
                json["url"].string ?: "", json["slot"].string ?: "", json["mode"].string ?: "walk", json["likes"].int ?: 0, json["official"].bool ?: false, json["seconds"].double,
                json["seated"].bool ?: false, json["command"].doubles ?: emptyList(), json["problem"].string ?: "", json["video"].string ?: "",
            )
        }
    }
}
/** What happened to one duck of a command. */
data class Outcome(val id: String, val name: String, val ok: Boolean, val text: String) {
    companion object : Reads<Outcome> {
        override fun read(json: JSON): Outcome? = Outcome(json["id"].string ?: return null, json["name"].string ?: "", json["ok"].bool ?: return null, json["text"].string ?: "")
    }
}

/** One recorded action of a duck, for training data. */
data class Run(
    val id: String,
    val duck: String = "",
    val mode: String = "",
    val source: String = "",
    val task: String = "",
    val model: String = "",
    val reply: String = "",
    val status: String = "",
    val outcome: String = "unrated",
    val note: String = "",
    val title: String = "",
    val prompt: String = "",
    val ts: Double = 0.0,
    val seconds: Double = 0.0,
    val frames: Int = 0,
    val images: Int = 0,
) {
    val date: Instant get() = instant(ts)
    companion object : Reads<Run> {
        override fun read(json: JSON): Run? {
            val task = json["task"].string ?: ""
            return Run(
                json["id"].string ?: return null, json["duck"].string ?: "", json["mode"].string ?: "", json["source"].string ?: "", task, json["model"].string ?: "",
                json["reply"].string ?: "", json["status"].string ?: "", json["outcome"].string ?: "unrated", json["note"].string ?: "", json["title"].string ?: task,
                json["prompt"].string ?: "", json["ts"].double ?: 0.0, json["seconds"].double ?: 0.0, json["frames"].int ?: 0, json["images"].int ?: 0,
            )
        }
    }
}
data class Runs(
    val count: Int = 0,
    val runs: List<Run> = emptyList(),
    val bytes: Double = 0.0,
    val free: Double = 0.0,
    val ducks: List<String> = emptyList(),
    val enabled: Boolean = false,
    val camera: Boolean = false,
    val audio: Boolean = false,
    val text: Boolean = false,
    val canSync: Boolean = false,
    val error: String = "",
    val active: List<String> = emptyList(),
) {
    companion object : Reads<Runs> {
        override fun read(json: JSON): Runs? = if (json.fields == null) null else Runs(
            json["count"].int ?: 0, json["runs"].list(Run) ?: emptyList(), json["bytes"].double ?: 0.0, json["free"].double ?: 0.0, json["ducks"].strings ?: emptyList(),
            json["enabled"].bool ?: false, json["camera"].bool ?: false, json["audio"].bool ?: false, json["text"].bool ?: false, json["can_sync"].bool ?: false,
            json["error"].string ?: "", json["active"].strings ?: emptyList(),
        )
    }
}
