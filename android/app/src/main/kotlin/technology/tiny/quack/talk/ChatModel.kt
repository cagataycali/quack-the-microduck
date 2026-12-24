package technology.tiny.quack.talk

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import technology.tiny.quack.camera.TagPicks
import technology.tiny.quack.kit.Channel
import technology.tiny.quack.kit.Chip
import technology.tiny.quack.kit.Conversation
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.Part
import technology.tiny.quack.kit.QuackError
import technology.tiny.quack.kit.Settings
import technology.tiny.quack.kit.Sharing
import technology.tiny.quack.kit.current
import technology.tiny.quack.kit.unasked
import technology.tiny.quack.kit.words

/**
 * The shared conversation: loads what every channel said, sends messages and streams the answer.
 * Lives in `AppModel`, so an answer goes on while other screens are open.
 */
class ChatModel internal constructor(private val home: Home) {
    constructor() : this(AppHome)

    /** What it needs from the rest of the app. Tests have their own. */
    internal interface Home {
        val scope: CoroutineScope
        val flock: Flock?
        val settings: Settings?
        suspend fun allows(sharing: Sharing): Boolean
        /** Runs `job` and stays connected until it ends, also when the person leaves the app. */
        suspend fun awake(job: suspend () -> Unit)
    }
    sealed interface Loading {
        data object Never : Loading
        data object Now : Loading
        data object Loaded : Loading
        data class Failed(val why: String) : Loading
    }

    /** What the timeline shows, oldest first. A new word of the answer does not change it; see [answer]. */
    var entries by mutableStateOf<List<Conversation.Entry>>(emptyList()); private set
    var answer by mutableStateOf<Conversation.Answer?>(null); private set
    var answering by mutableStateOf(false); private set
    var loading by mutableStateOf<Loading>(Loading.Never); private set
    /** The newest answer has a tool in it that failed, perhaps because the controls are off. */
    var stumbled by mutableStateOf(false); private set
    /** There is more to read above. */
    var more by mutableStateOf(false); private set
    /** The last answer to this phone, for the Duck tab. It stays until it is tapped away or gets old. */
    var latest by mutableStateOf<Conversation.Answer?>(null); private set
    /** The words of the suggestion that was tapped last, when they are not the ones that stood on it. */
    var asked by mutableStateOf(""); private set
    /** What is being typed, the same in the Duck tab and in Talk. */
    val field = TextFieldState()
    var draft: String
        get() = this.field.text.toString()
        set(value) = this.field.setTextAndPlaceCursorAtEnd(value)
    /** The AprilTags that the draft mentions, for the marks on the camera. Another dashboard starts a new draft, so that comes first. */
    val tags = TagPicks({ draft }) { change -> flock.let { draft = change(draft) } }
    /** Talk opens the keyboard as soon as it is shown. */
    var types by mutableStateOf(false)
    /** Goes on with what is typed. */
    fun type() { draft = draft; types = true }
    /** The next message takes along what the duck sees. */
    var picture by mutableStateOf(false)
    private var shown by mutableStateOf<Channel?>(null)
    /** Shows one channel only. */
    var only: Channel?
        get() = shown
        set(value) { if (value != shown) { shown = value; publish(); fill() } }

    private var talk = Conversation()
    private var source: Flock? = null
    private var job: Job? = null
    /** The newest number the live link has named. */
    private var seen = 0
    private var refreshing = false
    private var again = false
    private var paging = false
    private var drawing: Job? = null
    private var forgetting: Job? = null

    private val flock: Flock?
        get() {
            val now = home.flock
            if (source !== now) restart(now)
            return now
        }
    /** Another dashboard has another conversation. */
    private fun restart(flock: Flock?) {
        job?.cancel(); job = null
        source = flock; talk = Conversation(); loading = Loading.Never; latest = null; asked = ""; draft = ""; picture = false; shown = null
        refreshing = false; paging = false; seen = 0
        publish()
    }

    // Sending

    /** Sends a message to the agent. `picture` adds what the duck sees. */
    fun send(text: String, picture: Boolean = false) {
        val words = text.trim()
        val flock = flock ?: return
        if (words.isEmpty() || answering) return
        forgetting?.cancel()
        asked = ""
        talk.send(words, picture, newest = flock.lastChat)
        if (shown != Channel.chat) shown = null
        publish()
        job = home.scope.launch(start = CoroutineStart.UNDISPATCHED) { home.awake { run(words, picture, flock) } }
    }
    fun send(chip: Chip) {
        if (answering) return
        send(chip.say)
        if (chip.say != chip.label) asked = chip.say
    }
    /** Sends what is typed. */
    fun submit() {
        val text = draft
        val picture = picture
        if (answering || text.isBlank()) return
        draft = ""; this.picture = false
        send(text, picture)
    }
    /** Ends the answer. The duck itself is stopped with Stop. */
    fun cancel() { job?.cancel() }
    /** Asks again. Only a person does this: the duck may have moved already. */
    fun retry(id: String) {
        if (answering) return
        val old = talk.retry(id) ?: return
        send(old.text, old.picture)
    }
    fun dismiss(id: String) { talk.dismiss(id); publish() }
    fun dismissLatest() { latest = null }

