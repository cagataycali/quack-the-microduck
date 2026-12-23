package technology.tiny.quack.kit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * One live session with the Thinker over `/ws/thinker`: sound and pictures go out, gestures and lines come back.
 * It is never dialled again by itself, because every turn costs money and moves the duck.
 */
class LiveSessionLink(
    /**
     * The newest picture of the phone's camera as a JPEG of at most so many bytes. Null when there is none. It is only
     * given for a simulated duck, which sees through this phone, and is called away from the main thread.
     */
    private val picture: ((limit: Int) -> ByteArray?)? = null,
) {
    sealed interface State {
        data object Connecting : State
        data object On : State
        data class Ended(val reason: String) : State
    }
    sealed interface Doing {
        data object Watching : Doing
        data object Thinking : Doing
        data class Waiting(val until: Instant) : Doing
        data object Late : Doing
    }

    var state by mutableStateOf<State>(State.Connecting); private set
    var doing by mutableStateOf<Doing>(Doing.Watching); private set
    /** The newest last. */
    var reactions by mutableStateOf<List<LiveSessionReaction>>(emptyList()); private set
    var turn by mutableStateOf(0); private set
    /** The duck listens through its own microphone. Null until the dashboard said so. */
    var duckListens by mutableStateOf<Boolean?>(null); private set

    private val ears = Ears()
    private var socket: Socket? = null
    /** Opens this phone's microphone, once the dashboard asks for it. Throws with the reason when it cannot. */
    var openMicrophone: (suspend () -> Unit)? = null
    /** Whether this phone may still say that a person is there. */
    var isPresent: () -> Boolean = { true }

    val isOver: Boolean get() = state is State.Ended
    val reaction: LiveSessionReaction? get() = reactions.lastOrNull()
    /** How loud the phone's microphone is, 0…1. */
    val level: Float get() = ears.level

    /** Ends the session. The first reason counts. */
    fun end(reason: String = "") {
        if (isOver) return
        state = State.Ended(reason)
        ears.close()
        socket?.close(); socket = null
    }
    /** Sound of this phone's microphone, from any one thread. */
    fun hear(samples: FloatArray, rate: Double, count: Int = samples.size) = ears.hear(samples, rate, count)

    /** Runs the session until it is over. */
    suspend fun run(start: LiveSessionStart, over: Socket) {
        val socket = over
        if (isOver) return socket.close()
        this.socket = socket
        val outbox = AudioOutbox()
        outbox.put(SocketFrame.Text(start.json.line))
        try {
            coroutineScope {
                launch(Dispatchers.Default) { outbox.drain(socket) }
                launch {
                    delay(PATIENCE)
                    if (state == State.Connecting) end(
                        if (duckListens == false && !ears.heard) "No sound arrives from the microphone. Try again."
                        else "Could not connect to the dashboard. Start the live session again.",
                    )
                }
                try { listen(socket, outbox) } finally { coroutineContext.cancelChildren() }
            }
        } catch (e: CancellationException) { end(); throw e } catch (closed: SocketClosed) {
            when (closed.code) {
                4401 -> end(QuackError.SignedOut.words)
                1009 -> end("The picture or sound was too large for the dashboard. Try again.")
                else -> end(if (state == State.On) "The live session broke off. Check your connection and start again." else "Could not start the live session. Check your connection and try again.")
            }
        } catch (e: Exception) { end(e.words) } finally { outbox.close(); ears.close(); socket.close() }
    }
    private suspend fun CoroutineScope.listen(socket: Socket, outbox: AudioOutbox) {
        while (!isOver) {
            val text = (socket.receive() as? SocketFrame.Text)?.text ?: continue
            val event = LiveSessionEvent.parse(text) ?: continue
            if (isOver) return
            when (event) {
                is LiveSessionEvent.Ready -> begin(event, outbox)
                is LiveSessionEvent.Thinking -> { turn = event.turn; doing = Doing.Thinking }
                is LiveSessionEvent.Confirm -> if (isPresent()) outbox.put(SocketFrame.Text(event.id), urgent = true)
                is LiveSessionEvent.Reaction -> {
                    reactions = (reactions + event.reaction).takeLast(50)
                    doing = if (event.reaction.analyzing) Doing.Thinking else Doing.Watching
                }
                is LiveSessionEvent.Retry -> doing = Doing.Waiting(Instant.now().plusMillis((event.seconds.coerceIn(0.0, 86_400.0) * 1000).toLong()))
                LiveSessionEvent.Stale -> doing = Doing.Late
                is LiveSessionEvent.End -> end(event.text.ifEmpty { "The live session ended." })
                is LiveSessionEvent.Other -> {}
            }
        }
    }
    private suspend fun CoroutineScope.begin(ready: LiveSessionEvent.Ready, outbox: AudioOutbox) {
        duckListens = ready.duckListens
        ears.open(ready)
        val here = this
        launch(Dispatchers.Default) {
            while (true) {
                val sound = ears.next() ?: return@launch
                val jpeg = picture?.invoke(ready.picture)
                // Without a picture the simulated duck saw nothing: skip it, as when the encoder is late.
                if (picture != null && jpeg == null) continue
                for (message in LiveSessionPacker.messages(sound, jpeg ?: ByteArray(0), ready.chunk)) outbox.put(SocketFrame.Data(message))
                if (outbox.bytes > MOST) { here.launch { end("The connection is too slow for a live session.") }; return@launch }
            }
        }
        if (ready.duckListens) {
            // The dashboard takes its pace from these packets, even when the sound in them is not used.
            val silence = ByteArray(ready.soundBytes)
            launch(Dispatchers.Default) {
                var next = Clock.now()
                while (true) {
                    ears.put(silence)
                    next = maxOf(next + 1.0 / ready.fps, Clock.now())
                    delay(((next - Clock.now()) * 1000).toLong())
                }
            }
        } else openMicrophone?.invoke()
        if (!isOver) state = State.On
    }

    /** The part that belongs to the microphone's thread. */
    private class Ears {
        private val lock = Any()
        private var packer: LiveSessionPacker? = null
        /** One packet at a time: when a picture takes longer than its turn, the next packet is skipped. */
        private var newest = ByteArray(0)
        private var full = false
        private var over = false
        private val bell = Bell()
        @Volatile var level = 0f; private set
        @Volatile var heard = false; private set

        fun open(ready: LiveSessionEvent.Ready) {
            synchronized(lock) {
                if (over) return
                newest = ByteArray(ready.soundBytes); full = false
                packer = LiveSessionPacker(ready) { keep(it) }
            }
        }
        fun hear(samples: FloatArray, rate: Double, count: Int) {
            if (count <= 0 || rate <= 0) return
            heard = true
            val now = AudioPCM.level(samples, count)
            synchronized(lock) { if (!over) { level = now; packer?.add(samples, rate, count) } }
            if (full) bell.ring()
        }
        fun put(sound: ByteArray) { synchronized(lock) { if (packer != null) keep(sound) }; bell.ring() }
        private fun keep(sound: ByteArray) { sound.copyInto(newest); full = true }
        /** The sound of the newest packet, or null once it is closed. For one reader. */
        suspend fun next(): ByteArray? {
            while (true) {
                synchronized(lock) {
                    if (packer == null) return null
                    if (full) { full = false; return newest.copyOf() }
                }
                bell.wait()
            }
        }
        fun close() { synchronized(lock) { over = true; packer = null; full = false; level = 0f }; bell.ring() }
    }
    private companion object {
        /** Milliseconds until it counts as failed. */
        const val PATIENCE = 15_000L
        /** More than this waiting means the network cannot follow. */
        const val MOST = 512 shl 10
    }
}
