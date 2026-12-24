package technology.tiny.quack.camera

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Floating
import technology.tiny.quack.app.LimitedText
import technology.tiny.quack.app.Screen
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol
import technology.tiny.quack.settings.AppPreferences

/** Whether the bar is there. */
internal val tagsArePicked: Boolean get() = AppPreferences.aprilTags && AppModel.shared.chat.tags.picked.isNotEmpty()

/** The tags picked for the agent, and the way to ask `name` about them. It belongs to a screen's one large camera. */
@Composable
internal fun CameraTagBar(name: String, modifier: Modifier = Modifier) {
    val picks = AppModel.shared.chat.tags
    val names = if (tagsArePicked) picks.picked.joinToString(", ") { it.title } else ""
    // It still says them while it leaves.
    var last by remember { mutableStateOf(names) }
    if (names.isNotEmpty()) last = names
    AnimatedVisibility(names.isNotEmpty(), modifier, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
        LimitedText(1.6f) {
            BoxWithConstraints {
                // Beside the small picture, with big words, one line has no room for the names.
                val tight = maxWidth < 220.dp * LocalDensity.current.fontScale
                Floating(shape = if (tight) RoundedCornerShape(26.dp) else CircleShape) {
                    Column {
                        Row(Modifier.then(if (tight) Modifier.fillMaxWidth() else Modifier).heightIn(min = 52.dp).padding(start = 16.dp, end = 2.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                            Text(last, Modifier.weight(1f, fill = tight).semantics { contentDescription = "Picked: $last" }, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (!tight) Ask(name, Modifier.widthIn(max = 190.dp))
                            IconButton(picks::clear, Modifier.size(48.dp)) { Icon(symbol("xmark"), "Take all tags away", Modifier.size(20.dp), tint = Theme.ink) }
                        }
                        if (tight) Ask(name, Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, bottom = 6.dp))
                    }
                }
            }
        }
    }
}
@Composable
private fun Ask(name: String, modifier: Modifier) {
    val model = AppModel.shared
    Button({ model.chat.type(); model.go(Screen.talk) }, modifier.heightIn(min = 44.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
        Text("Ask $name", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
