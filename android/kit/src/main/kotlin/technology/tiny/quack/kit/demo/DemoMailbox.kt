package technology.tiny.quack.kit

import kotlin.coroutines.resume
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.suspendCancellableCoroutine

/** A queue with one reader. A reader that stopped reading loses the oldest messages, as it would lose the link on a network. */
internal class DemoMailbox {
    private class Letter(val frame: SocketFrame, val state: Boolean)

    private val waiting = ArrayDeque<Letter>()
    private var reader: CancellableContinuation<SocketFrame?>? = null
    /** Why the line ended, or null while it is open. */
    var code: Int? = null
        get() = synchronized(this) { field }
        private set
    /** How many messages were thrown away since somebody last read one. */
    var missed = 0
        get() = synchronized(this) { field }
        private set

    /** False when the line has ended. A `state` takes the place of an older one. */
    fun put(frame: SocketFrame, state: Boolean = false): Boolean {
        val reader = synchronized(this) {
            if (code != null) return false
            val reader = this.reader?.takeIf { it.isActive }
            this.reader = null
            if (reader == null) {
                if (state && waiting.removeAll { it.state }) missed += 1
                waiting += Letter(frame, state)
                if (waiting.size > MOST) { waiting.removeFirst(); missed += 1 }
            }
            reader
        }
        reader?.resume(frame)
        return true
    }
    fun close(code: Int) {
        val reader = synchronized(this) {
            if (this.code == null) this.code = code
            this.reader.also { this.reader = null }
        }
        reader?.resume(null)
    }
    /** The next message, or null when the other side has ended. */
    suspend fun next(): SocketFrame? = suspendCancellableCoroutine { asks ->
        val now = synchronized(this) {
            missed = 0
            when {
                waiting.isNotEmpty() -> Result.success(waiting.removeFirst().frame)
                code != null -> Result.success(null)
                else -> { reader = asks; null }
            }
        }
        if (now != null) asks.resume(now.getOrNull())
    }

    private companion object { const val MOST = 400 }
}
