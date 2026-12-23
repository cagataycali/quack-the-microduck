package technology.tiny.quack.kit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A call through a real duck's own microphone and speaker. The dashboard runs it; this phone starts it, watches it and
 * must stay connected. What was said comes from the shared conversation.
 */
class VoiceDuckCall(val duck: String, private val flock: Flock) {
    var state by mutableStateOf<VoiceCall.State>(VoiceCall.State.Connecting); private set
    var captions by mutableStateOf(VoiceCaptions()); private set
    private var since = 0
    private var peer = ""

    val isOver: Boolean get() = state is VoiceCall.State.Ended

    /** Hangs up. The dashboard also ends the call by itself when this phone leaves. */
    fun end(reason: String = "") {
        if (isOver) return
        val asked = peer.isNotEmpty()
        state = VoiceCall.State.Ended(reason)
        // Whoever ran the call may be gone already.
        if (asked) background.launch { hangUp() }
    }
    suspend fun run(every: Double = 1.0) {
        try {
            since = flock.lastChat
            start()
            var lost = 0
            while (!isOver) {
                delay((every * 1000).toLong())
                if (isOver) return
                read()
                val info = if (flock.connection == Flock.Connection.open) attempt { flock.api.agents() } else null
                if (isOver) return
                if (info == null) { state = VoiceCall.State.Reconnecting; continue }
                val device = info.voice.devices.firstOrNull { it.slug == duck } ?: return finish("This duck has no microphone of its own any more.")
                if (device.active) { state = if (device.connected) VoiceCall.State.On else VoiceCall.State.Reconnecting; continue }
                read()
                // The live link was renewed and the dashboard hung up for it.
                if (flock.peer == peer || flock.peer.isEmpty() || lost >= 3) return finish(device.error.ifEmpty { "The call ended." })
                lost += 1
                if (isOver) return
                state = VoiceCall.State.Reconnecting
                start()
            }
        } catch (e: CancellationException) { end(); throw e } catch (e: Exception) { finish(e.words) }
    }
    private suspend fun start() {
        val name = flock.peer
        if (name.isEmpty()) throw QuackError.Unreachable
        // Hung up while the dashboard was still starting it: the answer is waited for all the same, or the call would go on
        // there, where nobody hears it and somebody pays.
        val info = withContext(NonCancellable) { try { flock.api.startDuckCall(duck, name).also { peer = name } } finally { if (isOver) hangUp() } }
        if (isOver) return
        if (info.voice.devices.firstOrNull { it.slug == duck }?.active == true) state = VoiceCall.State.On
    }
    private suspend fun hangUp() { attempt { flock.api.stopDuckCall(duck) } }
    private fun finish(reason: String) { peer = ""; if (!isOver) state = VoiceCall.State.Ended(reason) }
    /** Loads what was said since the last look. */
    private suspend fun read() {
        if (flock.lastChat <= since) return
        val rows = attempt { flock.api.history(after = since) } ?: return
        since = maxOf(since, rows.lastOrNull()?.id ?: flock.lastChat)
        val name = flock.duck(duck)?.name ?: duck
        captions = captions.take(rows.filter { it.duck == name })
    }
}

/** Null when it did not work. A cancelled job still ends. */
internal suspend fun <T> attempt(job: suspend () -> T): T? = try { job() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
