package technology.tiny.quack.kit

import java.text.Normalizer

/** Matches what a person types against titles and their keywords. */
object Finder {
    /** How well it fits, lower is better, or null. Every word must be found somewhere; case and accents do not matter. */
    fun score(query: String, title: String, keywords: String = ""): Int? {
        val name = plain(title)
        val all = name + " " + plain(keywords)
        val words = plain(query).split(" ").filter { it.isNotEmpty() }
        if (words.isEmpty() || !words.all { it in all }) return null
        val whole = words.joinToString(" ")
        return when {
            name == whole -> 0
            name.startsWith(whole) -> 1
            words.all { word -> name.split(" ").any { it.startsWith(word) } } -> 2
            words.all { it in name } -> 3
            else -> 4
        }
    }
    private val accents = Regex("\\p{M}+")
    /** Without case, accents and the wide letters of some keyboards. */
    internal fun plain(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFKD).replace(accents, "").lowercase()
}
