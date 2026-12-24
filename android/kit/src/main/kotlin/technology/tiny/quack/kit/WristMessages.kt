package technology.tiny.quack.kit

import java.time.Instant
import java.util.Base64

// What the watch and the phone say to each other, directly between the two devices.
// The phone holds the live link and answers, so both show and move the same duck and the watch's small battery lasts.
// What needs no live link, such as Stop, the watch also does alone over HTTPS.

/** From the watch to the phone. */
sealed class WristAsk : Writes {
    /** "I am open. How are the ducks?" Repeated while the watch app is open, which also keeps the phone awake. */
    data object State : WristAsk()
    /** "Send me the dashboard's key." */
    data object Pairing : WristAsk()
    data class Actions(val duck: String) : WristAsk()
    data class Choose(val duck: String) : WristAsk()
    /** Null keeps what is set, and also takes over from the owner's other screens. */
    data class Enable(val duck: String, val keep: Boolean?) : WristAsk()
    /** Never answered: the next one is already on its way. */
    data class Walk(val drive: WristDrive) : WristAsk()
    /** Degrees. What is null stays as it is. */
    data class Look(val duck: String, val yaw: Double?, val pitch: Double?) : WristAsk()
    data class Aim(val duck: String, val x: Double, val y: Double, val aspect: Double) : WristAsk()
    data class Act(val duck: String, val action: String, val params: Map<String, JSON>) : WristAsk()
    /** Steps in the dashboard's own words. `sure`: the person has agreed to what the phone asked. */
    data class Perform(val duck: String?, val steps: List<String>, val sure: Boolean?) : WristAsk()
    data object Stop : WristAsk()
    /** The watch may not send something to an AI service yet. The phone answers with what it knows, and asks when it is opened. */
    data class AskFirst(val kind: SharedKind) : WristAsk()
    /** Words for the agent, which may then move the duck in this phone's name. */
    data class Tell(val text: String, val duck: String?) : WristAsk()
    /** Only for the demo flock; see [WristDemo]. */
    class Demo(val method: String, val path: String, val query: Map<String, String>, val body: ByteArray?) : WristAsk()

    override val json: JSON
        get() = when (this) {
            State -> json("ask" to "state")
            Pairing -> json("ask" to "pairing")
            is Actions -> json("ask" to "actions", "duck" to duck)
            is Choose -> json("ask" to "choose", "duck" to duck)
            is Enable -> sparse("ask" to "enable", "duck" to duck, "keep" to keep)
            is Walk -> json("ask" to "drive", "drive" to drive)
            is Look -> sparse("ask" to "look", "duck" to duck, "yaw" to yaw, "pitch" to pitch)
            is Aim -> json("ask" to "aim", "duck" to duck, "x" to x, "y" to y, "aspect" to aspect)
            is Act -> json("ask" to "act", "duck" to duck, "action" to action, "params" to params)
            is Perform -> sparse("ask" to "perform", "duck" to duck, "steps" to steps, "sure" to sure)
            Stop -> json("ask" to "stop")
            is AskFirst -> json("ask" to "askFirst", "kind" to kind)
            is Tell -> sparse("ask" to "tell", "text" to text, "duck" to duck)
            is Demo -> sparse("ask" to "demo", "method" to method, "path" to path, "query" to query, "body" to body?.base64)
        }

    companion object : Reads<WristAsk> {
        override fun read(json: JSON): WristAsk? {
            val duck = json["duck"].string
            return when (json["ask"].string) {
                "state" -> State
                "pairing" -> Pairing
                "actions" -> Actions(duck ?: return null)
                "choose" -> Choose(duck ?: return null)
                "enable" -> Enable(duck ?: return null, json["keep"].bool)
                "drive" -> Walk(json["drive"].read(WristDrive) ?: return null)
                "look" -> Look(duck ?: return null, json["yaw"].double, json["pitch"].double)
                "aim" -> Aim(duck ?: return null, json["x"].double ?: return null, json["y"].double ?: return null, json["aspect"].double ?: return null)
                "act" -> Act(duck ?: return null, json["action"].string ?: return null, json["params"].fields ?: emptyMap())
                "perform" -> Perform(duck, json["steps"].strings ?: return null, json["sure"].bool)
                "stop" -> Stop
                "askFirst" -> AskFirst(json["kind"].one<SharedKind>() ?: return null)
                "tell" -> Tell(json["text"].string ?: return null, duck)
                "demo" -> Demo(json["method"].string ?: "GET", json["path"].string ?: return null, json["query"].fields.orEmpty().mapValues { it.value.string ?: "" }, json["body"].bytes)
                else -> null
            }
        }
    }
}

/** From the phone to the watch, as an answer or by itself. */
sealed class WristAnswer : Writes {
    data class State(val state: WristState) : WristAnswer()
    data class Pairing(val pairing: WristPairing) : WristAnswer()
    data class Actions(val all: List<WristAction>, val duck: String, val reach: Reach) : WristAnswer()
    data class Done(val text: String) : WristAnswer()
    data class Errand(val duck: String, val text: String, val finished: Boolean) : WristAnswer()
    class Demo(val status: Int, val body: ByteArray) : WristAnswer()
    /** Nothing happened yet: the person has to agree first. */
    data class Question(val title: String, val text: String) : WristAnswer()
    data class Failed(val why: String) : WristAnswer()

