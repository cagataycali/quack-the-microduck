package technology.tiny.quack.kit

import java.time.Instant

enum class Channel { chat, voice, telegram, thinker }

/** A picture in a message: `key` is served by `/api/chat/images/{key}` for about 15 minutes. */
data class Picture(val key: String, val label: String) : Writes {
    val id: String get() = key
    override val json: JSON get() = json("key" to key, "label" to label)
    companion object : Reads<Picture> { override fun read(json: JSON): Picture? = Picture(json["key"].string ?: return null, json["label"].string ?: return null) }
}

/** A piece of a message, and at the same time an event of the running answer. */
sealed class Part : Writes {
    data class Text(val text: String) : Part()
    /** Why it does what comes next, when the model shares that. */
    data class Reasoning(val text: String) : Part()
    data class Tool(
        val id: String? = null,
        val name: String,
        val input: String? = null,
        val images: List<Picture> = emptyList(),
        val ms: Double? = null,
        /** Null while it still runs. */
        val ok: Boolean? = null,
        val text: String = "",
    ) : Part()
    data class Pictures(val images: List<Picture>) : Part()
    data object Busy : Part()
    data object Done : Part()
    data class Failed(val why: String) : Part()
    data class Unknown(val type: String) : Part()

    override val json: JSON
        get() = when (this) {
            is Text -> json("type" to "text", "text" to text)
            is Reasoning -> json("type" to "reasoning", "text" to text)
            is Tool -> sparse("type" to if (ok == null) "tool_start" else "tool", "id" to id, "name" to name, "input" to input, "images" to images, "ms" to ms, "ok" to ok, "text" to text)
            is Pictures -> json("type" to "frames", "images" to images)
            Busy -> json("type" to "busy")
            Done -> json("type" to "done")
            is Failed -> json("type" to "error", "text" to why)
            is Unknown -> json("type" to type)
        }

    companion object : Reads<Part> {
        override fun read(json: JSON): Part? = when (val type = json["type"].string) {
            null -> null
            "text" -> Text(json["text"].string ?: "")
            "reasoning" -> Reasoning(json["text"].string ?: "")
            "tool", "tool_start" -> Tool(
                json["id"].string, json["name"].string ?: "tool", json["input"].string, json["images"].list(Picture) ?: emptyList(),
                json["ms"].double, json["ok"].bool, json["text"].string ?: "",
            )
            "frames" -> Pictures(json["images"].list(Picture) ?: emptyList())
            "busy" -> Busy
            "done" -> Done
            "error" -> Failed(json["text"].string ?: "Something went wrong")
            else -> Unknown(type)
        }
        /** Folds a new event into the parts so far: text grows, and a finished tool replaces its running card. */
        fun add(part: Part, to: List<Part>): List<Part> = when (part) {
            is Text -> (to.lastOrNull() as? Text)?.let { to.dropLast(1) + Text(it.text + part.text) } ?: (to + part)
            is Tool -> {
                val running = if (part.ok == null) -1 else to.indexOfLast { it is Tool && it.ok == null && it.id == part.id && it.name == part.name }
                if (running >= 0) to.toMutableList().also { it[running] = part } else to + part
            }
            is Pictures, is Reasoning -> to + part
            else -> to
        }
        /** What was said, without the tools and pictures. */
        fun said(parts: List<Part>): String = parts.filterIsInstance<Text>().joinToString("\n") { it.text }.trim()
    }
}

/** One line of the shared timeline: chat, voice, Telegram, the Thinker and what people did. */
data class Row(
    val id: Int,
    val ts: Double,
    val kind: String,
    val actor: String,
    val text: String,
    val channel: String = "chat",
    val duck: String = "",
    val parts: List<Part> = emptyList(),
) {
    val date: Instant get() = instant(ts)
    /** Said by a person. */
    val isPerson: Boolean get() = kind == "user"
    companion object : Reads<Row> {
        override fun read(json: JSON): Row? = Row(
            json["id"].int ?: return null, json["ts"].double ?: 0.0, json["kind"].string ?: "", json["actor"].string ?: "", json["text"].string ?: "",
            json["channel"].string ?: "", json["duck"].string ?: "", json["parts"].list(Part) ?: emptyList(),
        )
    }
}

/** A moment from the dashboard's seconds since 1970, also when they make no sense. */
fun instant(seconds: Double): Instant = Instant.ofEpochMilli((if (seconds.isFinite()) seconds.coerceIn(-1e11, 1e11) * 1000 else 0.0).toLong())

