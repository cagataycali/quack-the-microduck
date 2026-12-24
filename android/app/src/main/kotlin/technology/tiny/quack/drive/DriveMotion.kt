package technology.tiny.quack.drive

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Floating
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.flock.EnableSheet
import technology.tiny.quack.flock.enable
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.canRelease
import technology.tiny.quack.kit.listed
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

/**
 * Whether the chosen ducks may move: one switch for everybody who is signed in, and for agents. Off also stops them.
 * A menu, so that a thumb that slips changes nothing.
 */
@Composable
internal fun DriveMotion(modifier: Modifier = Modifier) {
    val model = AppModel.shared
    val flock = LocalFlock.current
    val ducks = flock.calm.targets
    val on = ducks.filter { it.canRelease }
    val off = ducks.filter { it.canEnable }
    var open by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf<List<String>?>(null) }
    asking?.let { ids -> EnableSheet(ids) { asking = null } }
    if (on.isEmpty() && off.isEmpty()) return

    @Composable
    fun item(title: String, meant: List<Duck>, act: () -> Unit) = DropdownMenuItem(
        {
            Column {
                Text(title)
                Text(if (ducks.size > 1) meant.map { it.name }.listed() else "For everybody who is signed in", style = MaterialTheme.typography.bodySmall, color = Theme.sub)
            }
        },
        { open = false; act() }, leadingIcon = { Icon(symbol("power"), null, tint = Theme.sub) },
    )
    Box(modifier) {
        val state = if (off.isEmpty()) "On" else if (on.isEmpty()) "Off" else "On for some"
        Floating(Modifier.size(48.dp).semantics { contentDescription = "Motion"; stateDescription = state }, CircleShape, onClick = { open = true }) {
            Box(Modifier.fillMaxSize(), Alignment.Center) { Icon(symbol("power"), null, Modifier.size(22.dp), tint = if (off.isEmpty()) Theme.green else Theme.amberText) }
        }
        DriveMenu(open, { open = false }) {
            if (on.isNotEmpty()) item("Switch motion off", on) { model.attempt { flock.halt(on.map { it.id }, release = true) } }
            if (off.isNotEmpty()) item("Switch motion on", off) {
                val ids = off.map { it.id }
                // A person looks at a real duck before it may move.
                if (off.any { it.isReal }) { model.drive?.release(); asking = ids } else model.enable(ids)
            }
        }
    }
}
