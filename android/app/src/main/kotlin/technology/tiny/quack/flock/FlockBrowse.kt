package technology.tiny.quack.flock

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.LocalPath
import technology.tiny.quack.app.Screen
import technology.tiny.quack.home.ScanButton
import technology.tiny.quack.kit.AgentsInfo
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.Friend
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

/** The ways to the rest of the app. */
@Composable
internal fun BrowseTiles(friends: List<Friend>, agents: AgentsInfo?) {
    val flock = LocalFlock.current
    val focus by remember(flock) { derivedStateOf { flock.calm.focus?.name } }
    val moves = flock.about.flatMap { duck -> duck.moves.map { it.name } }.toSet().size
    EvenGrid(if (bigText) 600.dp else 155.dp) {
        Tile(Screen.care, "Care", "heart.fill", focus?.let { "For $it" } ?: "Health, Wi-Fi, updates")
        Tile(Screen.moves, "Moves", "figure.dance", if (moves == 0) "Find and teach" else "$moves learned")
        Tile(Screen.runs, "Runs", "record.circle", "What your ducks did")
        Tile(Screen.friends, "Friends", "person.2.fill", company(friends))
        Tile(Screen.agents, "Agents", "brain", minds(agents))
        Tile(Screen.settings, "Settings", "gearshape.fill", flock.api.dashboard.dashboard)
    }
}
private fun company(friends: List<Friend>): String {
    val here = friends.filter { it.online }
    return when {
        here.size == 1 -> "${here[0].name} is here"
        here.isNotEmpty() -> "${here.size} are here"
        else -> if (friends.isEmpty()) "Invite someone" else "${friends.size} invited"
    }
}
private fun minds(agents: AgentsInfo?): String {
    if (agents == null || agents.locked) return "Voice, Thinker, memory"
    val thinking = agents.thinkers.values.count { it.on }
    return if (agents.voice.active || agents.voice.devices.any { it.active }) "In a call" else if (thinking > 0) "Thinker on for $thinking" else "Voice, Thinker, memory"
}

@Composable
private fun Tile(screen: Screen, title: String, sign: String, detail: String) {
    val path = LocalPath.current
    Surface({ path.push(screen) }, shape = RoundedCornerShape(Theme.radius), color = Theme.paper, contentColor = Theme.ink, border = BorderStroke(1.dp, Theme.line)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(40.dp).background(Theme.mint, RoundedCornerShape(12.dp)), Alignment.Center) { Icon(symbol(sign), null, Modifier.size(22.dp), tint = Theme.green) }
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = Theme.sub, maxLines = if (bigText) 3 else 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Says why nothing is live, and what helps. */
@Composable
internal fun LinkNotice() {
    val flock = LocalFlock.current
    val place = flock.api.dashboard.dashboard
    when (flock.connection) {
        Flock.Connection.open -> {}
        Flock.Connection.signedOut -> Notice("No longer paired", "The owner removed this phone from $place. Scan a new code to see your ducks.", "iphone.slash", scan = true, busy = false)
        Flock.Connection.off, Flock.Connection.connecting -> Notice("Connecting to $place", flock.api.dashboard.url.host, "antenna.radiowaves.left.and.right", scan = false, busy = true)
        Flock.Connection.lost -> Notice("$place is out of reach", "The app keeps trying. Check this phone's connection and that the dashboard runs.", "wifi.exclamationmark", scan = true, busy = true)
    }
}
@Composable
private fun Notice(title: String, text: String, sign: String, scan: Boolean, busy: Boolean) = Surface(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, RoundedCornerShape(Theme.radius), Theme.cream, Theme.ink) {
    Row(Modifier.padding(16.dp), Arrangement.spacedBy(14.dp)) {
        Icon(symbol(sign), null, tint = Theme.amberText)
        Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            if (text.isNotEmpty()) Text(text, style = MaterialTheme.typography.bodyMedium, color = Theme.sub)
            if (scan) ScanButton(Modifier.padding(top = 8.dp))
        }
        if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp)
    }
}