    override val json: JSON
        get() = when (this) {
            is State -> json("answer" to "state", "state" to state)
            is Pairing -> json("answer" to "pairing", "pairing" to pairing)
            is Actions -> json("answer" to "actions", "all" to all, "duck" to duck, "reach" to reach)
            is Done -> json("answer" to "done", "text" to text)
            is Errand -> json("answer" to "errand", "duck" to duck, "text" to text, "finished" to finished)
            is Demo -> json("answer" to "demo", "status" to status, "body" to body.base64)
            is Question -> json("answer" to "question", "title" to title, "text" to text)
            is Failed -> json("answer" to "failed", "why" to why)
        }

    companion object : Reads<WristAnswer> {
        override fun read(json: JSON): WristAnswer? {
            val text = json["text"].string ?: ""
            return when (json["answer"].string) {
                "state" -> State(json["state"].read(WristState) ?: return null)
                "pairing" -> Pairing(json["pairing"].read(WristPairing) ?: return null)
                "actions" -> Actions(json["all"].list(WristAction) ?: return null, json["duck"].string ?: return null, json["reach"].read(Reach) ?: Reach.usual)
                "done" -> Done(text)
                "errand" -> Errand(json["duck"].string ?: return null, text, json["finished"].bool ?: false)
                "demo" -> Demo(json["status"].int ?: return null, json["body"].bytes ?: return null)
                "question" -> Question(json["title"].string ?: return null, text)
                "failed" -> Failed(json["why"].string ?: return null)
                else -> null
            }
        }
    }
}

/** The dashboard this phone is paired with, or none. It holds the key: never print it, and never leave it in Google's Data Layer. */
data class WristPairing(
    val dashboard: Dashboard?,
    val chosen: String? = null,
    /** The last known state, for the watch face. */
    val glance: Glance? = null,
    /** The names that work in a spoken command. */
    val catalog: Catalog? = null,
    /** What may go to an AI service. Only the phone asks; the watch follows its answers. */
    val grants: Grants? = null,
    val date: Instant = Instant.now(),
) : Writes {
    override val json: JSON
        get() = sparse("dashboard" to dashboard, "chosen" to chosen, "glance" to glance, "catalog" to catalog, "grants" to grants, "date" to date.seconds)
    companion object : Reads<WristPairing> {
        override fun read(json: JSON): WristPairing? {
            // One that cannot be read must not pass for none, because none means "forget the key".
            val board = json["dashboard"].orNull?.let { it.read(Dashboard) ?: return null }
            return WristPairing(board, json["chosen"].string, json["glance"].read(Glance), json["catalog"].read(Catalog), json["grants"].read(Consent.grants), instant(json["date"].double ?: return null))
        }
    }
}

/**
 * What the phone leaves for a watch that is away or asleep. Google's services keep a copy of it on both devices, so it
 * only says which dashboard the phone is paired with. For the key the watch asks the phone itself.
 */
data class WristNote(
    /** [Dashboard.id], or null after the phone has forgotten its dashboard. */
    val board: String?,
    val glance: Glance? = null,
    val grants: Grants? = null,
    val date: Instant = Instant.now(),
) : Writes {
    constructor(pairing: WristPairing) : this(pairing.dashboard?.id, pairing.glance, pairing.grants, pairing.date)
    override val json: JSON get() = sparse("board" to board, "glance" to glance, "grants" to grants, "date" to date.seconds)
    companion object : Reads<WristNote> {
        override fun read(json: JSON): WristNote? =
            WristNote(json["board"].orNull?.let { it.string ?: return null }, json["glance"].read(Glance), json["grants"].read(Consent.grants), instant(json["date"].double ?: return null))
    }
}

object WristWire {
    /** What the two apps call themselves and their messages in the Data Layer. The lists in `res/values/wear.xml` name the same. */
    const val PHONE = "quack_phone"
    const val WATCH = "quack_watch"
    const val ASK = "/quack/ask"
    const val WALK = "/quack/walk"
    const val NEWS = "/quack/news"
    const val NOTE = "/quack/note"
    /** The Data Layer carries at most 100 KB in a message. */
    const val LIMIT = 100_000

    fun pack(value: Writes): ByteArray = value.json.line.encodeToByteArray()
    fun <T : Any> open(kind: Reads<T>, data: ByteArray?): T? = data?.let(JSON::parse)?.read(kind)
}

internal val Instant.seconds: Double get() = toEpochMilli() / 1000.0
private val ByteArray.base64: String get() = Base64.getEncoder().encodeToString(this)
private val JSON.bytes: ByteArray? get() = string?.let { runCatching { Base64.getDecoder().decode(it) }.getOrNull() }

/** The way from the watch to the phone: the Data Layer in the app, a plain object in tests. Use it on the main thread. */
interface WristPipe {
    /** The phone is near and can be woken. */
    val reachable: Boolean
    /** The same, but an app that has just started waits until it knows, at most `within` seconds. */
    suspend fun found(within: Double): Boolean = reachable
    suspend fun ask(ask: WristAsk, within: Double): WristAnswer
    /** Sends without waiting. `failed` is called when it did not get through. */
    fun tell(ask: WristAsk, failed: () -> Unit)
}
/** The phone's words, or its refusal as an error. */
suspend fun WristPipe.words(ask: WristAsk, within: Double = 8.0): String = when (val answer = ask(ask, within)) {
    is WristAnswer.Done -> answer.text
    is WristAnswer.Failed -> throw QuackError.Refused(answer.why)
    else -> ""
}
