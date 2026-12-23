package technology.tiny.quack.kit

import java.time.Instant

/** What the ongoing notification shows while a call, a live session, a game, a drive or an errand runs. */
data class DuckActivity(
    val kind: Kind,
    /** The duck's id. */
    val duck: String,
    val name: String,
    val state: State,
    val started: Instant = Instant.now(),
) {
    /** In the order of what matters most: the first one that runs is the one that holds the app. */
    enum class Kind(
        val title: String,
        /** As in `symbol(…)`. */
        val symbol: String,
        /** A drive and an errand only stop. The others end. */
        val button: String,
        /** The screen it belongs to, as in `quack://open/<screen>`. */
        val screen: String,
    ) {
        call("Voice call", "waveform", "End", "call"),
        live("Live session", "eye.fill", "End", "live"),
        errand("On an errand", "figure.walk.motion", "Stop", "duck"),
        game("Playing", "gamecontroller", "End game", "drive"),
        drive("Driving", "car.fill", "Stop", "drive");

        val onlyStops: Boolean get() = button == "Stop"
        companion object { fun named(name: String?): Kind? = entries.firstOrNull { it.name == name } }
    }
    data class State(
        /** One short line: what the duck said or does now. */
        val line: String,
        val battery: Int? = null,
        val speaking: Boolean = false,
        /** The step under way, counted from 0, and how many there are. */
        val step: Int = 0,
        val steps: Int = 0,
        /** When it ends by itself unless the person comes back. */
        val until: Instant? = null,
    )

    /** "Voice call · 86%" */
    val about: String get() = listOfNotNull(if (state.speaking) "Speaking" else kind.title, state.battery?.let { "$it%" }).joinToString(" · ")
    /** The few letters beside the clock of the phone, from Android 16 on. */
    val short: String get() = if (state.steps > 1) "${(state.step + 1).coerceIn(1, state.steps)}/${state.steps}" else ""

    /** How a trip ended, as far as this phone saw it: nobody says whether the last step went well. */
    val over: String get() = if (state.step >= state.steps - 1) "Finished: ${state.line.lowercase()}." else "Ended at step ${state.step + 1} of ${state.steps}: ${state.line.lowercase()}."

    companion object {
        /** The newest words matter, and a notification has room for a few lines. */
        fun cut(line: String): String = if (line.length <= 180) line else "…" + line.takeLast(179)
    }
}

/**
 * Lets a stream of changes through at most once a second, and never forgets the last one.
 * `now` gives back what to show at once, or null; `later` tells how many seconds from now to ask again.
 */
class Seldom<T : Any>(first: T, private val pause: Double = 1.0, private val clock: () -> Double = Clock::now) {
    private var shown = first
    private var wanted = first
    private var next = clock() + pause

    fun want(new: T): T? { wanted = new; return due() }
    fun due(): T? {
        if (wanted == shown || clock() < next) return null
        shown = wanted; next = clock() + pause
        return shown
    }
    /** Null when nothing waits. */
    val later: Double? get() = if (wanted == shown) null else maxOf(0.0, next - clock())
}
