package technology.tiny.quack.kit

import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * What somebody does in this app that can send something to an AI service. The dashboard sends it, not the app, but it
 * is the person's own words, voice or home, so the app says who gets it and asks first.
 */
enum class SharedKind { messages, voice, live, thinker }

/** Who gets it: a company, or an address the dashboard's owner typed in. */
data class AIService(
    val id: String,
    val name: String,
    /** The address where it says what happens to the data it gets. */
    val page: String? = null,
) {
    companion object {
        val openAI = AIService("openai", "OpenAI", "https://developers.openai.com/api/docs/guides/your-data")
        val anthropic = AIService("anthropic", "Anthropic", "https://privacy.claude.com/en/articles/7996866-how-long-do-you-store-my-organization-s-data")
        val google = AIService("google", "Google", "https://ai.google.dev/gemini-api/terms")
        val amazon = AIService("amazon", "Amazon Web Services", "https://docs.aws.amazon.com/bedrock/latest/userguide/data-retention.html")

        /**
         * The service behind a chat model. Null when nothing goes to anybody else: the built-in commands, or a model on a
         * computer of the owner's own network.
         */
        fun of(agent: Settings.Agent?): AIService? {
            // A dashboard that does not say must not count as one that shares nothing.
            val now = agent?.current ?: return AIService("unknown", "an AI service")
            when (if (agent.locked) "local" else now.id) {
                "local" -> return null
                "openai" -> return openAI
                "anthropic" -> return anthropic
                "gemini" -> return google
                "bedrock" -> return amazon
                // Ollama passes its cloud models on to its own servers.
                "ollama" -> if (now.model.endsWith("cloud")) return AIService("ollama", "Ollama", "https://ollama.com/privacy")
            }
            val host = now.url?.toHttpUrlOrNull()?.host ?: ""
            if (isNear(host)) return null
            return if (host.isEmpty()) AIService(now.id, now.label) else AIService("host $host", host)
        }
        /** The service of voice calls. Null when none is set up; then the dashboard starts no call either. */
        fun of(voice: VoiceInfo): AIService? = if (!voice.ready) null else when (val id = voice.provider) {
            "" -> null
            "openai" -> openAI
            "gemini" -> google
            "nova" -> amazon
            else -> AIService(id, voice.options.firstOrNull { it.id == id }?.label ?: id)
        }
        fun isNear(host: String): Boolean {
            if (PairingLink.isLocal(host) || host == "::1" || host == "[::1]") return true
            return host.isNotEmpty() && '.' !in host && ':' !in host || listOf(".lan", ".internal", ".home.arpa").any(host::endsWith)
        }
    }
}

/** "a", "a and b", "a, b, and c" */
fun List<String>.listed(): String = when (size) {
    0 -> ""
    1 -> this[0]
    2 -> "${this[0]} and ${this[1]}"
    else -> dropLast(1).joinToString(", ") + ", and " + last()
}

