package technology.tiny.quack.camera

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.kit.AprilTag
import technology.tiny.quack.kit.TagReading
import technology.tiny.quack.kit.VideoFeed

/**
 * Turns the head to a tag that was picked, and leaves the message alone. Only for a picture where a tap turns the head too.
 *
 * @param place where the picture is, and `free` the part of it that is seen
 * @param taken what lies over that
 */
@Composable
internal fun CameraTagLooks(feed: VideoFeed, far: Boolean, place: Rect, free: Rect, taken: () -> List<Rect>, look: (TagReading, AprilTag) -> Unit) {
    val picks = AppModel.shared.chat.tags
    fun picked() = feed.frame?.tags?.tags.orEmpty().filter(picks::has)
    val names by remember(feed) { derivedStateOf { picked().map { TagWords.of(it) } } }
    val words = rememberTextMeasurer(cacheSize = 32)
    Layout({
        names.forEachIndexed { i, name ->
            Button(
                { feed.frame?.tags?.let { reading -> picked().getOrNull(i)?.let { look(reading, it) } } },
                Modifier.coversCamera("look $i", atTag = true).heightIn(min = 32.dp).semantics { contentDescription = "Look at $name" }, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
            ) { Text("Look", Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.labelLarge) }
        }
    }, Modifier.fillMaxSize()) { marks, room ->
        val ready = marks.map { it.measure(room.copy(minWidth = 0, minHeight = 0)) }
        // The place is read here, so a tag that moves composes nothing.
        layout(room.maxWidth, room.maxHeight) {
            val reading = feed.frame?.tags ?: return@layout
            val chosen = tagMarks(reading, place.size, words, far).filter { picks.has(it.tag) }.take(ready.size)
            val spots = TagWords.buttons(chosen.map { it.outline.translate(place.topLeft) }, chosen.map { it.whole.translate(place.topLeft) }, chosen.indices.map { Size(ready[it].width.toFloat(), ready[it].height.toFloat()) }, free, taken())
            spots.forEachIndexed { i, spot -> ready[i].place(spot.left.roundToInt(), spot.top.roundToInt()) }
        }
    }
}
