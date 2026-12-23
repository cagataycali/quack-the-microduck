package technology.tiny.quack.kit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One voice call over `/ws/voice`, from dialling to the reason it ended. The app gives `line` its sound.
 * A lost connection is dialled again: the dashboard remembers the conversation.
 *
 * Everything here happens where [run] was called, on the phone the main thread; only the sound does not.
 */
class VoiceCall(
    val line: VoiceLine = VoiceLine(),
    private val patience: Patience = Patience(),
    /** Whether a peer is still this phone's name on the live link. */
    private val alive: (String) -> Boolean = { true },
    private val dial: () -> Dial,
) {
    sealed interface State {
        data object Connecting : State
        data object On : State
        data object Reconnecting : State
        data class Ended(val reason: String) : State
    }
    /** What to do when it is time to dial. */
    sealed interface Dial {
        /** `peer` is this phone's name on the live link; the call only lives as long as that link. */
        class Call(val peer: String, val socket: Socket) : Dial
        /** The live link is not up yet. */
        data object Wait : Dial
        class Give(val up: String) : Dial
    }
    /** Seconds. The dashboard itself gives the voice model 15 to answer. */
    data class Patience(val ready: Double = 22.0, val again: Double = 30.0, val pause: Double = 0.5, val link: Double = 3.0)

    var state by mutableStateOf<State>(State.Connecting); private set
    var captions by mutableStateOf(VoiceCaptions()); private set
    /** Called for every event, after it was taken in. */
    var onEvent: ((VoiceEvent) -> Unit)? = null

    private var socket: Socket? = null
    /** Ends the pause before the next try. */
    private var nap: CompletableDeferred<Unit>? = null

    val isOver: Boolean get() = state is State.Ended

    /** Ends the call. The first reason counts. */
    fun end(reason: String = "") {
        if (isOver) return
        state = State.Ended(reason)
        captions = captions.settle()
        line.close()
        line.speaker.flush()
        socket?.close(); socket = null
        nap?.complete(Unit)
    }

    private sealed interface Ending {
        class Said(val text: String) : Ending
        class Closed(val code: Int) : Ending
        data object Silent : Ending
        class Refused(val why: String) : Ending
    }

    /** Runs the call until it is over. */
    suspend fun run() = try { ring() } finally { end() }

    private suspend fun ring() {
        var limit = Clock.now() + patience.ready
        var met = false
        var refusal = ""
        var losses = emptyList<Double>()
        while (!isOver) {
            when (val dial = dial()) {
                is Dial.Give -> return end(dial.up)
                Dial.Wait -> {
                    if (Clock.now() > limit) return end(refusal.ifEmpty { QuackError.Unreachable.words })
                    rest(0.2)
                }
                is Dial.Call -> {
                    val ending = talk(dial.peer, dial.socket)
                    if (isOver) return
                    val wasOn = state == State.On
                    if (wasOn) {
                        met = true; refusal = ""
                        limit = Clock.now() + patience.again
                        losses = losses.filter { Clock.now() - it < 60 } + Clock.now()
                    }
                    when (ending) {
                        Ending.Silent -> return end("The dashboard did not start the call. Try again.")
                        is Ending.Refused -> return end(ending.why)
                        is Ending.Closed -> {
                            if (ending.code == 4401) return end(QuackError.SignedOut.words)
                            if (refusal.isEmpty()) refusal = if (met) "The connection was lost. Call again when you are back online." else "Could not start the call. Check your connection and try again."
                        }
                        is Ending.Said -> {
                            // The dashboard ends a call when this phone's link was renewed. It is still the same person calling.
                            val renewed = !alive(dial.peer) || "reconnected" in ending.text
                            // After a loss the old call can take a few seconds to let go of the voice.
                            if (!renewed && !(met && !wasOn)) return end(ending.text.ifEmpty { "The call ended." })
                            refusal = ending.text
                        }
                    }
                    if (Clock.now() > limit) return end(refusal)
                    if (losses.size > 3) return end("The connection keeps breaking off. Try again on a better network.")
                    if (met) state = State.Reconnecting
                    rest(patience.pause)
                }
            }
        }
    }
    private suspend fun rest(seconds: Double) {
        val nap = CompletableDeferred<Unit>().also { this.nap = it }
        withTimeoutOrNull((seconds * 1000).toLong()) { nap.await() }
    }

    private suspend fun talk(peer: String, socket: Socket): Ending = coroutineScope {
        this@VoiceCall.socket = socket
        val outbox = AudioOutbox()
        val sender = launch(Dispatchers.Default) {
            try { socket.send(SocketFrame.Text(peer)) } catch (e: CancellationException) { throw e } catch (_: Exception) { socket.close(); return@launch }
            outbox.drain(socket)
        }
        var late = false
        var answered = false
        val watch = launch {
            val start = Clock.now()
            var gone: Double? = null
            while (true) {
                delay(200)
                if (!answered && Clock.now() - start > patience.ready) { late = true; socket.close(); return@launch }
                // This socket is quiet while nobody speaks, so the live link has to notice a dead network for it.
                gone = if (alive(peer)) null else gone ?: Clock.now()
                if (gone != null && Clock.now() - gone > patience.link) { socket.close(); return@launch }
            }
        }
        try {
            var ending: Ending? = null
            while (ending == null) {
                // Sound goes straight to the speaker, without waiting for a busy screen.
                val event = withContext(Dispatchers.Default) { next(socket, outbox) } ?: continue
                if (isOver) ending = Ending.Closed(1000)
                else if (event is VoiceEvent.End) ending = Ending.Said(event.text)
                else {
                    if (event is VoiceEvent.Ready) { answered = true; state = State.On }
                    captions = captions.take(event)
                    onEvent?.invoke(event)
                }
            }
            ending
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            if (e is QuackError && e.asksFirst) Ending.Refused(e.words) else if (late) Ending.Silent else Ending.Closed((e as? SocketClosed)?.code ?: 1006)
        } finally {
            watch.cancel(); outbox.close(); sender.cancel(); line.close(); socket.close()
            if (this@VoiceCall.socket === socket) this@VoiceCall.socket = null
        }
    }
    /** Plays sound until something is said that the screen must know. */
    private suspend fun next(socket: Socket, outbox: AudioOutbox): VoiceEvent? {
        while (true) {
            when (val frame = socket.receive()) {
                is SocketFrame.Data -> line.play(frame.data)
                is SocketFrame.Text -> {
                    val event = VoiceEvent.parse(frame.text) ?: return null
                    if (event is VoiceEvent.Ready) line.open(event.input, event.output, outbox) else line.take(event)
                    return event
                }
            }
        }
    }
}
