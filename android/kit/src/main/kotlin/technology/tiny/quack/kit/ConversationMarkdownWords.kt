package technology.tiny.quack.kit

/**
 * Bold, italic, struck and code words and links inside a paragraph, by CommonMark's rules: links bind tighter than
 * stars, and stars only count beside a word.
 */
internal class MarkdownWords(
    /** Addresses given further down, as in "[1]: https://…". */
    private val links: Map<String, String> = emptyMap(),
    /** Nothing sorts the text into blocks before: spaces stay, and a picture is only its words and no link. */
    private val whole: Boolean = false,
) {
    /** Words, or a row of stars that may still turn out to be a mark. */
    private class Piece(var run: StyledText.Run, var opens: Boolean = false, var closes: Boolean = false) {
        val sign: Char = run.text[0]
        val length: Int = run.text.length
        var left: Int = length
        val isMark: Boolean get() = opens || closes
    }

    fun read(text: String): StyledText {
        val out = ArrayList<StyledText.Run>()
        for (piece in pieces(text, null, 0)) {
            val run = piece.run
            val last = out.lastOrNull()
            if (last != null && last.copy(text = "") == run.copy(text = "")) out[out.size - 1] = last.copy(text = last.text + run.text) else if (run.text.isNotEmpty()) out += run
        }
        if (whole) return StyledText(out)
        // The spaces around it say nothing.
        while (out.isNotEmpty() && out[0].text.isBlank()) out.removeAt(0)
        while (out.isNotEmpty() && out.last().text.isBlank()) out.removeAt(out.size - 1)
        if (out.isNotEmpty()) { out[0] = out[0].copy(text = out[0].text.trimStart()); out[out.size - 1] = out.last().let { it.copy(text = it.text.trimEnd()) } }
        return StyledText(out)
    }

    private fun pieces(text: String, link: String?, depth: Int): List<Piece> {
        val out = ArrayList<Piece>()
        val plain = StringBuilder()
        fun flush() { if (plain.isNotEmpty()) { out += Piece(StyledText.Run(plain.toString(), link = link)); plain.clear() } }
        fun add(run: StyledText.Run) { flush(); if (run.text.isNotEmpty()) out += Piece(run) }
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                c == '\\' && i + 1 < text.length && (text[i + 1] == '\n' || text[i + 1] in ESCAPABLE) -> { if (text[i + 1] != '\n') plain.append(text[i + 1]); i += if (text[i + 1] == '\n') 1 else 2 }
                // A chat keeps the line breaks people and models type.
                c == '\n' -> {
                    while (plain.isNotEmpty() && plain.last() == ' ') plain.setLength(plain.length - 1)
                    plain.append('\n'); i += 1
                    while (!whole && i < text.length && text[i] == ' ') i += 1
                }
                c == '`' -> {
                    val ticks = text.count(i, '`')
                    val end = closing(text, i + ticks, ticks)
                    if (end < 0) { plain.append(text, i, i + ticks); i += ticks } else {
                        val code = text.substring(i + ticks, end).replace('\n', ' ')
                        add(StyledText.Run(if (code.isNotBlank() && code.startsWith(' ') && code.endsWith(' ')) code.substring(1, code.length - 1) else code, code = true, link = link))
                        i = end + ticks
                    }
                }
                c == '&' -> { val sign = entity.matchAt(text, i); val said = sign?.let { decoded(it.groupValues[1]) }; plain.append(said ?: "&"); i += if (said != null) sign.value.length else 1 }
                c == '<' -> {
                    val lineBreak = lineBreak.matchAt(text, i)
                    val address = angled.matchAt(text, i)
                    when {
                        lineBreak != null -> { plain.append('\n'); i += lineBreak.value.length }
                        address != null -> { add(StyledText.Run(address.groupValues[1], link = link ?: MarkdownBlock.web(address.groupValues[1]))); i += address.value.length }
                        else -> { plain.append(c); i += 1 }
                    }
                }
                depth < DEEPEST && (c == '[' || c == '!' && text.getOrNull(i + 1) == '[') -> {
                    val found = link(text, if (c == '!') i + 1 else i)
                    if (found == null) { plain.append(c); i += 1 } else {
                        flush()
                        val isPicture = c == '!'
                        val label = text.substring(if (isPicture) i + 2 else i + 1, found.close)
                        val target = link ?: if (isPicture && whole) null else MarkdownBlock.web(found.address)
                        out += pieces(label.ifBlank { if (isPicture) "Picture" else found.address }, target, depth + 1)
                        i = found.end
                    }
                }
                c == '*' || c == '_' || c == '~' -> {
                    val count = text.count(i, c)
                    flush(); out += mark(text, i, count, link); i += count
                }
                (c == 'h' || c == 'H' || c == 'w' || c == 'W') && link == null && !text.wordBefore(i) && bare.matchesAt(text, i) -> {
                    val address = trimmed(bare.matchAt(text, i)!!.value)
                    val target = MarkdownBlock.web(if (address.startsWith("www.", ignoreCase = true)) "http://$address" else address)
                    add(StyledText.Run(address, link = target)); i += address.length
                }
                else -> { plain.append(c); i += 1 }
            }
        }
        flush()
        settle(out)
        return out
    }

    /** Whether a row of stars can begin or end something depends on what stands beside it. */
    private fun mark(text: String, at: Int, count: Int, link: String?): Piece {
        val before = text.getOrNull(at - 1) ?: ' '
        val after = text.getOrNull(at + count) ?: ' '
        val left = !after.isWhitespace() && (!after.isSign || before.isWhitespace() || before.isSign)
        val right = !before.isWhitespace() && (!before.isSign || after.isWhitespace() || after.isSign)
        val inWord = text[at] == '_'
        return Piece(
            StyledText.Run(text.substring(at, at + count), link = link),
            opens = left && (!inWord || !right || before.isSign), closes = right && (!inWord || !left || after.isSign),
        )
    }
    /** Pairs the marks, the inner ones first, and gives what lies between them its look. */
    private fun settle(all: List<Piece>) {
        var at = 0
        while (at < all.size) {
            val end = all[at]
            if (!end.closes || end.left == 0) { at += 1; continue }
            val from = (at - 1 downTo 0).firstOrNull { pairs(all[it], end) }
            if (from == null) { end.closes = false; at += 1; continue }
            val start = all[from]
            val used = if (end.sign == '~') end.left else if (start.left >= 2 && end.left >= 2) 2 else 1
            for (i in from + 1 until at) {
                val piece = all[i]
                piece.run = when { end.sign == '~' -> piece.run.copy(struck = true); used == 2 -> piece.run.copy(bold = true); else -> piece.run.copy(italic = true) }
                piece.opens = false; piece.closes = false
            }
            for (mark in listOf(start, end)) { mark.left -= used; mark.run = mark.run.copy(text = mark.run.text.drop(used)) }
        }
    }
    private fun pairs(start: Piece, end: Piece): Boolean {
        if (!start.opens || start.sign != end.sign || start.left == 0) return false
        if (end.sign == '~') return start.length == end.length && end.length <= 2
        return !((start.closes || end.opens) && (start.length + end.length) % 3 == 0 && (start.length % 3 != 0 || end.length % 3 != 0))
    }

    private class Link(val close: Int, val address: String, val end: Int)
    /** `open` is where its "[" stands. */
    private fun link(text: String, open: Int): Link? {
        var deep = 0
        var i = open
        while (i < text.length) {
            when (text[i]) {
                '\\' -> i += 1
                '`' -> { val ticks = text.count(i, '`'); val end = closing(text, i + ticks, ticks); i = (if (end < 0) i else end) + ticks - 1 }
                '[' -> deep += 1
                ']' -> { deep -= 1; if (deep == 0) break }
            }
            i += 1
        }
        if (i >= text.length) return null
        target.matchAt(text, i + 1)?.let { return Link(i, unescaped(it.groupValues[1].ifEmpty { it.groupValues[2] }), it.range.last + 1) }
        if (links.isEmpty()) return null
        val label = reference.matchAt(text, i + 1)
        val address = links[name(label?.groupValues?.get(1)?.ifEmpty { null } ?: text.substring(open + 1, i))] ?: return null
        return Link(i, address, label?.let { it.range.last + 1 } ?: (i + 1))
    }

    companion object {
        /** A picture inside a link, and a little more. Going on without an end would end the app. */
        private const val DEEPEST = 4
        private const val ESCAPABLE = "!\"#$%&'()*+,-./:;<=>?@[\\]^_`{|}~"
        private val lineBreak = Regex("(?i)<br\\s*/?>")
        private val angled = Regex("<([A-Za-z][A-Za-z0-9+.-]{1,31}:[^\\s<>]*)>")
        /** "(address "title")", where the address may hold pairs of brackets. */
        private val target = Regex("\\(\\s*(?:<([^<>\\n]*)>|([^\\s()\\\\]*+(?:(?:\\\\.|\\([^\\s()]*+\\))[^\\s()\\\\]*+)*+))(?:\\s+(?:\"[^\"]*\"|'[^']*'|\\([^)]*\\)))?\\s*\\)")
        private val reference = Regex("\\[([^\\]\\n]*)]")
        private val bare = Regex("(?i)(?:https?://|www\\.)[^\\s<?!.,:;*_~'\")(][^\\s<]*")
        private val entity = Regex("&(#\\d{1,7}|#[xX][0-9a-fA-F]{1,6}|[A-Za-z]{2,8});")
        private val escaped = Regex("\\\\([!-/:-@\\[-`{-~])")
        private val named = mapOf(
            "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to "\u00A0", "hellip" to "…", "mdash" to "—", "ndash" to "–", "bull" to "•",
            "middot" to "·", "deg" to "°", "times" to "×", "plusmn" to "±", "rarr" to "→", "larr" to "←", "uarr" to "↑", "darr" to "↓", "copy" to "©", "reg" to "®", "trade" to "™",
            "euro" to "€", "pound" to "£", "laquo" to "«", "raquo" to "»", "ldquo" to "“", "rdquo" to "”", "lsquo" to "‘", "rsquo" to "’", "check" to "✓", "le" to "≤", "ge" to "≥", "ne" to "≠",
        )

        /** Names of links are the same in capitals and with other spaces. */
        fun name(text: String): String = text.trim().lowercase().replace(Regex("\\s+"), " ")
        private fun unescaped(text: String) = text.replace(escaped, "$1").replace("&amp;", "&")
        private fun decoded(name: String): String? {
            if (name[0] != '#') return named[name]
            val code = if (name[1] in "xX") name.drop(2).toInt(16) else name.drop(1).toInt()
            return if (code == 0 || !Character.isValidCodePoint(code) || code in 0xD800..0xDFFF) "\uFFFD" else String(Character.toChars(code))
        }
        private fun String.count(from: Int, sign: Char): Int { var end = from; while (end < length && this[end] == sign) end += 1; return end - from }
        private fun String.wordBefore(at: Int): Boolean = at > 0 && this[at - 1].isLetterOrDigit()
        /** Where a row of exactly so many ticks begins, or -1. */
        private fun closing(text: String, from: Int, ticks: Int): Int {
            var i = text.indexOf('`', from)
            while (i >= 0) { val n = text.count(i, '`'); if (n == ticks) return i; i = text.indexOf('`', i + n) }
            return -1
        }
        /** What follows a link in a sentence is not a part of it. */
        private fun trimmed(address: String): String {
            var end = address
            while (true) {
                val last = end.last()
                end = if (last in "?!.,:;*_~'\"" || last == ')' && end.count { it == ')' } > end.count { it == '(' }) end.dropLast(1) else return end
            }
        }
        private val Char.isSign: Boolean
            get() = when (category) {
                CharCategory.CONNECTOR_PUNCTUATION, CharCategory.DASH_PUNCTUATION, CharCategory.START_PUNCTUATION, CharCategory.END_PUNCTUATION,
                CharCategory.INITIAL_QUOTE_PUNCTUATION, CharCategory.FINAL_QUOTE_PUNCTUATION, CharCategory.OTHER_PUNCTUATION,
                CharCategory.MATH_SYMBOL, CharCategory.CURRENCY_SYMBOL, CharCategory.MODIFIER_SYMBOL, CharCategory.OTHER_SYMBOL -> true
                else -> false
            }
    }
}
