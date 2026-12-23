package technology.tiny.quack.kit

import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** How the map is doing, in words. */
data class MapStatus(
    val kind: Kind,
    val title: String,
    /** What it means or what helps. Empty when the title says it all. */
    val detail: String = "",
) {
    enum class Kind { waiting, empty, looking, known, lost, trouble }
    private constructor(found: MapStatus) : this(found.kind, found.title, found.detail)
    constructor(duck: Duck, grid: Grid?) : this(look(duck, grid))

    companion object {
        /** The robot's own reasons for not knowing where it is. */
        private val reasons = mapOf(
            "boot" to "It has not recognised the room yet.", "carried" to "Someone carried it.", "bumped" to "It was bumped.",
            "sat" to "It just stood up.", "fell" to "It fell.", "contradiction" to "The room looks different.",
        )
        private fun look(duck: Duck, grid: Grid?): MapStatus {
            val map = duck.live.map; val seen = map?.seen; val trouble = map?.trouble; val lost = seen?.lost
            val stops = seen?.keyframes ?: grid?.keyframes?.size ?: 0
            return when {
                !duck.live.online -> MapStatus(Kind.trouble, "Offline", if (grid == null) duck.live.error else "This is the map as it was last seen.")
                trouble != null -> {
                    val age = map.age ?: 0.0
                    if (age > 3) MapStatus(Kind.trouble, "Stale", "The last reading is ${MapAge.words(age, ago = false)} old. ${trouble.titled}.")
                    else MapStatus(Kind.trouble, "No map", trouble.titled)
                }
                seen == null || grid == null -> MapStatus(Kind.waiting, "Waiting for the map")
                lost != null -> MapStatus(Kind.lost, "Lost", reasons[lost] ?: "Let it look around.")
                seen.collecting == true -> MapStatus(Kind.looking, "Looking around", stops(stops))
                !grid.hasSeen -> MapStatus(Kind.empty, "Nothing mapped yet", "${duck.name} draws its map where it stops and looks around.")
                else -> MapStatus(Kind.known, stops(stops))
            }
        }
        internal fun stops(n: Int): String = if (n == 1) "1 stop" else "$n stops"

        /** Where the duck is, or null while it does not know. Never the old place of a lost duck. */
        fun pose(duck: Duck, grid: Grid?): Pose? {
            val map = duck.live.map?.takeIf { duck.live.online && it.trouble == null } ?: return null
            return map.seen?.pose ?: if (map.seen?.lost == null) grid?.pose else null
        }
    }
}

object MapAge {
    /** "just now", "40 s ago", "5 min ago", "3 h ago". */
    fun words(seconds: Double, ago: Boolean = true): String {
        val s = max(0.0, seconds); val tail = if (ago) " ago" else ""
        return when {
            s < 5 && ago -> "just now"
            s < 90 -> "${near(s)} s$tail"
            s < 5400 -> "${near(s / 60)} min$tail"
            s < 172_800 -> "${near(s / 3600)} h$tail"
            else -> "${near(s / 86400)} days$tail"
        }
    }
    /** 1 when new, fading to 0.45 after half an hour, when the dashboard stops showing it. */
    fun strength(seconds: Double): Double = 1 - 0.55 * min(1.0, max(0.0, seconds / 1800))
}

object MapLength {
    /** "35 cm" or "1.8 m". */
    fun words(metres: Double): String =
        if (metres < 0.995) "${near(metres * 100)} cm" else if (metres < 9.95) String.format(Locale.ROOT, "%.1f m", metres) else "${near(metres)} m"
    fun ruler(metres: Double): String = if (metres < 1) "${near(metres * 100)} cm" else "${metres.toInt()} m"
    /** "1.20, −0.40", with a real minus sign. */
    fun coordinates(spot: MapSpot): String = listOf(spot.x, spot.y).joinToString(", ") { v ->
        val text = String.format(Locale.ROOT, "%.2f", abs(v))
        (if (v < 0 && text != "0.00") "−" else "") + text
    }
}

/** Going somewhere: the words the dashboard understands as a step of a combo. */
object MapTrip {
    const val explore = "explore"
    const val lookAround = "look all around"

