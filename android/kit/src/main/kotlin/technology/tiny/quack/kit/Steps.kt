package technology.tiny.quack.kit

import java.util.Locale
import kotlin.math.abs

/** Steps in the dashboard's own words (`app/steps.py`), from what a person asked for. */
object Steps {
    // The dashboard walks as long as it is told. Nobody may be watching when a shortcut asks, so a walk stays short.
    /** Seconds. */
    val walk = 0.5..10.0
    /** Degrees. */
    val turn = 10.0..360.0

    /** `way` is forward, backward, left or right. Metres win over seconds, and without either it is a few steps. */
    fun walk(way: String, seconds: Double? = null, metres: Double? = null, speed: Double): String {
        // Backward and sideways the dashboard walks at three quarters of its speed forward.
        val pace = maxOf(0.05, if (way == "forward") speed else speed * 0.75)
        val time = metres?.let { abs(it) / pace } ?: seconds ?: 2.0
        return "walk $way ${plain(if (time.isFinite()) time.coerceIn(walk) else 2.0)}"
    }
    /** The longest distance a walk may ask for. */
    fun reach(way: String, speed: Double): Double = walk.endInclusive * if (way == "forward") speed else speed * 0.75
    fun turn(way: String, degrees: Double? = null): String = "turn $way ${plain((degrees ?: 90.0).coerceIn(turn))} degrees"
    fun look(way: String, degrees: Double? = null): String = if (way == "ahead" || degrees == null || degrees <= 0) "look $way" else "look $way ${plain(degrees)} degrees"
    /** By name when the dashboard can read the name, so a place that moved is still found; else by where it was. */
    fun go(to: Place): String {
        val name = to.name.lowercase()
        val readable = readableName.matches(name) && name !in setOf("left", "right", "back", "forward", "backward", "ahead")
        return if (readable) "go to $name" else String.format(Locale.ROOT, "go to %.2f %.2f", to.x, to.y)
    }
    private val readableName = Regex("[a-z][a-z0-9_ \\-]{0,39}")
    /** "walk forward 2, look left and then chirp" → three steps. */
    fun split(text: String): List<String> =
        text.replace(between, ",").split(",").map { it.trim(' ', '.', '!') }.filter { it.isNotEmpty() }
    private val between = Regex("\\s*(?:,|;|\\n|→|>|\\bthen\\b|\\band\\b)\\s*", RegexOption.IGNORE_CASE)
    private fun plain(v: Double): String = if (v == v.rounded()) near(v).toString() else String.format(Locale.ROOT, "%.1f", v)

    /** Something a person has to agree to before a real duck does it. Thrown where nobody was asked yet. */
    data class Question(
        /** "Is the floor clear?" */
        val title: String,
        /** What will happen. */
        val text: String,
    ) : Exception("$text $title")
}
