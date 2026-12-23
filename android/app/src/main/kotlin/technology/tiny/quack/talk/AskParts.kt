package technology.tiny.quack.talk

import android.graphics.Bitmap
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.Screen
import technology.tiny.quack.kit.Conversation
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.MarkdownBlock
import technology.tiny.quack.kit.Part
import technology.tiny.quack.kit.titled
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

// What stands above the field of the ask bar.

/** The next message takes a picture along. Says where it goes. */
@Composable
internal fun PictureNote(modifier: Modifier) {
    val chat = AppModel.shared.chat
    val flock = LocalFlock.current
    val focus by remember(flock) { derivedStateOf { flock.calm.focus?.let { it.id to it.name } } }
    var image by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(focus?.first) {
        val duck = flock.calm.targets.firstOrNull { it.live.camera }?.id ?: return@LaunchedEffect
        // Without a picture the camera's sign stays.
        image = try { PictureStore.decode(flock.api.snapshot(duck)) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
    }
    val name = focus?.second ?: "the flock"
    Surface(modifier.fillMaxWidth(), RoundedCornerShape(20.dp), Theme.paper, Theme.ink, shadowElevation = 3.dp) {
        Row(Modifier.padding(start = 8.dp, top = 8.dp, bottom = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Box(Modifier.size(64.dp, 48.dp).clip(RoundedCornerShape(12.dp)).background(Theme.base), Alignment.Center) {
                image?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } ?: Icon(symbol("camera.fill"), null, tint = Theme.sub)
            }
            Text(
                if (flock.api.dashboard.isDemo) "Your next message takes along what $name sees. In the demo it stays on this device." else "What $name sees goes to ${chat.provider} with your next message.",
                Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall,
            )
            IconButton({ chat.picture = false }) { Icon(symbol("xmark"), "Leave the picture out", Modifier.size(20.dp), tint = Theme.sub) }
        }
    }
}

/**
 * The answer, in short, above the bar of the Duck tab. A tap opens the conversation.
 *
 * @param asked what a suggestion sent, when its chip showed other words
 */
@Composable
internal fun AnswerPeek(answer: Conversation.Answer, asked: String, modifier: Modifier) {
    val model = AppModel.shared
    val state = answer.state
    val open = state == Conversation.Answer.State.Waiting || state == Conversation.Answer.State.Writing
    Surface({ model.go(Screen.talk) }, modifier.fillMaxWidth(), shape = RoundedCornerShape(Theme.radius), color = Theme.paper, contentColor = Theme.ink, shadowElevation = 3.dp) {
        Row(Modifier.padding(start = 16.dp, end = 2.dp, top = 2.dp, bottom = 2.dp).animateContentSize(), Arrangement.spacedBy(12.dp)) {
            Box(Modifier.padding(top = 12.dp).size(22.dp), Alignment.Center) {
                when {
                    open -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    state is Conversation.Answer.State.Failed -> Icon(symbol("exclamationmark.triangle.fill"), null, tint = Theme.amberText)
                    else -> Icon(symbol("bubble.left.fill"), null, tint = Theme.green)
                }
            }
            // Read aloud once it is whole, not with every word.
            Column(Modifier.weight(1f).padding(vertical = 13.dp), Arrangement.spacedBy(4.dp)) {
                if (asked.isNotEmpty()) Text("“$asked”", Modifier.semantics { contentDescription = "You asked: $asked" }, color = Theme.sub, style = MaterialTheme.typography.bodySmall)
                Text(short(answer), Modifier.semantics { if (!open) liveRegion = LiveRegionMode.Polite }, maxLines = 4, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            }
            IconButton(model.chat::dismissLatest) { Icon(symbol("xmark"), "Hide", Modifier.size(20.dp), tint = Theme.sub) }
        }
    }
}
private fun short(answer: Conversation.Answer): String {
    val state = answer.state
    if (state is Conversation.Answer.State.Failed) return state.why
    val words = MarkdownBlock.read(answer.text, growing = true).map { it.plain }.filter { it.isNotEmpty() }.joinToString(" ")
    if (words.isNotEmpty()) return words
    val tool = answer.parts.lastOrNull() as? Part.Tool
    if (tool != null) return if (tool.ok == null) "${tool.name.titled}…" else if (tool.text.isEmpty()) tool.name.titled else MarkdownBlock.summary(tool.text)
    return if (state == Conversation.Answer.State.Stopped) "Answer ended." else "Thinking…"
}
