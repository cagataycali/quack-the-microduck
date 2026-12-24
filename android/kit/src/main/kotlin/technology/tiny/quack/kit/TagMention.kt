package technology.tiny.quack.kit

/**
 * Tags in a chat draft. A tag is picked exactly when its mention stands there, so the draft is all there is to keep:
 * whatever a person types, deletes or sends, the marks on the camera follow.
 *
 *     go to Sock basket (tag 198), tag 12
 */
object TagMention {
    fun of(tag: AprilTag): String = tag.name?.let { "$it (tag ${tag.id})" } ?: "tag ${tag.id}"

    fun has(draft: String, tag: AprilTag): Boolean = find(draft, of(tag)) >= 0
    /** Those of `tags` that the draft mentions, in its order. */
    fun picked(draft: String, tags: Collection<AprilTag>): List<AprilTag> =
        tags.map { it to find(draft, of(it)) }.filter { it.second >= 0 }.sortedBy { it.second }.map { it.first }.distinctBy(::of)

    /** The draft with the tag added at its end, or without it. */
    fun toggle(draft: String, tag: AprilTag): String {
        val mention = of(tag)
        if (find(draft, mention) >= 0) return without(draft, mention)
        val text = draft.trimEnd()
        return when {
            endsWithMention(text) -> "$text, $mention "
            draft.isEmpty() || draft.last().isWhitespace() -> "$draft$mention "
            else -> "$draft $mention "
        }
    }
    /** The draft without any of them. */
    fun clear(draft: String, tags: Collection<AprilTag>): String = tags.fold(draft) { text, tag -> without(text, of(tag)) }

    private fun without(draft: String, mention: String): String {
        var text = draft
        while (true) {
            val at = find(text, mention)
            if (at < 0) return text
            val before = text.take(at)
            val after = text.substring(at + mention.length)
            text = when {
                after.startsWith(", ") -> before + after.drop(2)
                // The comma is this tag's own only when it stands between two of them. Others were typed.
                before.endsWith(", ") && endsWithMention(before.dropLast(2)) -> before.dropLast(2) + after
                else -> before + after.removePrefix(" ")
            }
        }
    }
    /** `tag 1` is neither in "tag 12" nor in "Goal (tag 1)", so what stands on both sides counts. */
    private fun find(draft: String, mention: String): Int {
        var at = draft.indexOf(mention)
        while (at >= 0) {
            val before = draft.getOrNull(at - 1)
            val after = draft.getOrNull(at + mention.length)
            if ((before == null || !before.isLetterOrDigit() && before != '(') && (after == null || !after.isLetterOrDigit())) return at
            at = draft.indexOf(mention, at + 1)
        }
        return -1
    }
    private fun endsWithMention(text: String) = ends.containsMatchIn(text)
    private val ends = Regex("""(^|[^\p{L}\p{N}(])tag \d+$|\(tag \d+\)$""")
}
