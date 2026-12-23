package technology.tiny.quack.kit

/** What the demo dashboard remembers while the app runs: the activity of everyone, and notes. */
internal class DemoStore(private val clock: DemoClock) {
    private val rows = ArrayList<Row>()
    var lastChat = 0
        private set
    var notes = listOf<Note>()
    /** Pictures shown in chat, by key. They are only drawn when somebody looks at them. */
    val pictures = LinkedHashMap<String, DemoShot>()

    fun add(actor: String, kind: String, text: String, channel: String = "chat", duck: String = "", parts: List<Part> = emptyList(), at: Double = clock.wall): Row {
        val row = Row((rows.lastOrNull()?.id ?: 0) + 1, at, kind, actor, text, channel, duck, parts)
        rows += row
        if (kind == "user" || kind == "reply" || parts.isNotEmpty()) lastChat = row.id
        if (rows.size > MOST) rows.subList(0, 500).clear()
        return row
    }
    /** A new note, or a known one that is confirmed. */
    fun remember(text: String, channel: String, duck: String = "", about: String = "", important: Boolean = false) {
        val known = notes.firstOrNull { it.text.equals(text, ignoreCase = true) }
        notes = if (known != null) notes.map { if (it == known) it.copy(confirmed = clock.wall, about = it.about.ifEmpty { about }, important = it.important || important) else it }
        else notes + Note((notes.maxOfOrNull { it.id } ?: 0) + 1, clock.wall, text, about, channel = channel, duck = duck, important = important)
    }

    fun conversation(before: Int, after: Int): List<Row> =
        rows.filter { it.id > after && (before <= 0 || it.id < before) && (it.kind == "user" || it.kind == "reply" || it.parts.isNotEmpty()) }.takeLast(40)
    fun recent(after: Int): List<Row> = rows.filter { it.id > after }.takeLast(80)
    fun thoughts(duck: String): List<Row> = rows.filter { it.kind == "thought" && it.duck == duck }.takeLast(5).asReversed()

    companion object {
        const val MOST = 5000

        fun json(row: Row): JSON = line(row).let { if (row.parts.isEmpty()) it else it.with("parts" to row.parts.map(::json)) }
        /** A row of the log, which is without the pieces of an answer. */
        fun line(row: Row): JSON =
            json("id" to row.id, "ts" to row.ts, "actor" to row.actor, "kind" to row.kind, "text" to row.text, "channel" to row.channel, "duck" to row.duck)
        /** As the dashboard writes it: a tool's card always has all of its fields. */
        fun json(part: Part): JSON {
            if (part !is Part.Tool) return part.json
            val card = json("type" to if (part.ok == null) "tool_start" else "tool", "id" to part.id, "name" to part.name, "input" to (part.input ?: ""), "images" to part.images)
            return if (part.ok == null) card else card.with("ok" to part.ok, "text" to part.text, "ms" to (part.ms ?: 0))
        }
    }
}

/** The invented content of the demo, from demo.json. */
internal object DemoContent {
    // By its whole path: a release build renames the packages of the code, and leaves this file where it is.
    val json: JSON = DemoContent::class.java.classLoader!!.getResourceAsStream("technology/tiny/quack/kit/demo.json")!!.use { JSON.parse(it.readBytes())!! }
    val faces: Map<String, DemoTrack> = json["expressions"].fields.orEmpty().mapValues { DemoTrack(it.value) }
    /** Moves a library offers. The official ones are known by every duck from the start. */
    val library: List<JSON> = json["moves"].array.orEmpty()

    fun move(json: JSON): DemoMove {
        val track = DemoTrack(json)
        val move = Move(
            json["name"].string ?: "", json["label"].string ?: "", json["seconds"].double ?: track.seconds, json["about"].string ?: "",
            "${json["id"].string ?: ""}@${json["sha"].string ?: ""}", json["ok"].bool ?: true, json["travel"].double ?: 0.0, json["height"].double ?: 0.0,
        )
        return DemoMove(move, track, json["seated"].bool ?: false)
    }
}
