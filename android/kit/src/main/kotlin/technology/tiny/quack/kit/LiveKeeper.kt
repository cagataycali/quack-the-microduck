package technology.tiny.quack.kit

import java.time.Instant

/**
 * Decides what the ongoing notification says while a duck plays a game, walks a trip or is driven, and for how long the
 * link is kept after the person left. Calls, live sessions and commands from outside show their own.
 *
 * The dashboard ends a game when its player leaves. A look at a message should not end it, so the link stays for a while
 * with a count-down in the notification. It does not stay for ever: a duck would then walk about with nobody near. A trip
 * ends by itself, so it may finish, with Stop in the notification.
 */
class LiveKeeper(private val grace: Double = GRACE, private val clock: () -> Double = Clock::now, private val now: () -> Instant = Instant::now) {
    data class Verdict(
        val card: DuckActivity?,
        /** The link has to stay open for the game. */
        val holds: Boolean,
        /** What to say about a card that just ended. "" when it needs no word. */
        val last: String = "",
    )
    private var card: DuckActivity? = null
    private var driven = Double.NEGATIVE_INFINITY
    private var left: Double? = null

    /**
     * `linked` is an open link, `driving` a thumb on the pad now, `visible` the app on the screen, and `busy` that
     * something else keeps the link anyway, such as a call. With `told` something else shows a trip already.
     */
    fun keep(linked: Boolean, targets: List<Duck>, driving: Boolean, visible: Boolean, busy: Boolean = false, told: Boolean = false): Verdict {
        val time = clock()
        if (driving) driven = time
        val player = if (linked) targets.firstOrNull { it.live.games.isNotEmpty() } else null
        if (visible || busy || player == null) left = null else if (left == null) left = time
        val rest = left?.let { it + grace - time }
        val holds = player != null && (rest == null || rest > 0)
        if (player == null) trip(if (linked && !told) targets else emptyList(), time)?.let { return it }
        // Between two pushes of the stick the card stays.
        val duck = player ?: if (linked && time - driven < PAUSE) targets.firstOrNull() else null
        if (duck == null || player != null && !holds) {
            val old = card
            card = null
            return Verdict(null, false, if (old?.kind == DuckActivity.Kind.game && (!linked || player != null) || old?.kind == DuckActivity.Kind.errand && !linked) "Quack was closed, so it ended" else "")
        }
        val kind = if (player != null) DuckActivity.Kind.game else DuckActivity.Kind.drive
        val news = DriveGame.news(duck).firstOrNull()
        val until = rest?.let { card?.state?.until ?: now().plusMillis((it * 1000).toLong()) }
        val line = when {
            until != null -> "Come back to Quack soon, or the game ends"
            kind == DuckActivity.Kind.drive -> "Driving"
            else -> listOfNotNull(news?.title, news?.detail).filter { it.isNotEmpty() }.joinToString(" · ")
        }
        val state = DuckActivity.State(line, duck.battery, until = until)
        val old = card?.takeIf { it.kind == kind && it.duck == duck.id }
        return Verdict((old?.copy(state = state) ?: DuckActivity(kind, duck.id, duck.name, state, now())).also { card = it }, player != null)
    }
    /** Several steps in a row, or a way to a place, begun on this phone. */
    private fun trip(targets: List<Duck>, time: Double): Verdict? {
        val duck = targets.firstOrNull { duck -> duck.live.control.let { it.armed && it.combo?.steps.orEmpty().let { steps -> steps.size > 1 || steps.any { step -> step.startsWith("go to ") } } } }
        val combo = duck?.live?.control?.combo
        if (duck == null || combo == null) { begun = null; return null }
        val since = begun ?: time.also { begun = it }
        val state = DuckActivity.State(combo.steps.getOrElse(combo.at) { combo.steps.last() }.titled, duck.battery, step = combo.at, steps = combo.steps.size)
        val old = card?.takeIf { it.kind == DuckActivity.Kind.errand && it.duck == duck.id }
        return Verdict((old?.copy(state = state) ?: DuckActivity(DuckActivity.Kind.errand, duck.id, duck.name, state, now())).also { card = it }, time - since < LONGEST)
    }
    private var begun: Double? = null
    companion object {
        /** Seconds a trip may go on while nobody looks. A command from outside may take as long. */
        private const val LONGEST = 300.0
        /** iPhone allows half a minute. Android allows more, enough for a short look at something else. */
        const val GRACE = 120.0
        private const val PAUSE = 20.0
    }
}
