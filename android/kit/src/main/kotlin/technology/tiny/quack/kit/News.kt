package technology.tiny.quack.kit

import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** How old a widget's news is. A widget is redrawn rarely, so it says when it heard something and never pretends to be live. */
data class Age(val minutes: Int) {
    constructor(date: Instant, now: Instant = Instant.now()) : this(maxOf(0, Duration.between(date, now).toMinutes().toInt()))
    /** Too old to say how a duck is. */
    val isStale: Boolean get() = minutes >= 45
    val text: String
        get() = when {
            minutes < 2 -> "Just now"
            minutes < 60 -> "$minutes min ago"
            minutes < 1440 -> "${minutes / 60} h ago"
            minutes < 2880 -> "Yesterday"
            else -> "${minutes / 1440} days ago"
        }

    companion object {
        /**
         * The time of day, for a widget: "5 min ago" would soon be wrong, because Android draws a widget again only when
         * it is told to. `clock` writes a time in the way this phone does.
         */
        fun stamp(date: Instant, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault(), clock: (Instant) -> String): String =
            when (val days = ChronoUnit.DAYS.between(date.atZone(zone).toLocalDate(), now.atZone(zone).toLocalDate())) {
                0L -> clock(date)
                1L -> "Yesterday"
                else -> if (days > 1) "$days days ago" else clock(date)
            }
    }
}

/** Where widgets and tiles get their news: the dashboard when it answers, else what was known last, with its true age. */
object News {
    /** Null when nothing was ever known. `fresh` seconds old is new enough: several widgets are redrawn together, and one question will do. */
    suspend fun load(fresh: Double = 20.0, now: Instant = Instant.now()): Glance? {
        val api = maybe { Remote.api() } ?: return null
        val old = Glance.saved()
        if (old != null && Duration.between(old.date, now).toMillis() / 1000.0 in 0.0..<fresh) return old
        val home = home()
        val new = maybe { Glance.load(api) }?.takeIf { it.birds.isNotEmpty() || old == null } ?: return old
        // Forgotten while the question was under way: nothing of that dashboard may be kept.
        if (home() != home) return null
        new.save()
        return new
    }
    private suspend fun home() = withContext(Dispatchers.Default) { Vault.load()?.url }
    /** The wanted duck, else the one last shown in the app. A wanted one that is gone is not replaced by another. */
    fun bird(wanted: String?, glance: Glance?, last: String? = Vault.defaults["lastDuck"]): Glance.Bird? {
        val birds = glance?.birds ?: return null
        if (wanted != null) return birds.firstOrNull { it.id == wanted }
        return birds.firstOrNull { it.id == last } ?: birds.firstOrNull()
    }
    /** What the list of widgets shows to somebody who has not paired yet. */
    val example: Glance
        get() = Glance("Quack", birds = listOf(
            Glance.Bird("example", "Pip", Shell.sky, isReal = true, online = true, battery = 86, mood = "Ready", warn = false, doing = "", thinker = false, call = false),
        ))
}

/** One line about how it is now. */
val Glance.Bird.status: String get() = if (!online) "Offline" else doing.ifEmpty { mood }
/** "Pip is fine: ready, battery 86 percent." */
val Glance.Bird.sentence: String
    get() {
        if (!online) return "$name is offline."
        val how = when {
            doing.isNotEmpty() -> "$name is busy: ${doing.lowercase()}"
            warn -> "$name: ${mood.lowercase()}"
            else -> "$name is fine: ${mood.lowercase()}"
        }
        return listOfNotNull(how, battery?.let { "battery $it percent" }, "the Thinker is on".takeIf { thinker }).joinToString(", ") + "."
    }
/** The same duck without the small changes, such as a percent of battery or a step of a combination: what a person would notice. */
val Glance.Bird.rough: Glance.Bird get() = copy(battery = battery?.let { it / 10 * 10 }, doing = if (doing.isEmpty()) "" else "busy")