/** One question for the person: what goes where. Not asked again until somebody else would get something. */
data class Sharing(
    val kind: SharedKind,
    /** Gets what the person does. Null when only films go out, because the model runs at home. */
    val service: AIService?,
    /** Gets the pictures from the duck's camera during a call, when that is not the same one. */
    val looks: AIService? = null,
    /** Gets the films an agent takes with a duck's camera, when that is not the same one. */
    val films: AIService? = null,
) {
    val id: SharedKind get() = kind
    val services: List<AIService> get() = listOfNotNull(service, looks, films).distinct()
    val names: String get() = services.map { it.name }.listed()

    // Words

    val title: String
        get() {
            val to = service?.name ?: return "Send films from the duck's camera to $names?"
            return when (kind) {
                SharedKind.messages -> "Send your messages to $to?"
                SharedKind.voice -> "Send your voice to $to?"
                SharedKind.live -> "Send your camera and voice to $to?"
                SharedKind.thinker -> "Send what your duck sees to $to?"
            }
        }
    /** Everything that goes out, one thing in a line. */
    val points: List<String>
        get() = buildList {
            if (service != null) when (kind) {
                SharedKind.messages -> {
                    add("What you write and ask, and your notes")
                    add("The latest part of the conversation, and how your ducks are")
                    if (looks == null) add("Pictures from the duck's camera, when an agent looks through it")
                }
                SharedKind.voice -> {
                    add("What the microphone hears during a call, on this device or on the duck")
                    add("The latest part of the conversation, your notes and how your ducks are")
                    if (looks == null) add("Pictures from the duck's camera, when the agent looks through it")
                }
                SharedKind.live -> {
                    add("What the camera sees and the microphone hears, until you end the session")
                    add("The latest part of the conversation and your notes")
                }
                SharedKind.thinker -> {
                    add("Pictures from the duck's camera, and what it hears if you turn that on")
                    add("The latest part of the conversation and your notes")
                }
            }
            if (looks != null) add("To ${looks.name}: pictures from the duck's camera, when the agent looks through it")
            if (films != null) add("To ${films.name}: short films an agent takes with the duck's camera")
        }
    val why: String
        get() = "Your dashboard sends this to get an answer. Its owner chose the service and has the account there." +
            if (kind == SharedKind.thinker) " It goes on until you turn the Thinker off, also while Quack is closed." else ""
    /** For the assistant, a widget or the watch, which cannot ask. */
    fun refusal(open: String = "Quack"): String {
        val what = when (kind) {
            SharedKind.messages -> "your words go"
            SharedKind.voice -> "your voice goes"
            SharedKind.live -> "your camera and voice go"
            SharedKind.thinker -> "what the duck sees goes"
        }
        return "Open $open first. It asks you once before $what to $names."
    }

    companion object {
        /** Null when nothing leaves the dashboard. */
        internal fun made(kind: SharedKind, settings: Settings, voice: VoiceInfo?): Sharing? {
            if (kind == SharedKind.live) return Sharing(kind, AIService.openAI)
            val agent = settings.agent
            val chat = AIService.of(agent)
            // Films are always watched by OpenAI's model, when the dashboard has a key for it.
            val sees = agent != null && !agent.locked && agent.provider != "local" && agent.options.any { it.id == "openai" && it.hasKey }
            val films = if (sees) AIService.openAI else null
            val main = if (kind == SharedKind.voice) voice?.let(AIService::of) ?: return null else chat
            val all = Sharing(kind, main, looks = chat.takeIf { kind == SharedKind.voice && it != main }, films = films.takeIf { it != main })
            return all.takeIf { it.services.isNotEmpty() }
        }
    }
}

/** What the person allowed, for one kind. */
data class Grant(val services: List<String>, val date: Instant) : Writes {
    override val json: JSON get() = json("services" to services, "date" to date.toEpochMilli() / 1000.0)
    companion object : Reads<Grant> {
        override fun read(json: JSON): Grant? = Grant(json["services"].strings ?: return null, instant(json["date"].double ?: 0.0))
    }
}
/** By the name of the [SharedKind]. */
typealias Grants = Map<String, Grant>

/** What the person allowed on this phone, for each dashboard. The phone passes it to the watch with the key. */
class Consent(private val defaults: Defaults) {
    private var book: Map<String, Grants>
        get() = defaults.json(KEY).dictionary(grants) ?: emptyMap()
        set(value) { defaults[KEY] = if (value.isEmpty()) null else JSON.of(value).line }

    fun grants(at: Dashboard): Grants = book[at.url.toString()] ?: emptyMap()
    fun allows(sharing: Sharing, at: Dashboard): Boolean = grants(at)[sharing.kind.name]?.services?.containsAll(sharing.services.map { it.id }) ?: false
    /** An older yes to another service stays, so an owner who switches between two is asked once for each. */
    fun allow(sharing: Sharing, at: Dashboard, now: Instant = Instant.now()) {
        val all = grants(at)
        val before = all[sharing.kind.name]?.services ?: emptyList()
        set(all + (sharing.kind.name to Grant((before + sharing.services.map { it.id }).distinct().sorted(), now)), at)
        if (wanted() == sharing.kind) answered()
    }
    fun revoke(kind: SharedKind, at: Dashboard) = set(grants(at) - kind.name, at)
    /** One dashboard at a time, like the key. */
    fun set(grants: Grants, at: Dashboard?) { book = if (at == null || grants.isEmpty()) emptyMap() else mapOf(at.url.toString() to grants) }
    fun forget() { book = emptyMap(); answered() }

    // The assistant and the widgets cannot ask, so they leave a word, and Quack asks when it opens soon after.
    internal fun want(kind: SharedKind, now: Instant = Instant.now()) { defaults[WISH] = json("kind" to kind, "at" to now.toEpochMilli() / 1000.0).line }
    fun wanted(within: Double = 600.0, now: Instant = Instant.now()): SharedKind? {
        val wish = defaults.json(WISH)
        val at = wish["at"].double ?: return null
        return if (now.toEpochMilli() / 1000.0 - at < within) wish["kind"].one<SharedKind>() else null
    }
    fun answered() { defaults[WISH] = null }

