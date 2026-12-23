package technology.tiny.quack.kit

import java.time.Instant
import kotlinx.coroutines.withTimeoutOrNull

/** What the watch face and the tile know of one duck, and the words for it. */
data class WristFace(
    val bird: Glance.Bird?,
    /** When the duck was last heard of. */
    val seen: Instant?,
    val paired: Boolean = true,
    val now: Instant = Instant.now(),
) {
    /** Nothing may wake Quack for hours. Then the face says so instead of showing an old number as new. */
    val stale: Boolean get() = seen == null || now.epochSecond - seen.epochSecond > 3 * HOUR
    val dim: Boolean get() = stale || bird?.online != true
    val needsHelp: Boolean get() = !dim && bird?.warn == true
    val battery: Int? get() = if (dim) null else bird?.battery
    /** What it does, else how it is, or how long ago anybody knew. */
    val mood: String
        get() = when {
            bird == null -> ""
            stale -> seen?.let { "Seen ${ago((now.epochSecond - it.epochSecond) / HOUR)}" } ?: "Not seen yet"
            !bird.online || bird.doing.isEmpty() -> bird.mood
            else -> bird.doing
        }
    val line: String get() = if (bird == null || dim) short else listOfNotNull(bird.name, battery?.let { "$it%" }, mood).joinToString(" ")
    val short: String
        get() = when {
            bird == null -> if (paired) "No ducks yet" else "Open Quack on your phone"
            dim -> "${bird.name} ${if (stale) "not seen" else "offline"}"
            else -> listOfNotNull(bird.name, battery?.let { "$it%" }).joinToString(" ")
        }
    val spoken: String get() = if (bird == null) short else listOfNotNull(bird.name, mood, battery?.let { "battery $it percent" }).joinToString(", ")

    companion object {
        private const val HOUR = 3600L
        private fun ago(hours: Long) = if (hours < 48) "$hours hr. ago" else "${hours / 24} days ago"

        /** For the gallery of complications, before a duck is known. */
        val sample: WristFace
            get() = WristFace(Glance.Bird("duck", "Duck", Shell.cream, isReal = true, online = true, battery = 86, mood = "Ready", warn = false, doing = "", thinker = false, call = false), Instant.now())

        /** `duck` is one that somebody chose for this place, null the one last used. */
        fun of(glance: Glance?, duck: String? = null): WristFace {
            val birds = glance?.birds.orEmpty()
            val last = Vault.defaults["lastDuck"]
            val bird = if (duck != null) birds.firstOrNull { it.id == duck } else birds.firstOrNull { it.id == last } ?: birds.firstOrNull()
            return WristFace(bird, glance?.date, paired = Vault.load() != null)
        }
        /** What the app or the phone saved a moment ago, else the dashboard's own answer over HTTPS. */
        suspend fun news(transport: Transport? = null): Glance? {
            val saved = Glance.saved()
            val dashboard = Vault.load() ?: return saved
            if (saved != null && Instant.now().epochSecond - saved.date.epochSecond < 60) return saved
            val new = maybe { withTimeoutOrNull(8000) { Glance.load(if (transport == null) API(dashboard) else API(dashboard, transport)) } }
            // Another dashboard may have been paired in the meantime.
            if (new == null || new.birds.isEmpty() || Vault.load() != dashboard) return saved
            new.save()
            return new
        }
    }
}