data class VoiceOption(val id: String, val label: String, val model: String, val voice: String, val voices: List<String>, val key: Boolean, val hasKey: Boolean) {
    companion object : Reads<VoiceOption> {
        override fun read(json: JSON): VoiceOption? {
            val id = json["id"].string ?: return null
            return VoiceOption(
                id, json["label"].string ?: id.titled, json["model"].string ?: "", json["voice"].string ?: "", json["voices"].strings ?: emptyList(),
                json["key"].bool ?: false, json["has_key"].bool ?: false,
            )
        }
    }
}
/** A real duck's own microphone and speaker. */
data class DuckAudio(
    val slug: String,
    val name: String,
    val paired: Boolean,
    val listening: Boolean,
    val recording: Boolean,
    val connected: Boolean,
    val active: Boolean,
    val error: String,
) {
    val id: String get() = slug
    companion object : Reads<DuckAudio> {
        override fun read(json: JSON): DuckAudio? {
            val slug = json["slug"].string ?: return null
            return DuckAudio(
                slug, json["name"].string ?: slug, json["paired"].bool ?: false, json["listening"].bool ?: false, json["recording"].bool ?: false,
                json["connected"].bool ?: false, json["active"].bool ?: false, json["error"].string ?: "",
            )
        }
    }
}
data class VoiceInfo(
    val provider: String,
    val active: Boolean,
    val error: String,
    /** A provider with a key is set up, so a call can start. */
    val ready: Boolean,
    val devices: List<DuckAudio>,
    val options: List<VoiceOption>,
) {
    companion object : Reads<VoiceInfo> {
        override fun read(json: JSON): VoiceInfo? = if (json.fields == null) null else VoiceInfo(
            json["provider"].string ?: "", json["active"].bool ?: false, json["error"].string ?: "", json["ready"].bool ?: false,
            json["devices"].list(DuckAudio) ?: emptyList(), json["options"].list(VoiceOption) ?: emptyList(),
        )
    }
}
data class TelegramInfo(val on: Boolean, val state: String, val error: String, val hasToken: Boolean, val username: String, val people: List<Person>) {
    data class Person(val id: Long, val name: String) {
        companion object : Reads<Person> { override fun read(json: JSON): Person? = Person(json["id"].long ?: return null, json["name"].string ?: return null) }
    }
    companion object : Reads<TelegramInfo> {
        override fun read(json: JSON): TelegramInfo? = if (json.fields == null) null else TelegramInfo(
            json["on"].bool ?: false, json["state"].string ?: "off", json["error"].string ?: "", json["has_token"].bool ?: false,
            json["username"].string ?: "", json["people"].list(Person) ?: emptyList(),
        )
    }
}
data class ThinkerInfo(
    val on: Boolean,
    val state: String,
    val error: String,
    /** Minutes between checks; 0 is continuous. */
    val minutes: Int,
    val gestures: Boolean,
    val telegram: Boolean,
    val photos: Boolean,
    val senses: Boolean,
    val speak: Boolean,
    val listening: Boolean,
    val thinking: Boolean,
    val video: Boolean,
    val live: String,
    val next: Double,
    val lastAt: Double,
    val last: String,
    val thoughts: List<Row>,
) {
    val settings: ThinkerSettings get() = ThinkerSettings(on, minutes, gestures, telegram, photos, senses, speak)
    companion object : Reads<ThinkerInfo> {
        override fun read(json: JSON): ThinkerInfo? = if (json.fields == null) null else ThinkerInfo(
            json["on"].bool ?: false, json["state"].string ?: "off", json["error"].string ?: "", json["minutes"].int ?: 0,
            json["gestures"].bool ?: false, json["telegram"].bool ?: false, json["photos"].bool ?: false, json["senses"].bool ?: false, json["speak"].bool ?: true,
            json["listening"].bool ?: false, json["thinking"].bool ?: false, json["video"].bool ?: false, json["live"].string ?: "",
            json["next"].double ?: 0.0, json["last_at"].double ?: 0.0, json["last"].string ?: "", json["thoughts"].list(Row) ?: emptyList(),
        )
    }
}
data class ThinkerSettings(
    val on: Boolean,
    val minutes: Int,
    val gestures: Boolean,
    val telegram: Boolean,
    val photos: Boolean,
    val senses: Boolean,
    val speak: Boolean,
) : Writes {
    override val json: JSON
        get() = json("on" to on, "minutes" to minutes, "gestures" to gestures, "telegram" to telegram, "photos" to photos, "senses" to senses, "speak" to speak)
    companion object { val paces = listOf(0, 5, 15, 60, 240) }
}
/** One thing the ducks know. A dashboard from before December 2026 tells only the first three. */
data class Note(
    val id: Int,
    /** When it was learned. */
    val ts: Double,
    val text: String,
    /** Who or what it is about, in a word or two. */
    val about: String = "",
    /** When somebody last said that it is still so. */
    val confirmed: Double = ts,
    /** Where it was learned: `chat`, `voice`, `telegram`, `thinker`, `page` or `reflection`. */
    val channel: String = "",
    val duck: String = "",
    val important: Boolean = false,
    /** The person on Telegram who alone gets it back, or empty when everyone does. */
    val onlyFor: String = "",
) : Writes {
    override val json: JSON
        get() = json("id" to id, "ts" to ts, "text" to text, "about" to about, "confirmed" to confirmed, "channel" to channel, "duck" to duck, "important" to important, "private" to onlyFor)
    companion object : Reads<Note> {
        override fun read(json: JSON): Note? {
            val ts = json["ts"].double ?: return null
            return Note(
                json["id"].int ?: return null, ts, json["text"].string ?: return null, json["about"].string ?: "", json["confirmed"].double ?: ts,
                json["channel"].string ?: "", json["duck"].string ?: "", json["important"].bool ?: false, json["private"].string ?: "",
            )
        }
    }
}
data class AgentsInfo(
    /** A model provider is set up. */
    val model: Boolean,
    val voice: VoiceInfo,
    val telegram: TelegramInfo,
    val thinkers: Map<String, ThinkerInfo>,
    val notes: List<Note>,
    val maxNotes: Int,
) {
    companion object : Reads<AgentsInfo> {
        override fun read(json: JSON): AgentsInfo? = AgentsInfo(
            json["model"].bool ?: false, json["voice"].read(VoiceInfo) ?: return null, json["telegram"].read(TelegramInfo) ?: return null,
            json["thinkers"].dictionary(ThinkerInfo) ?: emptyMap(), json["notes"].list(Note) ?: emptyList(), json["max_notes"].int ?: 300,
        )
    }
}
