package technology.tiny.quack.kit

/**
 * What is being said, added to what was typed before. The recognizer sends each sentence again and again as it grows,
 * and after a pause it starts over, sometimes without saying so.
 */
class DictatedText(private val typed: String = "") {
    private var settled = ""
    private var growing = ""

    /** `final`: these words will not change any more. */
    fun hear(words: String, final: Boolean = false) {
        val new = words.trim()
        if (startsOver(new)) settled = join(settled, growing)
        // An empty last message only ends the sentence.
        if (new.isNotEmpty() || !final) growing = new
        if (final) { settled = join(settled, growing); growing = "" }
    }
    val text: String get() = join(join(typed, settled), growing)

    private fun startsOver(words: String): Boolean {
        if (growing.isEmpty() || words.isEmpty()) return false
        val old = growing.split(" ").filter { it.isNotEmpty() }
        val new = words.split(" ").filter { it.isNotEmpty() }
        // A correction changes a word; a new sentence is much shorter and begins with another word.
        return new.size * 2 <= old.size && old[0].lowercase() != new[0].lowercase()
    }
    private fun join(a: String, b: String): String = if (a.isEmpty() || b.isEmpty()) a + b else if (a.last().isWhitespace()) a + b else "$a $b"
}