    private fun number(v: Double): String = String.format(Locale.ROOT, "%.2f", v).let { if (it == "-0.00") "0.00" else it }
    fun step(to: MapSpot): String = "go to ${number(to.x)} ${number(to.y)}"
    /** By name when the dashboard would find just this place, so that it says the name too; otherwise by its coordinates. */
    fun step(to: Place): String {
        val name = to.name.lowercase()
        return if (plain(name)) "go to $name" else step(to.spot)
    }
    /**
     * By name, the duck stops politely short of a person or an animal. The dashboard then picks the newest sighting whose
     * name fits, unless a place's name does, so this is only for the one it would pick.
     */
    fun step(to: Sighting, among: List<Sighting>, places: List<Place>): String {
        val label = to.label.lowercase(); val stem = label.removeSuffix("s")
        val place = places.any { val n = it.name.lowercase(); label in n || n in label }
        val newest = among.filter { stem in it.label || it.label in stem }.maxByOrNull { it.last }
        return if (!place && plain(label) && newest == to) "go to $label" else step(to.spot)
    }
    private val taken = setOf("forward", "forwards", "ahead", "back", "backward", "backwards", "left", "right")
    private val spelling = Regex("^[a-z][a-z0-9_-]*( [a-z0-9_-]+)*$")
    /** Words the dashboard reads as a name, not as a direction or a number. */
    private fun plain(name: String): Boolean =
        name.length <= 40 && name !in taken && spelling.matches(name) && listOf("the ", "your ", "my ").none(name::startsWith)

    // Only agents can name places, so these are sentences for the agent.
    fun name(spot: MapSpot, name: String, duck: String): String =
        String.format(Locale.ROOT, "Name the spot at x %.2f, y %.2f on ", spot.x, spot.y) + "$duck's map “${clean(name)}”. Do not walk there."
    fun forget(place: Place, duck: String): String = "Forget the place “${place.name}” on $duck's map. Do not walk."
    /** A name as the dashboard keeps it: single spaces, at most 40 letters. */
    fun clean(name: String): String = name.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ").filter { it !in "“”\"" }.take(40)

    /** Metres of path still ahead. */
    fun length(route: List<List<Double>>): Double =
        route.filter { it.size == 2 }.map { MapSpot(it[0], it[1]) }.zipWithNext { a, b -> a.distance(b) }.sum()
}

/** The nearest thing the distance sensor sees. */
data class DepthNearest(
    val metres: Double,
    val index: Int,
    /** "ahead", "to the left, low down"… */
    val side: String,
)
/** There is a distance for every row and column. Compared without multiplying, which could be too large. */
val Depth.isWhole: Boolean get() = rows > 0 && cols > 0 && mm.size % cols == 0 && mm.size / cols == rows
/** The first value is up and to the left, as the duck sees it. */
val Depth.nearest: DepthNearest?
    get() {
        val least = mm.filterNotNull().minOrNull()?.takeIf { isWhole } ?: return null
        // A level floor fills a whole row with nearly the same distance. The middle one speaks for it, or the answer would jump about.
        val middle = (cols - 1) / 2.0
        val index = mm.indices.filter { i -> mm[i]?.let { it <= least + 30 } == true }.minBy { abs(it % cols - middle) }
        val across = (index % cols + 0.5) / cols; val down = (index / cols + 0.5) / rows
        val side = if (across < 0.3) "to the left" else if (across > 0.7) "to the right" else "ahead"
        val height = if (down < 0.3) ", high up" else if (down > 0.7) ", low down" else ""
        return DepthNearest(least / 1000, index, side + height)
    }
/** 0 far away … 1 right in front, bending so that near things stand out, as on the dashboard. */
fun Depth.Companion.nearness(mm: Double): Double = 1 - min(1.0, max(0.0, (mm - 80) / 2400)).pow(0.6)

/** How near another duck is, from how strongly it is heard. Walls and bodies change that a lot, so it is said in words. */
val Heard.nearness: String
    get() {
        val rssi = rssi ?: return "in range"
        return if (rssi >= -60) "right beside it" else if (rssi >= -70) "nearby" else if (rssi >= -80) "across the room" else "far away"
    }
/** By name when it is one of ours. */
fun Heard.name(among: List<About>, besides: String): String =
    among.firstOrNull { it.id != besides && it.beacon == id }?.name ?: String.format(Locale.ROOT, "Duck %04X", id)

/** The one duck that is shown, without reading how it is: views that only need this are not redrawn with every reading. */
val Flock.focusID: String? get() = if (about.size == 1) about[0].id else open?.let { id -> about.firstOrNull { it.id == id }?.id }
