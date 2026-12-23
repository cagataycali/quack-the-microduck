package technology.tiny.quack.system

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import technology.tiny.quack.QuackApp
import technology.tiny.quack.kit.DuckActivity
import technology.tiny.quack.kit.Seldom

/**
 * The call or live session in the ongoing notification, and what keeps the app, the microphone and the link alive when
 * the person leaves. Make it on the main thread while the app is on the screen, and with `microphone` only after the
 * person allowed the microphone. It works the same without the permission for notifications; then nothing is shown.
 *
 *     val card = CallActivity(DuckActivity.Kind.call, duck.id, duck.name, "Listening", duck.battery, microphone = true)
 *     card.update("I see a door.", duck.battery, speaking = true)      as often as you like
 *     card.end("The dashboard hung up")
 */
class CallActivity(private val kind: DuckActivity.Kind, duck: String, name: String, line: String, battery: Int?, private val microphone: Boolean = false) {
    private val context: Context = QuackApp.shared
    private val scope = CoroutineScope(Dispatchers.Main.immediate)
    private var activity = DuckActivity(kind, duck, name, DuckActivity.State(DuckActivity.cut(line), battery))
    private val seldom = Seldom(activity.state)
    private var later: Job? = null
    private var ended = false

    init { Ongoing.show(context, activity, microphone) }

    /**
     * False when Android refused to keep the app running. Then the microphone falls silent as soon as Quack leaves the
     * screen, so end the call there.
     */
    val holds: Boolean get() = !ended && Ongoing.holds(kind)

    /** Words arrive many times a second. The notification gets the newest at most once a second. */
    fun update(line: String, battery: Int?, speaking: Boolean) {
        if (ended) return
        seldom.want(DuckActivity.State(DuckActivity.cut(line), battery, speaking))?.let(::show)
        if (later == null) later = seldom.later?.let { wait ->
            scope.launch {
                var next: Double? = wait
                while (next != null) { delay((next * 1000).toLong() + 1); seldom.due()?.let(::show); next = seldom.later }
                later = null
            }
        }
    }
    private fun show(state: DuckActivity.State) { activity = activity.copy(state = state); Ongoing.show(context, activity, microphone) }

    /** `reason` stays for 20 seconds. Without one it goes at once. */
    fun end(reason: String = "") {
        if (ended) return
        ended = true
        later?.cancel()
        Ongoing.end(activity, reason)
    }
}
