package technology.tiny.quack.kit

import java.time.Instant

/**
 * One timeline out of three sources: the saved history, which arrives in pages, what this phone just sent, and the
 * answer that is still being written. It decides which saved line is which, so nothing shows twice and nothing jumps.
 */
class Conversation {
    enum class Delivery {
        saved,
        /** Shown already, not yet confirmed by the dashboard. */
        sending,
        /** Never reached the dashboard. */
        failed,
        /** The answer being written. Its words are in [Conversation.answer], so a new word does not touch the list. */
        answering,
    }
    data class Entry(
        /** Stays the same when a message gets its number from the dashboard, so its view stays too. */
        val id: String,
        val row: Row,
        val delivery: Delivery = Delivery.saved,
    )
    data class Answer(
        val id: String,
        val parts: List<Part> = emptyList(),
        val state: State = State.Waiting,
        /** The dashboard has the question, so a failure means "no answer" and not "not sent". */
        val received: Boolean = false,
    ) {
        sealed interface State {
            /** Nothing has come back yet. */
            data object Waiting : State
            data object Writing : State
            data object Done : State
            /** The person ended it. */
            data object Stopped : State
            data class Failed(val why: String) : State
        }
        val text: String get() = parts.said
        val isOpen: Boolean get() = state == State.Waiting || state == State.Writing
    }
    /** What somebody wrote, to be sent again. */
    data class Message(val text: String, val picture: Boolean)

    private data class Sent(
        val key: String,
        val message: Message,
        val at: Double,
        /** The newest line when it was sent. Its own line has a higher number. */
        val after: Int,
        val answer: Answer,
        val row: Int? = null,
        val pictures: List<Part> = emptyList(),
        /** The history was read after it ended, so a missing line means that it never arrived. */
        val checked: Boolean = false,
    ) {
        val line: Row get() = Row(-1, at, "user", "operator", message.text, parts = pictures)
    }

    var rows: List<Row> = emptyList(); private set
    /** There are older lines on the dashboard. */
    var more = false; private set
    private var sent: Sent? = null
    /** Messages that never arrived, kept until the person sends them again or deletes them. */
    private var lost: List<Sent> = emptyList()
    /** Lines that were on screen before they had a number. */
    private var names: Map<Int, String> = emptyMap()
    private var serial = 0

    /** Where to continue: `api.history(after = …)`. 0 loads the latest page. */
    val cursor: Int get() = rows.lastOrNull()?.id ?: 0
    val answer: Answer? get() = sent?.answer
    val isAnswering: Boolean get() = sent?.answer?.isOpen == true
    /** Something was sent whose saved line has not been seen yet, so the history is worth asking for. */
    val isUnsettled: Boolean get() = sent != null

    // Talking

    /** Shows a message at once. `newest` is the dashboard's newest line, for when no history is loaded yet. */
    fun send(text: String, picture: Boolean = false, newest: Int = 0, at: Instant = Instant.now()) {
        if (isAnswering) return
        sent?.let { if (it.row == null && !it.answer.received) lost += it }
        serial += 1
        sent = Sent("sent-$serial", Message(text, picture), at.toEpochMilli() / 1000.0, maxOf(cursor, newest), Answer("answer-$serial"))
    }
    /** The next piece of the answer. */
    fun hear(part: Part) {
        val s = sent?.takeIf { it.answer.isOpen } ?: return
        val answer = s.answer.copy(received = true)
        sent = when {
            // The pictures at the top belong to the question: what the duck saw when it was sent.
            part is Part.Pictures && answer.parts.isEmpty() -> s.copy(pictures = s.pictures + part, answer = answer)
            part is Part.Text || part is Part.Reasoning || part is Part.Tool || part is Part.Pictures ->
                s.copy(answer = answer.copy(parts = Part.add(part, answer.parts), state = Answer.State.Writing))
            else -> s.copy(answer = answer)
        }
    }
    fun finish() = end(Answer.State.Done)
    fun stop() = end(Answer.State.Stopped)
    fun fail(why: String) = end(Answer.State.Failed(why))
    private fun end(state: Answer.State) {
        val s = sent?.takeIf { it.answer.isOpen } ?: return
        // Whatever still ran has no result now.
        val parts = s.answer.parts.map {
            if (it is Part.Tool && it.ok == null) it.copy(ok = false, text = "No result received. Check the duck before trying again.") else it
        }
        sent = s.copy(answer = s.answer.copy(parts = parts, state = state))
        settle()
    }
    /** Takes back a message to send it again: the text, and whether a picture went with it. */
    fun retry(id: String): Message? {
        sent?.let { if (!it.answer.isOpen && (it.key == id || it.answer.id == id)) { sent = null; return it.message } }
        val s = lost.firstOrNull { it.key == id } ?: return null
        lost -= s
        return s.message
    }
    /** Takes back the newest message before it left this phone, as if nobody had sent it. */
    fun takeBack(): Message? {
        val s = sent?.takeIf { it.answer.state == Answer.State.Waiting && !it.answer.received } ?: return null
        sent = null
        return s.message
    }
    /** Forgets a failure, or a message that never arrived. */
    fun dismiss(id: String) { retry(id) }

