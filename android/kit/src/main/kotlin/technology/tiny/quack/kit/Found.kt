package technology.tiny.quack.kit

import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max
import kotlin.math.min

/**
 * What the dashboard looks for by name in a duck's camera, and what it found there. Only where the owner set this up, so
 * without it nothing in the app may speak of it. An empty list of words means everything.
 */
data class Found(val words: List<String> = emptyList(), val state: State = State.ok, val boxes: List<Seen> = emptyList(), val moved: Boolean = false) {
    enum class State { looking, ok, unavailable }

    /** What it found, in a few words. */
    val finding: String
        get() {
            if (state == State.unavailable) return "No answer. These are the usual boxes."
            if (state == State.looking) return "Looking…"
            if (moved) return "Looking again…"
            val seen = boxes.groupingBy { it.label }.eachCount()
            if (seen.isEmpty()) return if (words.isEmpty()) "Nothing it knows" else "Not in the picture"
            return seen.entries.joinToString(", ") { (label, count) -> if (count > 1) "$count × $label" else label }
        }

    companion object : Reads<Found> {
        /** How many letters the dashboard's own field takes. */
        const val LONGEST = 360

        override fun read(json: JSON): Found? {
            if (json.fields == null) return null
            return Found(json["words"].strings ?: emptyList(), json["state"].one<State>() ?: State.ok, json["boxes"].list(Seen) ?: emptyList(), json["moved"].bool ?: false)
        }
        /** What somebody typed, as the dashboard takes it. */
        fun words(typed: String): List<String> = typed.split(",").map { it.trim() }.filter { it.isNotEmpty() }
    }
}

/** The boxes to draw: the finder's, as long as it answers. Once the duck has moved, those are somewhere else. */
val Live.shownBoxes: List<Seen>
    get() = when {
        found == null || found.state == Found.State.unavailable -> sees
        found.moved -> emptyList()
        else -> found.boxes
    }

/** A box on its way from one look to the next. `key` stays the same for the same thing. */
data class Followed(val seen: Seen, val key: Int, val at: Double, val late: Boolean = false) {
    companion object {
        /** Something that the camera misses once stays this long, fading out. */
        const val KEEP = 1.2
        private val keys = AtomicInteger()

        /** Follows each box, so that it glides to its new place instead of jumping or blinking. */
        fun follow(last: List<Followed>, sees: List<Seen>, now: Double): List<Followed> {
            val before = last.filterTo(mutableListOf()) { now - it.at < KEEP }
            val here = sees.map { box ->
                val same = before.filter { it.seen.label == box.label && shared(it.seen.box, box.box) > 0.1 }.maxByOrNull { shared(it.seen.box, box.box) }
                before.remove(same)
                Followed(box, same?.key ?: keys.incrementAndGet(), now)
            }
            return here + before.filter { old -> here.none { shared(old.seen.box, it.seen.box) > 0.3 } }.map { it.copy(late = true) }
        }
        /** How much of two boxes is the same, 0…1. */
        private fun shared(a: List<Double>, b: List<Double>): Double {
            if (a.size != 4 || b.size != 4) return 0.0
            val both = max(0.0, min(a[2], b[2]) - max(a[0], b[0])) * max(0.0, min(a[3], b[3]) - max(a[1], b[1]))
            val all = (a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - both
            return if (all == 0.0) both else both / all
        }
    }
}
