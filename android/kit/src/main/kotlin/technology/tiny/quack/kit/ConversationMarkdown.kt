package technology.tiny.quack.kit

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Words with how they look, for `AnnotatedString` on a screen. What Swift calls an `AttributedString`. */
data class StyledText(val runs: List<Run> = emptyList()) {
    data class Run(
        val text: String,
        val bold: Boolean = false,
        val italic: Boolean = false,
        val struck: Boolean = false,
        val code: Boolean = false,
        /** A web address, or null. Never anything else: see [MarkdownBlock.web]. */
        val link: String? = null,
    )
    constructor(text: String) : this(if (text.isEmpty()) emptyList() else listOf(Run(text)))
    val text: String get() = runs.joinToString("") { it.text }
    /** The same without its first letters. */
    fun drop(letters: Int): StyledText {
        var left = letters
        return StyledText(runs.mapNotNull { run -> val n = minOf(left, run.text.length); left -= n; run.copy(text = run.text.drop(n)).takeIf { it.text.isNotEmpty() } })
    }
}

/**
 * Markdown as blocks a screen can lay out: CommonMark with tables, tick boxes, struck words and bare links, as the
 * dashboard shows it. Nothing in it loads or opens anything: a picture becomes a link, and only web links stay links.
 */
sealed class MarkdownBlock {
    data class Item(
        /** "1." or "•". */
        val mark: String,
        /** A task's tick box, or null for an ordinary item. */
        val done: Boolean?,
        val blocks: List<MarkdownBlock>,
    )
    enum class Side { left, center, right }

    data class Heading(val level: Int, val text: StyledText) : MarkdownBlock()
    data class Paragraph(val text: StyledText) : MarkdownBlock()
    data class Code(val language: String, val text: String) : MarkdownBlock()
    data class Quote(val blocks: List<MarkdownBlock>) : MarkdownBlock()
    data class Items(val items: List<Item>) : MarkdownBlock()
    data class Table(val sides: List<Side>, val header: List<StyledText>, val rows: List<List<StyledText>>) : MarkdownBlock()
    data object Rule : MarkdownBlock()

    val plain: String
        get() = when (this) {
            is Heading -> text.text
            is Paragraph -> text.text
            is Code -> text
            is Quote -> blocks.joinToString("\n") { it.plain }
            is Items -> items.joinToString(" · ") { item -> item.blocks.joinToString(" ") { it.plain } }
            is Table -> header.joinToString(" · ") { it.text }
            Rule -> ""
        }

    companion object {
        /** `growing`: more is coming, so half a bold word or link is shown as what it is about to be. */
        fun read(text: String, growing: Boolean = false): List<MarkdownBlock> = MarkdownReader.read(if (growing) closed(text) else text)

        /** The whole text as one piece, for a small screen: bold words and web links, nothing else. */
        fun line(text: String): StyledText = MarkdownWords(whole = true).read(text)

        /** The first block as plain words: the short line on a tool's card. */
        fun summary(text: String): String = read(text).firstOrNull()?.plain?.replace("\n", " ") ?: ""

        /** Only http and https: an answer must not be able to dial, or to open a screen of this app. */
        internal fun web(address: String): String? = address.takeIf { it.matches(webAddress) && it.toHttpUrlOrNull() != null }
        private val webAddress = Regex("(?i)https?://[^/\\s].*")

        private val halfLink = Regex("!?\\[[^\\]\\n]*(\\]\\([^)\\n]*)?$")
        /** Finishes what a growing text has begun, in its last paragraph. */
        internal fun closed(text: String): String {
            if (text.lines().count { it.trim(' ', '\t').startsWith("```") } % 2 != 0) return text
            val start = text.lastIndexOf("\n\n").let { if (it < 0) 0 else it + 2 }
            var tail = text.substring(start)
            // "Things:" and then a single dash is a list to come, not a heading.
            val line = tail.lastIndexOf('\n')
            if (line >= 0 && line + 1 < tail.length && tail.drop(line + 1).all { it in "-=* " }) tail = tail.take(line)
            halfLink.find(tail)?.let { half -> tail = tail.take(half.range.first) + half.value.dropWhile { it in "![" }.takeWhile { it != ']' } }
            for (mark in listOf("`", "**", "~~")) {
                if (tail.windowedCount(mark) % 2 == 0) continue
                if (tail.endsWith(mark)) tail = tail.dropLast(mark.length) else {
                    tail = tail.trimEnd()
                    // Half of a closing "**" has arrived.
                    if (mark == "**" && tail.endsWith("*") && !tail.endsWith("**")) tail = tail.dropLast(1)
                    tail += mark
                }
                // Marks inside unfinished code are only letters.
                if (mark == "`") break
            }
            return text.take(start) + tail
        }
        private fun String.windowedCount(mark: String): Int {
            var count = 0
            var at = indexOf(mark)
            while (at >= 0) { count += 1; at = indexOf(mark, at + mark.length) }
            return count
        }
    }
}
