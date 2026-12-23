package technology.tiny.quack.kit

/** Takes a text apart into headings, lists, tables and so on. [MarkdownWords] reads the words inside them. */
internal class MarkdownReader private constructor(private val links: Map<String, String>) {
    private val words = MarkdownWords(links)

    private fun blocks(lines: List<String>, depth: Int): List<MarkdownBlock> {
        val out = ArrayList<MarkdownBlock>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.isBlank()) { i += 1; continue }
            val fence = fence.matchEntire(line)
            val heading = heading.matchEntire(line)
            val item = item(line)
            when {
                line.indent >= 4 -> {
                    var end = i
                    while (end < lines.size && (lines[end].isBlank() || lines[end].indent >= 4)) end += 1
                    out += MarkdownBlock.Code("", lines.subList(i, end).joinToString("\n") { it.drop(4) }.trimEnd())
                    i = end
                }
                fence != null -> {
                    val (space, mark, language) = fence.destructured
                    val end = (i + 1 until lines.size).firstOrNull { closes(lines[it], mark) } ?: lines.size
                    out += MarkdownBlock.Code(language.trim().substringBefore(' '), lines.subList(i + 1, end).joinToString("\n") { it.drop(minOf(it.indent, space.length)) })
                    i = end + 1
                }
                heading != null -> { out += MarkdownBlock.Heading(heading.groupValues[1].length, words.read(heading.groupValues[2])); i += 1 }
                isRule(line) -> { out += MarkdownBlock.Rule; i += 1 }
                quote.containsMatchIn(line) && depth < DEEPEST -> {
                    val end = end(lines, i) { quote.containsMatchIn(it) }
                    out += MarkdownBlock.Quote(blocks(lines.subList(i, end).map { it.replaceFirst(quote, "") }, depth + 1))
                    i = end
                }
                item != null && depth < DEEPEST -> i = items(lines, i, item, depth, out)
                isTable(lines, i) -> i = table(lines, i, out)
                else -> i = paragraph(lines, i, out)
            }
        }
        return out
    }

    /** Where something ends whose lines all have a mark. A line that only goes on with a paragraph may leave it out. */
    private fun end(lines: List<String>, start: Int, belongs: (String) -> Boolean): Int {
        var end = start + 1
        while (end < lines.size && (belongs(lines[end]) || !lines[end].isBlank() && !lines[end - 1].isBlank() && !interrupts(lines, end))) end += 1
        return end
    }

    private class Mark(val sign: Char, val number: Int?, val width: Int, val empty: Boolean)
    private fun item(line: String): Mark? {
        val found = item.find(line)?.takeUnless { isRule(line) } ?: return null
        val (space, sign, gap) = found.destructured
        val empty = found.range.last + 1 == line.length
        // More than four spaces belong to what is inside: code.
        return Mark(sign.last(), sign.dropLast(1).toIntOrNull(), space.length + sign.length + if (empty || gap.length > 4) 1 else gap.length, empty)
    }
    private fun items(lines: List<String>, start: Int, first: Mark, depth: Int, out: MutableList<MarkdownBlock>): Int {
        val items = ArrayList<MarkdownBlock.Item>()
        var i = start
        var mark = first
        while (true) {
            var end = i + 1
            while (end < lines.size) {
                val line = lines[end]
                val goesOn = when {
                    // An item that starts with nothing ends at the first empty line.
                    line.isBlank() -> !(mark.empty && end == i + 1)
                    line.indent >= mark.width -> true
                    else -> !lines[end - 1].isBlank() && !interrupts(lines, end) && item(line) == null
                }
                if (!goesOn) break
                end += 1
            }
            val inside = listOf(lines[i].drop(mark.width)) + lines.subList(i + 1, end).map { it.drop(minOf(it.indent, mark.width)) }
            items += made(blocks(inside, depth + 1), first.number?.let { "${it + items.size}." } ?: "•")
            i = end
            mark = lines.getOrNull(i)?.takeIf { it.indent < 4 }?.let(::item)?.takeIf { it.sign == first.sign } ?: break
        }
        out += MarkdownBlock.Items(items)
        return i
    }
    private fun made(blocks: List<MarkdownBlock>, mark: String): MarkdownBlock.Item {
        val text = (blocks.firstOrNull() as? MarkdownBlock.Paragraph)?.text ?: return MarkdownBlock.Item(mark, null, blocks)
        val done = when (text.text.take(4).lowercase()) { "[x] " -> true; "[ ] " -> false; else -> return MarkdownBlock.Item(mark, null, blocks) }
        return MarkdownBlock.Item(mark, done, listOf(MarkdownBlock.Paragraph(text.drop(4))) + blocks.drop(1))
    }

    private fun isTable(lines: List<String>, at: Int): Boolean {
        val below = lines.getOrNull(at + 1) ?: return false
        return '|' in lines[at] && isColumns(below) && cells(lines[at]).size == cells(below).size
    }
    private fun table(lines: List<String>, start: Int, out: MutableList<MarkdownBlock>): Int {
        val sides = cells(lines[start + 1]).map {
            if (!it.endsWith(':')) MarkdownBlock.Side.left else if (it.startsWith(':')) MarkdownBlock.Side.center else MarkdownBlock.Side.right
        }
        fun row(line: String): List<StyledText> = cells(line).map(words::read).let { row -> List(sides.size) { row.getOrElse(it) { StyledText() } } }
        var end = start + 2
        while (end < lines.size && !lines[end].isBlank() && !interrupts(lines, end)) end += 1
        out += MarkdownBlock.Table(sides, row(lines[start]), lines.subList(start + 2, end).map(::row))
        return end
    }
    /** Splits at every "|" that has no "\" before it. */
    private fun cells(line: String): List<String> = line.trim().removePrefix("|").replace(lastBar, "").split(bar).map { it.trim().replace("\\|", "|") }

    private fun paragraph(lines: List<String>, start: Int, out: MutableList<MarkdownBlock>): Int {
        var end = start + 1
        while (end < lines.size && !lines[end].isBlank()) {
            underline.matchEntire(lines[end])?.let {
                out += MarkdownBlock.Heading(if (it.groupValues[1].startsWith("=")) 1 else 2, words.read(lines.subList(start, end).joinToString("\n")))
                return end + 1
            }
            if (interrupts(lines, end)) break
            end += 1
        }
        val text = words.read(lines.subList(start, end).filterNot(definition::matches).joinToString("\n"))
        if (text.runs.isNotEmpty()) out += MarkdownBlock.Paragraph(text)
        return end
    }
    /** This line starts something new, also without an empty line before it. */
    private fun interrupts(lines: List<String>, at: Int): Boolean {
        val line = lines[at]
        if (line.indent >= 4) return false
        return fence.matches(line) || heading.matches(line) || isRule(line) || quote.containsMatchIn(line) ||
            item(line)?.let { !it.empty && (it.number == null || it.number == 1) } == true || isTable(lines, at)
    }

    companion object {
        /** Deeper than anybody writes. Going on without an end would end the app. */
        private const val DEEPEST = 12
        private val fence = Regex("( {0,3})(`{3,}(?!.*`)|~{3,})(.*)")
        private val heading = Regex(" {0,3}(#{1,6})(?:\\s+(.*?))?(?:\\s+#+)?\\s*")
        // Without a pattern for the repetition: that one calls itself for every mark, and a long line ends the app.
        private fun isRule(line: String): Boolean {
            val marks = line.filterNot(Char::isWhitespace)
            return line.indexOfFirst { it != ' ' } in 0..3 && !line.trimStart(' ').first().isWhitespace() && marks.length >= 3 && marks[0] in "-*_" && marks.all { it == marks[0] }
        }
        private val quote = Regex("^ {0,3}> ?")
        private val item = Regex("^( {0,3})([-+*]|\\d{1,9}[.)])(\\s+|$)")
        private fun isColumns(line: String) = line.trim().removePrefix("|").removeSuffix("|").split('|').all { dashes.matches(it.trim()) }
        private val dashes = Regex(":?-+:?")
        private val underline = Regex(" {0,3}(=+|-+)\\s*")
        private val definition = Regex(" {0,3}\\[([^\\]]+)]:\\s*<?(\\S+?)>?(\\s+[\"'(].*[\"')])?\\s*")
        private val bar = Regex("(?<!\\\\)\\|")
        private val lastBar = Regex("(?<!\\\\)\\|$")

        private val String.indent: Int get() = indexOfFirst { it != ' ' }.let { if (it < 0) length else it }
        private fun closes(line: String, mark: String): Boolean =
            line.indent < 4 && line.trim().let { it.length >= mark.length && it.all { letter -> letter == mark[0] } }

        fun read(text: String): List<MarkdownBlock> {
            val lines = text.lines().map { if ('\t' in it) it.replace("\t", "    ") else it }
            val links = lines.mapNotNull { if (it.startsWith("[") || it.startsWith(" ")) definition.matchEntire(it) else null }
                .associate { MarkdownWords.name(it.groupValues[1]) to it.groupValues[2] }
            return MarkdownReader(links).blocks(lines, 0)
        }
    }
}
