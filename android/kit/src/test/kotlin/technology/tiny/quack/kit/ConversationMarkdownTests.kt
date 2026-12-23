package technology.tiny.quack.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownTests {
    private fun words(text: String) = (MarkdownBlock.read(text).single() as MarkdownBlock.Paragraph).text
    private fun plain(text: String, growing: Boolean = false) = MarkdownBlock.read(text, growing).joinToString("|") { it.plain }
    /** Each piece with its look: "b" for bold and so on. */
    private fun looks(text: String) = words(text).runs.map { r -> r.text to listOf("b" to r.bold, "i" to r.italic, "s" to r.struck, "c" to r.code).filter { it.second }.joinToString("") { it.first } }

    @Test fun blocks() {
        val b = MarkdownBlock.read("# Title\nOne\ntwo **bold**\n\n1. a\n2. b\n   - c\n\n- [x] done\n\n> said\n\n| A | B |\n|:--|--:|\n| 1 |  |\n\n---\n```swift\nlet a = 1\n```")
        assertEquals(8, b.size)
        val title = b[0] as MarkdownBlock.Heading
        assertTrue(title.level == 1 && title.plain == "Title" && b[1].plain == "One\ntwo bold")
        val numbers = (b[2] as MarkdownBlock.Items).items
        assertTrue(numbers.map { it.mark } == listOf("1.", "2.") && numbers[1].blocks.size == 2)
        val tasks = (b[3] as MarkdownBlock.Items).items
        assertTrue(tasks[0].done == true && tasks[0].blocks[0].plain == "done" && (b[4] as MarkdownBlock.Quote).blocks[0].plain == "said")
        val table = b[5] as MarkdownBlock.Table
        assertEquals(listOf(MarkdownBlock.Side.left, MarkdownBlock.Side.right), table.sides)
        assertTrue(table.header.size == 2 && table.rows.single().map { it.text } == listOf("1", ""))
        assertEquals(MarkdownBlock.Rule, b[6])
        assertEquals(MarkdownBlock.Code("swift", "let a = 1"), b[7])
    }
    @Test fun nothingLoadsAndOnlyWebLinksWork() {
        val p = words("![a cat](https://x.com/cat.png) [call](tel:112) [app](quack://open/drive) [ok](https://a.com) https://b.com")
        assertTrue(p.text.startsWith("a cat"))
        assertEquals(listOf("https://x.com/cat.png", "https://a.com", "https://b.com"), p.runs.mapNotNull { it.link })
        assertEquals(emptyList<String>(), words("[a](javascript:alert(1)) [b](intent://x#Intent;end) [c](file:///etc) [d](https://) <sms:1>").runs.mapNotNull { it.link })
    }
    @Test fun growing() {
        assertEquals(listOf("It is 86", "It is 86", "It is"), listOf("It is **86", "It is **86*", "It is **").map { plain(it, growing = true) })
        assertEquals(listOf("Run ls -", "See the do", "See docs"), listOf("Run `ls -", "See [the do", "See [docs](https://a.c").map { plain(it, growing = true) })
        assertTrue("a dash became a heading", MarkdownBlock.read("Things:\n-", growing = true)[0] is MarkdownBlock.Paragraph)
        assertEquals("code keeps its marks", MarkdownBlock.Code("", "a **b"), MarkdownBlock.read("```\na **b", growing = true).first())
        val all = "# A\n\n1. **b** `c` [d](https://e.f)\n\n```x\ny\n```\n| a |\n|--|\n| **b** |"
        for (n in 0..all.length) plain(all.take(n), growing = true)
    }
    @Test fun summaries() {
        assertEquals("Battery 86%", MarkdownBlock.summary("\n**Battery** 86%\n\nmore"))
        assertEquals("", MarkdownBlock.summary(""))
    }
    @Test fun looks() {
        assertEquals(listOf("a " to "", "b" to "b", " " to "", "c" to "i", " " to "", "d" to "bi", " " to "", "e" to "s", " " to "", "f*" to "c"), looks("a **b** _c_ ***d*** ~~e~~ `f*`"))
        assertEquals(listOf("snake_case_name 2 * 3 * 4" to ""), looks("snake_case_name 2 * 3 * 4"))
        assertEquals(listOf("one " to "b", "two" to "bi", " three" to "b"), looks("**one *two* three**"))
        assertEquals(listOf("*not* & <b> é →" to ""), looks("\\*not\\* &amp; <b> &#233; &rarr;"))
        assertEquals(listOf("**open and " to "", "closed" to "i"), looks("**open and *closed*"))
        assertEquals("a\nb\nc", words("a  \nb<br>c").text)
    }
    @Test fun links() {
        fun links(text: String) = words(text).runs.filter { it.link != null }.map { it.text to it.link }
        assertEquals(listOf("https://a.com/x_(y)" to "https://a.com/x_(y)"), links("(see https://a.com/x_(y))."))
        assertEquals(listOf("www.a.com" to "http://www.a.com"), links("At www.a.com, or not."))
        assertEquals(listOf("the " to "https://a.com/?q=1&b=2", "docs" to "https://a.com/?q=1&b=2"), links("[the **docs**](https://a.com/?q=1&amp;b=2 \"Title\")"))
        assertEquals(listOf("guide" to "https://a.com/guide"), MarkdownBlock.read("Read the [guide][1].\n\n[1]: https://a.com/guide").let { (it.single() as MarkdownBlock.Paragraph).text.runs.filter { r -> r.link != null }.map { r -> r.text to r.link } })
        assertEquals(listOf("logo" to "https://a.com"), links("[![logo](https://b.com/x.png)](https://a.com)"))
        assertEquals("[ ] not a link [x] (y)", words("[ ] not a link [x] (y)").text)
    }
    @Test fun lists() {
        val b = MarkdownBlock.read("Steps:\n- one\n  goes on\n- two\n\n  second part\n\n      code\n+ other\n\n3) c\n4) d\nlazy")
        assertEquals("Steps:", b[0].plain)
        val first = (b[1] as MarkdownBlock.Items).items
        assertEquals(listOf("one\ngoes on", "two"), first.map { it.blocks[0].plain })
        assertEquals(listOf(MarkdownBlock.Paragraph(StyledText("second part")), MarkdownBlock.Code("", "code")), first[1].blocks.drop(1))
        assertEquals("other", b[2].plain)
        assertEquals(listOf("3.", "4."), (b[3] as MarkdownBlock.Items).items.map { it.mark })
        assertEquals("c · d\nlazy", b[3].plain)
        assertEquals("the year is\n1984. It was cold", plain("the year is\n1984. It was cold"))
    }
    @Test fun edges() {
        assertEquals(listOf("a", "b"), MarkdownBlock.read("a\n=\nb\n---").map { (it as MarkdownBlock.Heading).plain })
        assertEquals("text", (MarkdownBlock.read("text\n| a | b |\n|---|---|\n| 1 | 2 | 3 |\n| x \\| y |")[0]).plain)
        val table = MarkdownBlock.read("text\n| a | b |\n|---|---|\n| 1 | 2 | 3 |\n| x \\| y |")[1] as MarkdownBlock.Table
        assertEquals(listOf(listOf("1", "2"), listOf("x | y", "")), table.rows.map { row -> row.map { it.text } })
        assertEquals("#hashtag", plain("#hashtag"))
        assertEquals("said\nmore", MarkdownBlock.read("> said\nmore\n\nafter")[0].plain)
        for (lonely in listOf("a *", "**", "[", "`", "<", "&", "\\", "!", "[]", "a](b")) assertEquals(lonely, plain(lonely))
        val whole = MarkdownBlock.line("a **b**\n  c ![d](https://e.f) https://a.com")
        assertEquals("a b\n  c d https://a.com", whole.text)
        assertEquals(listOf("https://a.com"), whole.runs.mapNotNull { it.link })
    }
    @Test fun nonsenseDoesNotEndTheApp() = withLittleStack {
        for (part in listOf("> ", "- ", "* ", "_ ", "[", "*a ", "a* ", "`", "**", "[a](", "![", "1. ", "_", "~", "&", "<", "|", "|-", "\\", "\\a", "(b)")) {
            plain(part.repeat(4000)); plain(part.repeat(4000), growing = true)
            plain("a|b\n" + part.repeat(4000)); plain("[a](https://a.com/" + part.repeat(4000) + ")")
        }
        plain("[".repeat(2000) + "](https://a.com)".repeat(2000))
        plain("[a](https://a.com/" + "x".repeat(50_000) + ")")
    }
    /** As little as a phone may have. A computer's own depends on its system, so that a test fails on one and not on another. */
    private fun withLittleStack(job: () -> Unit) {
        var broken: Throwable? = null
        Thread(null, { try { job() } catch (e: Throwable) { broken = e } }, "little stack", 256 * 1024).apply { start(); join() }
        broken?.let { throw it }
    }
}
