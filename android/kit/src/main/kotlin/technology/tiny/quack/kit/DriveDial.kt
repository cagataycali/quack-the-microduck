package technology.tiny.quack.kit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay

/**
 * Sends what a slider or stick asks for: at most one update in 70 ms, one at a time, and always the last.
 * While it is held, and a moment after, it shows what the person asked; then what the duck really does.
 * Use it on the dispatcher of `scope`.
 */
class DriveDial<Value : Any>(
    private val scope: CoroutineScope,
    private val every: Duration = 70.milliseconds,
    private val linger: Duration = 650.milliseconds,
    private val failed: (Exception) -> Unit = {},
    private val send: suspend (Value) -> Unit,
) {
    /** What the person asks for now, or null. */
    var held by mutableStateOf<Value?>(null); private set
    private var next: Value? = null
    private var pump: Job? = null
    private var rest: Job? = null
    /** How it waits. Tests turn the clock by hand. */
    internal var wait: suspend (Duration) -> Unit = { delay(it) }

    fun change(value: Value) {
        held = value; next = value
        rest?.cancel()
        scope.begin({ rest = it }) { wait(linger); held = null }
        if (pump != null) return
        scope.begin({ pump = it }) {
            while (true) {
                val value = next ?: break
                next = null
                try { send(value) } catch (e: CancellationException) { throw e } catch (e: Exception) {
                    // One message for the whole gesture. The next touch tries again.
                    next = null; held = null; failed(e)
                }
                wait(every)
            }
            pump = null
        }
    }
    /** Forgets what was asked, for example when the controls are switched off. */
    fun drop() {
        pump?.cancel(); pump = null
        rest?.cancel(); rest = null
        next = null; held = null
    }
}
