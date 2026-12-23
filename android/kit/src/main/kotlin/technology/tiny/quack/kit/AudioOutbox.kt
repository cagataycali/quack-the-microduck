package technology.tiny.quack.kit

import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import okio.utf8Size

/**
 * What still has to go out over one socket, in order. Sound arrives on the hardware's thread, the network takes its time.
 * Sound is copied into pieces that are used again and again, so the hardware's thread never asks for memory here.
 */
class AudioOutbox {
    private class Piece { val data = ByteArray(VoiceLine.FRAME); var size = 0 }

    private val lock = Any()
    /** Each is a [SocketFrame] or a [Piece]. */
    private val waiting = ArrayDeque<Any>(256)
    private val spare = ArrayDeque<Piece>(256).apply { repeat(16) { add(Piece()) } }
    private var closed = false
    private val bell = Bell()

    /** Bytes that wait. The caller decides how much is too much. */
    @Volatile var bytes = 0
        private set

    /** `urgent` goes ahead of everything that waits. */
    fun put(frame: SocketFrame, urgent: Boolean = false) {
        synchronized(lock) {
            if (closed) return
            if (urgent) waiting.addFirst(frame) else waiting.addLast(frame)
            bytes += frame.bytes
        }
        bell.ring()
    }
    /** Sound, at most [VoiceLine.FRAME] bytes at once. The caller may use `sound` again at once. */
    fun put(sound: ByteArray, from: Int, count: Int) {
        synchronized(lock) {
            if (closed) return
            // Only a network that falls behind needs more pieces than before.
            val piece = spare.removeLastOrNull() ?: Piece()
            sound.copyInto(piece.data, 0, from, from + count)
            piece.size = count
            waiting.addLast(piece)
            bytes += count
        }
        bell.ring()
    }
    /** The next frame, or null once it is closed. For one reader. */
    suspend fun next(): SocketFrame? {
        while (true) {
            synchronized(lock) {
                if (closed) return null
                when (val first = waiting.removeFirstOrNull()) {
                    null -> {}
                    is Piece -> {
                        spare.addLast(first)
                        bytes -= first.size
                        return SocketFrame.Data(first.data.copyOf(first.size))
                    }
                    else -> return (first as SocketFrame).also { bytes -= it.bytes }
                }
            }
            bell.wait()
        }
    }
    fun close() {
        synchronized(lock) { closed = true; waiting.clear(); bytes = 0 }
        bell.ring()
    }
    /** Sends everything over the socket until one of them closes. */
    internal suspend fun drain(into: Socket) {
        while (true) {
            val frame = next() ?: return
            try { into.send(frame) } catch (e: CancellationException) { throw e } catch (_: Exception) { into.close(); return }
        }
    }
}

internal val SocketFrame.bytes: Int
    get() = when (this) { is SocketFrame.Text -> text.utf8Size().toInt(); is SocketFrame.Data -> data.size }

/**
 * Wakes the one coroutine that waits. Whoever rings neither waits for a lock nor asks for memory, so the threads of the
 * hardware may. It can also wake for nothing: look again what there is, then [wait] again.
 */
internal class Bell {
    /** Null, the one who waits, or [RUNG]. */
    private val state = AtomicReference<Any?>()

    fun ring() {
        while (true) {
            val now = state.get()
            if (now === RUNG) return
            if (now == null) { if (state.compareAndSet(null, RUNG)) return else continue }
            if (!state.compareAndSet(now, null)) continue
            @Suppress("UNCHECKED_CAST")
            (now as CancellableContinuation<Unit>).resume(Unit)
            return
        }
    }
    suspend fun wait() {
        if (state.compareAndSet(RUNG, null)) return
        suspendCancellableCoroutine { me ->
            // It rang in between, or somebody who was cancelled still stands here.
            if (!state.compareAndSet(null, me)) { state.set(null); me.resume(Unit) }
        }
    }
    private companion object { val RUNG = Any() }
}
