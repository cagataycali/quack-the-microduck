package technology.tiny.quack.kit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay

/** A suggestion above the ask bar. A tap sends `say` as if the person had typed it. */
data class Chip(val label: String, val say: String = label) {
    companion object : Reads<Chip> {
        override fun read(json: JSON): Chip? {
            val label = json["label"].string?.ifEmpty { null } ?: return null
            return Chip(label, json["say"].string?.ifEmpty { null } ?: label)
        }
    }
}

/**
 * What the agents suggest while they work, for the whole flock and for each duck. Empty with a dashboard that is older
 * than this, and until an agent has suggested something.
 */
data class Chips(val all: List<Chip> = emptyList(), val ducks: Map<String, List<Chip>> = emptyMap()) {
    /** Those for the duck that is asked, or for the flock when there are several. */
    fun suggested(duck: String?): List<Chip> = duck?.let(ducks::get).orEmpty().ifEmpty { all }

    /** Reads what makes sense and leaves out the rest: the words come from a model. */
    companion object : Reads<Chips> {
        private val some = Reads { it.list(Chip)?.distinct() }
        override fun read(json: JSON): Chips = Chips(json["all"].read(some).orEmpty(), json["ducks"].dictionary(some).orEmpty())
    }
}

/** The one duck that is meant: the one that is open, or the only one that is not left out. */
val Flockmates.chosen: String? get() = targets.singleOrNull()?.id

/** Takes the suggestions away, those of a duck and of the flock, or only the flock's. Everybody sees that. */
suspend fun API.clearChips(duck: String?) { call("DELETE", "/api/chips", JSON, query = if (duck == null) emptyMap() else mapOf("duck" to duck)) }

/**
 * The suggestions as they stand on the screen. New ones wait while somebody is about to take one.
 *
 * @param linger seconds in which a lifted finger may still tap, or come back
 * @param settle seconds in which a tap may have been on its way to an old suggestion, and must not send the new one
 */
class SteadyChips(private val scope: CoroutineScope, private val linger: Double = 0.3, val settle: Double = 0.4) {
    /** `menu`: here it hangs on its chip and would go with it. */
    enum class Hand { finger, scroll, keyboard, menu }

    /** Null before the first ones have come. */
    var shown by mutableStateOf<List<Chip>?>(null); private set
    private var next: List<Chip>? = null
    private val hands = mutableSetOf<Hand>()
    private var changed: Double? = null
    private var letting: Job? = null

    fun offer(chips: List<Chip>) {
        if (shown == null) { shown = chips; return }
        next = chips.takeIf { it != shown }
        show()
    }
    fun hold(hand: Hand, on: Boolean) {
        letting?.cancel(); letting = null
        if (on) { hands += hand; return }
        if (!hands.remove(hand) && next == null || hands.isNotEmpty()) return
        letting = scope.begin({ letting = it }) { delay((linger * 1000).toLong()); letting = null; show() }
    }
    /** A tap now was meant for what stands there. */
    val isReady: Boolean get() = changed.let { it == null || Clock.now() - it >= settle }

    private fun show() {
        if (hands.isNotEmpty() || letting != null) return
        shown = next ?: return
        next = null; changed = Clock.now()
    }
}
