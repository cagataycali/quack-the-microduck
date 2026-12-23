package technology.tiny.quack.system

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import technology.tiny.quack.kit.Answer
import technology.tiny.quack.kit.Order
import technology.tiny.quack.kit.Steps

/** What became of the last order from outside the app. Widgets, tiles and the small window show it. Main thread only. */
object Outcomes {
    sealed interface State {
        data object Running : State
        class Asks(val question: Steps.Question) : State
        class Done(val answer: Answer) : State
        class Failed(val why: String) : State
    }
    /** `number` tells two orders apart that are the same otherwise. */
    data class Outcome(val number: Long, val order: Order, val state: State) {
        val failed: Boolean get() = state is State.Failed
        /** One line for a widget or a tile. */
        val line: String
            get() = when (state) {
                State.Running -> if (order.kind == Order.Kind.stop) "Stopping…" else order.label() + "…"
                is State.Asks -> "Asks you first"
                is State.Done -> if (order.kind == Order.Kind.stop) "Stopped" else state.answer.text
                is State.Failed -> if (order.kind == Order.Kind.stop) "Stop did not arrive" else state.why
            }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val flow = MutableStateFlow<Outcome?>(null)
    val now: StateFlow<Outcome?> get() = flow
    private var next = System.currentTimeMillis()

    fun number(): Long = ++next
    fun tell(context: Context, outcome: Outcome) {
        // An older order that ends late does not cover a newer one.
        if ((flow.value?.number ?: 0) > outcome.number) return
        flow.value = outcome
        Board.changed(context)
        if (outcome.state is State.Running) return
        scope.launch {
            // Bad news stays longer, so that a person who looks away for a moment still finds it.
            delay(if (outcome.failed) 30_000 else 5_000)
            if (flow.value === outcome) { flow.value = null; Board.changed(context) }
        }
    }
    fun clear() { flow.value = null }
    /** Somebody looks at the answer right now, so no notification has to say it too. */
    var watched = 0L
}
