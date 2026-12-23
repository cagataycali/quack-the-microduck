package technology.tiny.quack.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.look.BatteryLabel
import technology.tiny.quack.look.StatusDot
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

object StopBar {
    /** The bar above the tabs. Only driving with the phone held sideways does without it: there the Drive screen shows the same bar itself. */
    fun isInside(tab: Screen, low: Boolean): Boolean = tab == Screen.drive && low
}

/** Always in reach above the tabs: how the duck is, and Stop. Floats over whatever the screen shows. */
@Composable
fun StatusBar(modifier: Modifier = Modifier) {
    val big = LocalDensity.current.fontScale > 1.5f
    // The bar has one height. Bigger words would be cut off, and Stop must stay whole.
    LimitedText {
        Surface(modifier.widthIn(max = 560.dp).fillMaxWidth(), CircleShape, Theme.paper, Theme.ink, shadowElevation = 6.dp, border = if (Theme.isDark) BorderStroke(0.5.dp, Theme.line) else null) {
            Row(Modifier.heightIn(min = 56.dp).padding(end = 6.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { State(showsBattery = !big) }
                StopButton()
            }
        }
    }
}

@Composable
private fun State(showsBattery: Boolean) {
    val flock = LocalFlock.current
    when (flock.connection) {
        Flock.Connection.open -> {
            val calm = flock.calm
            val duck = calm.focus
            Row(Modifier.padding(start = 20.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                StatusDot(duck?.live?.online ?: true, warn = duck?.mood?.warn ?: false)
                Column(Modifier.weight(1f)) {
                    Line(duck?.name ?: "${calm.targets.size} ducks")
                    if (duck != null) Under(duck.performing.ifEmpty { duck.mood.text })
                }
                if (showsBattery) BatteryLabel(duck?.battery, style = MaterialTheme.typography.labelMedium)
            }
        }
        // A phone without a working link needs the way back to the scanner more than anything else.
        Flock.Connection.lost -> {
            val host = flock.api.dashboard.url.host
            val blocked by produceState(false, host, flock.connection) { value = LocalNetwork.isMissing(host) }
            if (blocked) Way("hand.raised.fill", "Out of reach", "Quack may not use your network") { AppModel.shared.scope.launch { if (LocalNetwork.allow(host)) flock.start() } }
            else Way("qrcode.viewfinder", "Out of reach", "Scan a dashboard's code") { AppModel.shared.go(Screen.pair) }
        }
        Flock.Connection.signedOut -> Way("qrcode.viewfinder", "No longer paired", "Scan a dashboard's code") { AppModel.shared.go(Screen.pair) }
        else -> Row(Modifier.padding(start = 20.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Line("Connecting…")
        }
    }
}
/** What is wrong, and a tap that leads out of it. */
@Composable
private fun Way(sign: String, title: String, text: String, go: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(CircleShape).clickable(role = Role.Button, onClick = go).padding(start = 18.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Icon(symbol(sign), null, tint = Theme.green)
        Column { Line(title); Under(text) }
    }
}
@Composable
private fun Line(text: String) = Text(text, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
@Composable
private fun Under(text: String) = Text(text, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Normal, color = Theme.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)

/** Stops every duck. It never waits for anything and is never switched off. */
@Composable
fun StopButton(modifier: Modifier = Modifier, stop: () -> Unit = { AppModel.shared.stopAll() }) {
    LimitedText {
        Surface(
            stop, modifier.semantics { contentDescription = "Stop all ducks" },
            shape = CircleShape, color = Theme.stop, contentColor = Color.White,
        ) {
            Box(Modifier.heightIn(min = 44.dp).padding(horizontal = 22.dp), Alignment.Center) {
                Text("STOP", Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false)
            }
        }
    }
}