    // History

    /** Newer lines, asked for with `after`. */
    fun take(newer: List<Row>, after: Int) {
        if (!isAnswering) sent = sent?.copy(checked = true)
        if (after == 0 || newer.size >= PAGE) {
            // A full page may leave a gap behind it: start again from the newest lines.
            rows = newer; more = newer.size >= PAGE
        } else {
            val known = rows.mapTo(HashSet()) { it.id }
            val new = newer.filter { it.id !in known }
            if (new.isNotEmpty()) rows = (rows + new).sortedBy { it.id }
        }
        settle()
    }
    /** Older lines, asked for with `before`: the number of the first line. */
    fun take(older: List<Row>) {
        val first = rows.firstOrNull()?.id ?: Int.MAX_VALUE
        rows = older.filter { it.id < first } + rows
        more = older.size >= PAGE
    }
    /** Lets go of old lines while the newest ones are on screen. They load again on the way up. */
    fun trim(over: Int = 160, to: Int = 80) {
        if (rows.size <= over) return
        rows = rows.takeLast(to)
        more = true
        names = names.filterKeys { it >= rows[0].id }
    }

    /** Finds the saved lines of what was sent here, and lets them take over. */
    private fun settle() {
        var s = sent ?: return
        if (s.row == null) rows.firstOrNull { it.id > s.after && it.channel == "chat" && it.isPerson && it.text == s.message.text }?.let { mine ->
            s = s.copy(row = mine.id, answer = s.answer.copy(received = true))
            names += mine.id to s.key
            sent = s
        }
        if (s.answer.isOpen || s.row == null) return
        val saved = savedAnswer
        when (s.answer.state) {
            Answer.State.Stopped -> if (saved == null && s.answer.parts.isNotEmpty()) return
            Answer.State.Done -> if (saved == null) return
            // The dashboard answered after all, only the line to this phone broke.
            is Answer.State.Failed -> if (saved?.kind != "reply") {
                if (saved != null && saved.parts.isNotEmpty()) sent = s.copy(answer = s.answer.copy(parts = saved.parts))
                return
            }
            else -> {}
        }
        if (saved != null) names += saved.id to s.answer.id
        sent = null
    }
    /** The saved line of the answer on screen: the same words, or the line right after the question. */
    private val savedAnswer: Row?
        get() {
            val s = sent ?: return null
            val row = s.row ?: return null
            val later = rows.filter { it.id > row && it.channel == "chat" }
            val words = s.answer.text
            if (words.isNotEmpty()) later.firstOrNull { it.kind == "reply" && it.text == words }?.let { return it }
            // Somebody may say "stop" in between; that has an answer of its own.
            return later.firstOrNull()?.takeUnless { it.isPerson }
        }

    // On screen

    /** What to show, oldest first. `channel` leaves out the others. */
    fun entries(channel: Channel? = null): List<Entry> {
        val hidden = savedAnswer?.id
        val out = rows.filter { it.id != hidden && (channel == null || it.channel == channel.name) }.mapTo(ArrayList()) { Entry(names[it.id] ?: "${it.id}", it) }
        if (channel != null && channel != Channel.chat) return out
        for (s in lost) out.add(out.indexOfLast { it.row.ts <= s.at } + 1, Entry(s.key, s.line, Delivery.failed))
        val s = sent ?: return out
        if (s.row == null) {
            val delivery = when (s.answer.state) {
                is Answer.State.Failed -> if (s.answer.received) Delivery.saved else Delivery.failed
                Answer.State.Stopped -> if (s.answer.received) Delivery.saved else if (s.checked) Delivery.failed else Delivery.sending
                Answer.State.Waiting -> Delivery.sending
                Answer.State.Writing, Answer.State.Done -> Delivery.saved
            }
            out += Entry(s.key, s.line, delivery)
        }
        if (s.answer.state == Answer.State.Stopped && s.answer.parts.isEmpty()) return out
        out += Entry(s.answer.id, Row(-2, s.at, "reply", "agent", ""), Delivery.answering)
        return out
    }

    companion object {
        /** How many lines the dashboard sends at once. */
        const val PAGE = 40
    }
}

/** Only the words. */
val List<Part>.said: String get() = filterIsInstance<Part.Text>().joinToString("") { it.text }

/** What a person would copy: the words, or what the tools answered when nothing was said. */
val Row.copyText: String
    get() {
        if (isPerson) return text
        val words = parts.said.trim()
        if (words.isNotEmpty()) return words
        return parts.filterIsInstance<Part.Tool>().map { it.text }.filter { it.isNotEmpty() }.joinToString("\n\n").ifEmpty { text }
    }
