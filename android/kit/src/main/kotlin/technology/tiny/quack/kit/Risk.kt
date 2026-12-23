package technology.tiny.quack.kit

/**
 * A step may send the duck across the room by itself, or run a move that fell over in its rehearsal. A walk of a few
 * seconds, a turn or a look is what the person said, so it needs no question.
 */
fun Steps.question(before: List<String>, name: String, moves: List<Move>): Steps.Question? {
    before.firstNotNullOfOrNull { risky(it, moves) }?.let { return Steps.Question("Run it anyway?", "${it.label} fell over in its rehearsal. Keep a hand near $name.") }
    val trip = before.firstOrNull(::isTrip) ?: return null
    return Steps.Question("Is the floor clear, with no stairs or edges?", "$name will walk by itself: ${trip.trim().lowercase()}.")
}
fun Steps.question(before: List<String>, on: Duck): Steps.Question? = if (on.isReal) question(before, on.name, on.moves) else null
fun Steps.question(before: List<String>, on: Catalog.Entry): Steps.Question? = if (on.isReal) question(before, on.name, on.moves) else null

// The dashboard reads steps loosely (`app/steps.py`), so this does too. A question too many does no harm.

private val explores = Regex("explore\\b.*|survey|look all around|look around the room|scan the room")
private val trips = Regex("(?:go|walk|head|navigate|return|come|move)(?: back)? to (.+)")
private val ways = Regex("(?:the )?(?:forwards?|ahead|back|backwards?|left|right)(?: for)?(?: [\\d.]+.*)?")
private val word = Regex("[a-z0-9.\\-]*[a-z0-9]")
private val ending = Regex("(?:ping|ing|ed|s)$")
// These begin what every duck can do. Anything else is looked for among the moves, also by a part of the name.
private val basics = setOf("walk", "go", "turn", "spin", "rotate", "look", "face", "glance", "lean", "sit", "stand", "wait", "pause", "hold", "rest", "explore", "survey")
private val polite = setOf("and", "then", "please", "now", "do", "does", "play", "act", "be", "feel", "show", "perform", "make", "say", "a", "an", "the", "some")

/** "please go to the door", "explore", "look all around", but not "walk to the left 2". */
private fun isTrip(step: String): Boolean {
    val said = plainWords(step).joinToString(" ")
    if (explores.matches(said)) return true
    val where = trips.matchEntire(said)?.groupValues?.get(1) ?: return false
    return !ways.matches(where)
}
private fun risky(step: String, moves: List<Move>): Move? {
    val said = plainWords(step)
    moves.firstOrNull { words(it.name) == words(step) }?.let { exact -> return exact.takeUnless { it.trusted } }
    val first = said.firstOrNull() ?: return null
    if (first in basics) return null
    val wanted = said.map(::stem).toSet() - setOf("move", "trick", "a", "the", "to")
    if (wanted.isEmpty()) return null
    fun fits(text: String) = words(text).map(::stem).containsAll(wanted)
    moves.firstOrNull { fits(it.name) }?.let { named -> return named.takeUnless { it.trusted } }
    return moves.firstOrNull { !it.trusted && (fits(it.about) || fits(it.label)) }
}
private fun words(text: String): List<String> = word.findAll(text.lowercase()).flatMap { it.value.split("-") }.filter { it.isNotEmpty() }.toList()
/** Without the words people put before a step. */
private fun plainWords(text: String): List<String> = words(text).dropWhile { it in polite }
private fun stem(word: String): String = if (word.length > 4) word.replace(ending, "") else word
