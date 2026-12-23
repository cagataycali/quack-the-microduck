package technology.tiny.quack.kit

import kotlin.math.PI

/** Why the demo dashboard will not do something, in the real dashboard's words. */
internal class DemoRefused(val text: String, val status: Int = 409) : Exception(text, null, false, false)

/** One step of a combo, read from the dashboard's own words. After `app/steps.py`. */
internal data class DemoStep(
    val kind: Kind,
    val label: String,
    val name: String = "",
    val seconds: Double = 0.0,
    val x: Double = 0.0, val y: Double = 0.0, val turn: Double = 0.0,
    /** Radians to turn; 0 turns for a time. */
    val angle: Double = 0.0,
    val yaw: Double = 0.0, val pitch: Double = 0.0, val roll: Double = 0.0, val height: Double = 0.0, val level: Double = 1.0,
    val on: Boolean = true,
) {
    @Suppress("EnumEntryName") enum class Kind { wait, head, drive, pose, mouth, light, sound, seat, express, move, go, explore, survey }
    val isTrip: Boolean get() = kind == Kind.go || kind == Kind.explore || kind == Kind.survey

    companion object {
        val head = mapOf("neck" to -90.0..60.0, "pitch" to -90.0..90.0, "yaw" to -170.0..170.0, "roll" to -25.0..25.0)
        val body = mapOf("height" to -25.0..10.0, "roll" to -15.0..15.0, "pitch" to -15.0..15.0)
        const val TOP = 0.4
        const val BACK = 0.3
        const val RATE = 1.0
        const val EXAMPLES = "curious, chirp, look left, lean right, crouch, red light, walk forward 2, turn right 90 degrees, sit, wait 1"
        val sounds = listOf("greet", "chirp", "coo", "inquire", "peck", "bwep", "wheee", "alarm")
        val lights = listOf("white", "red", "green", "blue", "yellow", "cyan", "magenta")
        private val ways = mapOf(
            "forward" to (1.0 to 0.0), "forwards" to (1.0 to 0.0), "ahead" to (1.0 to 0.0), "back" to (-1.0 to 0.0), "backward" to (-1.0 to 0.0),
            "backwards" to (-1.0 to 0.0), "left" to (0.0 to 1.0), "right" to (0.0 to -1.0),
        )
        private val heights = mapOf(
            "crouch" to -25.0, "crouch down" to -25.0, "squat" to -25.0, "get low" to -25.0, "stretch" to 10.0, "stretch up" to 10.0,
            "stand tall" to 10.0, "straighten" to 0.0, "straighten up" to 0.0, "stand straight" to 0.0,
        )
        private val leans = mapOf(
            "left" to (-1.0 to 0.0), "right" to (1.0 to 0.0), "forward" to (0.0 to 1.0), "forwards" to (0.0 to 1.0), "back" to (0.0 to -1.0),
            "backward" to (0.0 to -1.0), "backwards" to (0.0 to -1.0),
        )
        private val fillers = setOf("and", "then", "please", "now", "do", "does", "play", "act", "be", "feel", "show", "perform", "make", "say", "a", "an", "the", "some")
        private val units = setOf("", "s", "sec", "second", "seconds", "°", "deg", "degrees", "m")
        private val lamps = setOf("light", "lights", "lamp", "flashlight")
        private val switches = lamps + lights + setOf("turn", "switch", "on", "off", "the")

        fun read(text: String, faces: Map<String, DemoTrack>): DemoStep {
            val all = text.lowercase().map { if (it.isLetterOrDigit() || it in "_.°-") it else ' ' }.joinToString("").split(' ').filter { it.isNotEmpty() }
            val words = all.drop(all.dropLast(1).takeWhile { it in fillers }.size)
            val whole = words.joinToString(" ")
            if (whole.isEmpty() || whole.letters > 60) throw DemoRefused("Write short steps such as $EXAMPLES")
            var value: Double? = null
            var unit = ""
            // A number at the end belongs to the step: "walk forward 2", "turn left 90 degrees", "wait 1.5s".
            var core = words.filter { it != "for" && it != "to" && it != "the" && it != "your" }
            val at = core.indexOfLast { it.first().isDigit() }
            if (at >= 0 && at >= core.size - 2) {
                val digits = core[at].takeWhile { it.isDigit() || it == '.' }
                unit = core[at].drop(digits.length) + core.getOrElse(at + 1) { "" }
                if (unit in units) { value = digits.toDoubleOrNull(); core = core.take(at) }
            }
            fun number(usual: Double, most: Double = Double.MAX_VALUE) = value?.coerceIn(0.2, most) ?: usual
            val first = core.firstOrNull() ?: ""
            val rest = core.drop(1).joinToString(" ")

            if (first in setOf("wait", "pause", "hold", "rest") && rest.isEmpty()) return number(1.0).let { DemoStep(Kind.wait, "wait ${short(it)} s", seconds = it) }
            if (first in setOf("look", "face", "glance")) when (rest) {
                "ahead", "forward", "forwards", "center", "centre", "straight", "straight ahead" -> return DemoStep(Kind.head, "look ahead", seconds = 0.5)
                "left" -> return DemoStep(Kind.head, "look left", seconds = 0.5, yaw = number(35.0, 170.0))
                "right" -> return DemoStep(Kind.head, "look right", seconds = 0.5, yaw = -number(35.0, 170.0))
                "down" -> return DemoStep(Kind.head, "look down", seconds = 0.5, pitch = number(18.0, 90.0))
                "up" -> return DemoStep(Kind.head, "look up", seconds = 0.5, pitch = -number(18.0, 90.0))
                "all around", "around", "around room" -> return DemoStep(Kind.survey, "look all around")
            }
            if (first in setOf("turn", "spin", "rotate") && rest in setOf("", "left", "right", "around", "around left", "around right")) return turn(first, rest, value, unit)
            val way = ways[rest.ifEmpty { "forward" }]
            if (first in setOf("walk", "go", "move", "step", "waddle", "march") && way != null) {
                val s = number(2.0)
                return DemoStep(Kind.drive, "walk ${rest.ifEmpty { "forward" }} ${short(s)} s", seconds = s, x = way.first, y = way.second)
            }
            if (first in setOf("go", "walk", "head", "navigate", "return", "move", "come") && "to" in words) {
                val after = words.drop(words.indexOf("to") + 1)
                val spots = after.mapNotNull { it.trim(Char::isLetter).toDoubleOrNull() }
                if (spots.size == 2) return DemoStep(Kind.go, "go to (${spots[0].places(2)}, ${spots[1].places(2)})", x = spots[0], y = spots[1])
                val place = after.dropWhile { it in setOf("the", "your", "my") }.joinToString(" ")
                if (place.isNotEmpty()) return DemoStep(Kind.go, "go to $place", name = place)
            }
            if (first == "explore" && rest in setOf("", "room", "home", "house", "map")) return DemoStep(Kind.explore, "explore")
            if (whole == "survey" || whole == "scan the room") return DemoStep(Kind.survey, "look all around")
            val lean = leans[rest]
            if (first == "lean" && lean != null) {
                val by = number(12.0, 15.0)
                return DemoStep(Kind.pose, "lean $rest", seconds = 0.9, pitch = lean.second * by, roll = lean.first * by)
            }
            heights[whole]?.let { return DemoStep(Kind.pose, whole, seconds = 0.9, height = it) }
            if (first in setOf("open", "close", "shut") && rest in setOf("beak", "mouth", "bill")) {
                val open = first == "open"
                return DemoStep(Kind.mouth, if (open) "open beak" else "close beak", seconds = 0.4, level = if (open) 1.0 else 0.0)
            }
            if (words.any { it in lamps } && words.all { it in switches }) {
                val off = "off" in words
                val color = words.firstOrNull { it in lights } ?: ""
                return DemoStep(Kind.light, if (off) "light off" else "${color.ifEmpty { "the" }} light", name = color, seconds = 0.2, on = !off)
            }
            if (first.startsWith("whe") && first.all { it in "whe" }) return DemoStep(Kind.sound, "wheee", name = "wheee", seconds = number(1.5))
            when (whole) {
                "sit", "sit down" -> return DemoStep(Kind.seat, "sit", name = "sit")
                "stand", "stand up", "get up" -> return DemoStep(Kind.seat, "stand", name = "stand")
                in sounds -> return DemoStep(Kind.sound, whole, name = whole, seconds = 0.6)
            }
            val face = whole.replace(' ', '_').replace('-', '_')
            faces[face]?.let { return DemoStep(Kind.express, whole, name = face, seconds = it.seconds) }
            return DemoStep(Kind.move, whole, name = whole)
        }
        private fun turn(first: String, rest: String, value: Double?, unit: String): DemoStep {
            val right = rest.endsWith("right")
            val way = if (right) "right" else "left"
            var angle = (if (first == "spin") 360 else if (rest.startsWith("around")) 180 else 90) * PI / 180
            if (value != null) angle = if (unit.startsWith("°") || unit.startsWith("d") || unit.isEmpty() && value > 10) value * PI / 180 else 0.0
            val seconds = (maxOf(0.2, if (angle > 0) angle / RATE else value ?: 1.0) * 10).rounded() / 10
            return DemoStep(Kind.drive, if (angle > 0) "turn $way ${near(angle * 180 / PI)}°" else "turn $way ${short(seconds)} s", seconds = seconds, turn = if (right) -1.0 else 1.0, angle = angle)
        }
        /** "2", "1.5" or "0.25". */
        fun short(v: Double): String = if (v == v.rounded()) near(v).toString() else ((v * 100).rounded() / 100).toString()

        private val between = Regex("\\s*(?:,|;|\\n|→|>|\\bthen\\b|\\band\\b)\\s*", RegexOption.IGNORE_CASE)
        /** "look left, then chirp and wait 1" as its three steps. */
        fun split(text: String): List<String> = text.replace(between, "|").split('|').map { it.trim(' ', '.', '!', '?') }.filter { it.isNotEmpty() }

        private val endings = Regex("(?:ping|ing|ed|s)$")
        private fun parts(text: String) = text.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        fun words(text: String): Set<String> = parts(text).mapTo(mutableSetOf()) { if (it.length > 4) it.replace(endings, "") else it }

        fun find(text: String, moves: List<DemoMove>): DemoMove? {
            val plain = parts(text)
            moves.firstOrNull { parts(it.move.name) == plain || parts(it.move.label) == plain }?.let { return it }
            val wanted = words(text) - setOf("move", "trick", "a", "the", "to")
            return if (wanted.isEmpty()) null else moves.firstOrNull { words(it.move.name).containsAll(wanted) }
        }
    }
}
