package technology.tiny.quack.camera

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import technology.tiny.quack.app.Floating
import technology.tiny.quack.app.LimitedText
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.VideoFeed
import technology.tiny.quack.look.Theme
import technology.tiny.quack.settings.AppPreferences

/** Only a real duck has the sensor in its head. A simulated one measures too, but in a room that no picture shows. */
internal val Duck.measures: Boolean get() = isReal

/** What belongs to the large camera picture: the small window, what is marked in the picture, and what to look for in it. */
@Composable
internal fun CameraTools(duck: Duck, feed: VideoFeed, trouble: String?, modifier: Modifier = Modifier, find: () -> Unit) {
    Column(modifier, Arrangement.spacedBy(8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            LimitedText(1.6f) {
                Floating(Modifier.coversCamera("marks"), RoundedCornerShape(24.dp)) {
                    // Big words take a second line in here instead of being cut off.
                    FlowRow(Modifier.padding(horizontal = 1.dp)) {
                        if (feed.readsTags) Switch("AprilTags", AppPreferences.aprilTags) { AppPreferences.aprilTags = it }
                        Switch("Objects", AppPreferences.cameraObjects) { AppPreferences.cameraObjects = it }
                        if (duck.measures) Switch("Depth", AppPreferences.cameraDepth) { AppPreferences.cameraDepth = it }
                    }
                }
            }
            CameraFloatButton(Modifier.coversCamera("float"))
            if (duck.found != null) CameraFindButton(duck, Modifier.coversCamera("find"), find)
        }
        if (trouble != null) Floating(Modifier.coversCamera("trouble").widthIn(max = 280.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
            Text(trouble, Modifier.padding(horizontal = 14.dp, vertical = 8.dp), style = MaterialTheme.typography.labelLarge)
        }
    }
}
/** As narrow as its word, so that all fit beside the small picture on a narrow phone, and still tall enough for a finger. */
@Composable
private fun Switch(name: String, on: Boolean, change: (Boolean) -> Unit) = Box(
    Modifier.height(48.dp).toggleable(on, role = Role.Switch, onValueChange = change).padding(horizontal = 2.dp, vertical = 8.dp).clip(CircleShape).background(if (on) Theme.green else Color.Transparent).padding(horizontal = 8.dp),
    Alignment.Center,
) { Text(name, style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp), color = if (on) Theme.onGreen else Theme.ink, maxLines = 1) }