    companion object {
        private const val KEY = "consent"
        private const val WISH = "consentWanted"
        val grants: Reads<Grants> = Reads { it.dictionary(Grant) }
        /** This phone's. */
        val phone: Consent get() = Consent(Vault.defaults)
    }
}

/** Who would get it now, or null when nobody would. The owner can change that at any time, so this asks the dashboard. */
suspend fun API.sharing(kind: SharedKind): Sharing? {
    if (dashboard.isDemo) return null
    return Sharing.made(kind, settings(), if (kind == SharedKind.voice) agents().voice else null)
}
/** What the person has not allowed yet, or null when there is nothing to ask. */
suspend fun API.unasked(kind: SharedKind): Sharing? = sharing(kind)?.takeUnless { consent.allows(it, dashboard) }
/** The same for one message. Only a stop is let through without a question. */
suspend fun API.unasked(message: String): Sharing? {
    if (StopWords.isAll(message)) return null
    val sharing = unasked(SharedKind.messages) ?: return null
    if (StopWords.isIn(message) && StopWords.isAll(message, duckRecords().map { it.name })) return null
    return sharing
}
/**
 * Somebody else may have started this Thinker. Then a change needs no question unless it sends more than before,
 * so that nobody has to say yes only to make a duck do less.
 */
suspend fun API.unasked(thinker: ThinkerSettings, instead: ThinkerSettings?): Sharing? {
    if (!thinker.on || instead?.on == true && !(thinker.senses && !instead.senses)) return null
    return unasked(SharedKind.thinker)
}
/** Call it before anything that shares. Throws [QuackError.AskFirst] until the person has allowed it. */
suspend fun API.permit(kind: SharedKind) { unasked(kind)?.let(::refuse) }
suspend fun API.permit(message: String) { unasked(message)?.let(::refuse) }
private fun API.refuse(sharing: Sharing): Nothing {
    consent.want(sharing.kind)
    throw QuackError.AskFirst(sharing)
}

/**
 * A call or a live session goes to an AI service as a whole, so its socket opens only after a yes. The question itself
 * is asked by whoever starts it, before a microphone opens. This is for whoever forgets to.
 */
internal class AskedSocket(kind: SharedKind, api: API, open: () -> Socket) : Socket {
    private val opening = CompletableDeferred<Socket>()
    private val asking = background.launch {
        try {
            api.permit(kind)
            val socket = open()
            if (!opening.complete(socket)) socket.close()
        } catch (e: Exception) { opening.completeExceptionally(if (e == QuackError.SignedOut) SocketClosed(4401) else e) }
    }
    override suspend fun send(frame: SocketFrame) = opening.await().send(frame)
    override suspend fun receive(): SocketFrame = opening.await().receive()
    @OptIn(ExperimentalCoroutinesApi::class)
    override fun close() {
        if (opening.completeExceptionally(SocketClosed(1000))) asking.cancel()
        else if (opening.getCompletionExceptionOrNull() == null) opening.getCompleted().close()
    }
}

/**
 * A plain "stop". The dashboard obeys it before any model reads it, so it shares nothing, and no question may stand in
 * front of it. This must never take more for a stop than the dashboard does (`names.py` there).
 */
internal object StopWords {
    private val stop = setOf("stop", "halt", "freeze")
    private val around = setOf(
        "please", "now", "it", "that", "driving", "moving", "walking", "everything", "right", "the", "duck", "robot", "robots", "and",
        "all", "everyone", "everybody", "both", "flock", "ducks",
    )
    fun isIn(text: String): Boolean = words(text).any(stop::contains)
    fun isAll(text: String, names: List<String> = emptyList()): Boolean {
        var rest = " " + words(text).joinToString(" ") + " "
        for (name in names.map { words(it).joinToString(" ") }.sortedByDescending { it.length }) if (name.isNotEmpty()) rest = rest.replace(" $name ", "  ")
        val left = words(rest).toSet()
        return left.any(stop::contains) && left.all { it in stop || it in around }
    }
    private val between = Regex("[^\\p{L}\\p{N}_]+")
    private fun words(text: String): List<String> = text.lowercase().replace("'", "").split(between).filter { it.isNotEmpty() }
}
