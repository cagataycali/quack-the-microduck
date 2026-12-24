package technology.tiny.quack.camera

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import technology.tiny.quack.kit.AprilTag
import technology.tiny.quack.kit.TagMention
import technology.tiny.quack.kit.TagPoint

/**
 * The tags that were picked on the camera for the agent. Which ones they are stands in the chat's draft and nowhere else.
 * This only knows which tags there are, so that one stays picked while the duck looks somewhere else.
 */
class TagPicks(private val read: () -> String, private val change: ((String) -> String) -> Unit) {
    private var known by mutableStateOf(emptySet<AprilTag>())
    val picked: List<AprilTag> by derivedStateOf { TagMention.picked(read(), known) }
    /** Counts what a finger did, for the haptic. */
    var taps by mutableIntStateOf(0); private set

    fun has(tag: AprilTag): Boolean = TagMention.has(read(), tag)
    /** Ten times a second, so nothing may change while the same tags are there. */
    fun see(tags: List<AprilTag>) {
        val new = tags.map { AprilTag(it.id, emptyList(), TagPoint(0.0, 0.0), name = it.name) }
        if (!known.containsAll(new)) known = known + new
    }
    fun toggle(tag: AprilTag) { see(listOf(tag)); change { TagMention.toggle(it, tag) }; taps += 1 }
    fun clear() { val all = picked; change { TagMention.clear(it, all) }; taps += 1 }
}

/** What a person calls it. */
internal val AprilTag.title: String get() = name ?: "Tag $id"