    private suspend fun run(text: String, picture: Boolean, flock: Flock) {
        val mine = talk
        try {
            val sharing = flock.api.unasked(message = text)
            if (sharing != null && !home.allows(sharing)) {
                // The words go back to where they were typed.
                if (source === flock) mine.takeBack()?.let { draft = it.text; this.picture = it.picture }
            } else {
                flock.api.ask(text, connected(flock), picture).collect { mine.hear(it); draw() }
                currentCoroutineContext().ensureActive()
                mine.finish()
            }
        } catch (_: CancellationException) { mine.stop() } catch (e: Exception) { mine.fail(e.words) }
        withContext(NonCancellable) { if (source === flock) { publish(); refresh(); forgetLater() } }
    }
    /** This connection's name on the dashboard. After a short loss of the link the message waits for it. */
    private suspend fun connected(flock: Flock): String {
        var tries = 0
        while ((flock.peer.isEmpty() || flock.connection != Flock.Connection.open) && tries < 40) {
            if (flock.connection == Flock.Connection.signedOut) throw QuackError.SignedOut
            delay(200); tries += 1
        }
        return flock.peer.ifEmpty { throw QuackError.Unreachable }
    }
    private fun forgetLater() {
        forgetting?.cancel()
        forgetting = home.scope.launch { delay(30_000); latest = null }
    }

    // History

    /** Loads what is new. Call it when `flock.lastChat` changes and when the conversation appears. */
    fun refresh() {
        val flock = flock ?: return
        if (refreshing) { again = true; return }
        // Its numbers only rise. A lower one than before: the dashboard started over. Our own newest line says nothing
        // about that, because the history can be a moment ahead of the live link.
        if (flock.lastChat in 1..<seen && !talk.isAnswering) talk = Conversation()
        seen = flock.lastChat
        refreshing = true
        if (loading != Loading.Loaded) loading = Loading.Now
        home.scope.launch {
            do {
                again = false
                val after = talk.cursor
                val rows = try { flock.api.history(after = after) } catch (e: CancellationException) { throw e } catch (e: Exception) {
                    if (source !== flock) return@launch
                    if (loading != Loading.Loaded) loading = Loading.Failed(e.words)
                    null
                }
                if (source !== flock) return@launch
                if (rows != null) { talk.take(newer = rows, after = after); loading = Loading.Loaded }
                publish()
            } while (again)
            refreshing = false
            fill()
        }
    }
    /** Without the Talk tab in view only a message of this phone is worth a look at the history. */
    fun settle() { if (talk.isUnsettled && !answering) refresh() }
    /** Loads older lines, and goes on while a filter leaves nothing new to see. */
    fun older() {
        val flock = flock ?: return
        val first = talk.rows.firstOrNull()?.id ?: return
        if (!more || paging || loading != Loading.Loaded) return
        paging = true
        home.scope.launch {
            var before = first
            val had = entries.size
            for (page in 1..8) {
                val rows = try { flock.api.history(before = before) } catch (e: CancellationException) { throw e } catch (_: Exception) { break }
                if (source !== flock) return@launch
                talk.take(older = rows); publish()
                before = talk.rows.firstOrNull()?.id ?: 0
                if (!talk.more || entries.size >= had + (if (only == null) 1 else 12)) break
            }
            paging = false
        }
    }
    /** With a filter the newest page may hold nothing to show. */
    private fun fill() { if (only != null && entries.size < 12) older() }
    /** The newest lines are on screen, so the oldest can go. */
    fun trim() {
        if (paging || talk.rows.size <= 160) return
        talk.trim(); publish()
    }

    // To the screen

    /** Words come faster than anybody reads; twenty times a second is smooth. */
    private fun draw() {
        if (drawing?.isActive == true) return
        drawing = home.scope.launch { delay(50); publish() }
    }
    private fun publish() {
        val now = talk.answer
        entries = talk.entries(only); answer = now
        if (now != null) latest = now
        answering = talk.isAnswering
        more = talk.more
        val parts = now?.parts ?: entries.lastOrNull { it.row.channel == "chat" }?.row?.parts.orEmpty()
        stumbled = parts.any { it is Part.Tool && it.ok == false }
    }

    // What the duck sees

    /** The agent can look at a picture: a real model, and a duck with a camera. */
    fun canSee(flock: Flock): Boolean {
        val agent = home.settings?.agent ?: return false
        return agent.provider != "local" && agent.provider.isNotEmpty() && flock.calm.targets.any { it.live.camera }
    }
    val provider: String get() = home.settings?.agent?.current?.label ?: "the model"
}
