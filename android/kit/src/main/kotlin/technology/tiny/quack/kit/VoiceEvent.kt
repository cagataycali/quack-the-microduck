package technology.tiny.quack.kit

/** What the dashboard says over `/ws/voice`, beside the sound. */
sealed interface VoiceEvent {
    /** The call is up. Sample rates of the microphone and of the reply. */
    data class Ready(val input: Double, val output: Double) : VoiceEvent
    /** A new reply begins. */
    data object Reply : VoiceEvent
    /** Drop everything not played yet: the person interrupted. */
    data object Flush : VoiceEvent
    data class Transcript(val person: Boolean, val id: String, val text: String, val final: Boolean) : VoiceEvent
    data class Tool(val tool: Part.Tool) : VoiceEvent
    data class End(val text: String) : VoiceEvent
    data class Other(val type: String) : VoiceEvent

    companion object {
        fun parse(text: String): VoiceEvent? {
            val j = JSON.parse(text) ?: return null
            return when (val type = j["type"].string ?: return null) {
                "ready" -> {
                    val input = j["input"].double ?: return null
                    val output = j["output"].double ?: return null
                    if (input in 4000.0..96000.0 && output in 4000.0..96000.0) Ready(input, output) else null
                }
                "reply" -> Reply
                "flush" -> Flush
                "transcript" -> Transcript(j["role"].string == "user", j["id"].string ?: "", j["text"].string ?: "", j["final"].bool ?: false)
                "tool" -> (j.read(Part) as? Part.Tool)?.let(::Tool)
                "end" -> End(j["text"].string ?: "")
                else -> Other(type)
            }
        }
        internal fun barge(unheard: Double): SocketFrame =
            SocketFrame.Text(json("type" to "barge", "dropped_ms" to (unheard * 1000).rounded().coerceIn(0.0, 3_600_000.0)).line)
    }
}

/** What was said and done in a call, in the order it began. [take] and [settle] return the new captions. */
data class VoiceCaptions(
    val lines: List<Line> = emptyList(),
    /** Counts the times the call was dialled: another session may use the same ids for other words. */
    private val round: Int = 0,
    private val tools: Int = 0,
) {
    sealed interface Content {
        /** `final` turns true when the words will not change any more. */
        data class Said(val person: Boolean, val text: String, val final: Boolean) : Content
        data class Tool(val tool: Part.Tool) : Content
    }
    data class Line(val id: String, val content: Content)

    fun take(event: VoiceEvent): VoiceCaptions = when (event) {
        is VoiceEvent.Ready -> settle().copy(round = round + 1)
        is VoiceEvent.Transcript -> {
            val key = "$round-${if (event.person) "you" else "duck"}-${event.id}"
            val at = lines.indexOfLast { it.id == key }
            val before = lines.getOrNull(at)?.content as? Content.Said
            if (before == null) add(key, Content.Said(event.person, event.text, event.final))
            else {
                val text = if (!event.final) before.text + event.text else event.text.ifEmpty { before.text }
                copy(lines = lines.toMutableList().also { it[at] = Line(key, Content.Said(event.person, text, event.final)) })
            }
        }
        is VoiceEvent.Tool -> copy(tools = tools + 1).add("tool-${tools + 1}", Content.Tool(event.tool))
        is VoiceEvent.End -> settle()
        VoiceEvent.Reply, VoiceEvent.Flush, is VoiceEvent.Other -> this
    }
    /** Lines of the shared conversation, for a call through the duck's own microphone. Rows seen before are skipped. */
    fun take(rows: List<Row>): VoiceCaptions = rows.fold(this) { all, row ->
        val id = "row-${row.id}"
        if (row.channel != Channel.voice.name || all.lines.any { it.id == id }) all else when (row.kind) {
            "user", "reply" -> all.add(id, Content.Said(row.isPerson, row.text, true))
            // One row can hold several tools, and a list cannot show two lines with the same id.
            "tool" -> row.parts.filterIsInstance<Part.Tool>().foldIndexed(all) { i, some, tool -> some.add(if (i == 0) id else "$id-$i", Content.Tool(tool)) }
            else -> all
        }
    }
    /** Words cut off by the end of a session never finish. A line that still waits for its first words goes. */
    fun settle(): VoiceCaptions = copy(lines = lines.mapNotNull { line ->
        val said = line.content as? Content.Said
        if (said == null || said.final) line else if (said.text.isEmpty()) null else Line(line.id, said.copy(final = true))
    })
    private fun add(id: String, content: Content) = copy(lines = (lines + Line(id, content)).takeLast(MOST))

    /** The newest words of either side, for the notification and the status bar. */
    val last: String get() = lines.lastOrNull { it.content is Content.Said && it.content.text.isNotEmpty() }?.let { (it.content as Content.Said).text } ?: ""

    private companion object { const val MOST = 200 }
}
