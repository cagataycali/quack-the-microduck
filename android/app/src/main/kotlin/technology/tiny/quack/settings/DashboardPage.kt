package technology.tiny.quack.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.LocalNetwork
import technology.tiny.quack.app.Page
import technology.tiny.quack.app.Question
import technology.tiny.quack.app.RowLine
import technology.tiny.quack.app.Section
import technology.tiny.quack.kit.Dashboard
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.ping
import technology.tiny.quack.look.PixelDuck
import technology.tiny.quack.look.StatusDot
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol
import technology.tiny.quack.onboarding.place

/** The first row of Settings: which dashboard this is. One today; a list of them would repeat this row. */
@Composable
internal fun DashboardRow(dashboard: Dashboard, connection: Flock.Connection) {
    Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Box(Modifier.size(56.dp).background(Theme.cream, RoundedCornerShape(16.dp)).padding(9.dp), Alignment.Center) { PixelDuck() }
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Text(dashboard.dashboard, style = MaterialTheme.typography.titleLarge)
            Text(if (dashboard.isDemo) "Pretend ducks inside the app" else dashboard.place, style = MaterialTheme.typography.bodyMedium, color = Theme.sub, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                StatusDot(connection == Flock.Connection.open)
                Text(connection.words, style = MaterialTheme.typography.labelMedium, color = Theme.sub)
            }
        }
        Icon(symbol("chevron.right"), null, tint = Theme.sub)
    }
}

internal val Flock.Connection.words: String
    get() = when (this) {
        Flock.Connection.open -> "Connected"
        Flock.Connection.connecting, Flock.Connection.off -> "Connecting"
        Flock.Connection.lost -> "Out of reach"
        Flock.Connection.signedOut -> "No longer paired"
    }

/** The paired dashboard: where it is, how good the link is, and how to forget it. */
@Composable
fun DashboardPage() = Page("Dashboard") { room ->
    val model = AppModel.shared
    val flock = LocalFlock.current
    val dashboard = flock.api.dashboard
    val open = flock.connection == Flock.Connection.open
    var forgetting by remember { mutableStateOf(false) }
    var pings by remember { mutableStateOf<List<Double>>(emptyList()) }
    // From Android 17 the person decides whether an app may look into the network at home.
    val closed by produceState(false, dashboard, flock.connection) { value = !dashboard.isDemo && LocalNetwork.isMissing(dashboard.url.host) }

    LaunchedEffect(open) {
        pings = emptyList()
        while (open) {
            try { pings = (pings + flock.api.ping()).takeLast(5) } catch (e: CancellationException) { throw e } catch (_: Exception) {}
            delay(2000)
        }
    }

    Groups(room) {
        if (closed) item {
            Section {
                item { Trouble("${dashboard.place} is on your own network, and Quack may not look there. Allow Nearby devices for Quack.") }
                action("Allow it", "wifi") { model.scope.launch { if (LocalNetwork.allow(dashboard.url.host)) flock.start() } }
            }
        }
        item {
            Section {
                row("Name", value = dashboard.dashboard)
                item { SelectionContainer { RowLine("Address", value = model.settings?.origin?.ifEmpty { null } ?: dashboard.url.toString().trimEnd('/')) } }
                if (dashboard.name.isNotEmpty() && !dashboard.isDemo) row("This phone", value = dashboard.name)
            }
        }
        item {
            Section("Connection", footer = "The time one small request takes there and back. Driving feels direct below 150 ms.") {
                item {
                    RowLine("Status") {
                        val color = if (open) Theme.green else Theme.amberText
                        Text(flock.connection.words, style = MaterialTheme.typography.bodyMedium, color = color)
                        Icon(symbol(if (open) "checkmark.circle.fill" else "exclamationmark.circle"), null, tint = color)
                    }
                }
                item {
                    RowLine("Quality") {
                        val quality = quality(open, pings)
                        if (quality == null) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else {
                            Text(quality.words, style = MaterialTheme.typography.bodyMedium, color = Theme.sub)
                            Bars(quality.bars)
                        }
                    }
                }
                if (dashboard.url.scheme == "http" && !dashboard.isDemo) row("Encryption", value = "None, own network only")
            }
        }
        if (!dashboard.isDemo) {
            item { Section(footer = "This phone keeps one dashboard at a time. Another one takes its place.") { scanCode() } }
            item { Section { link("Open the dashboard in the browser", dashboard.url.toString(), sign = "safari") } }
            item {
                Section(footer = "To end this phone's access everywhere, remove it on the dashboard under Settings → Phones. Phones and passkeys can only be managed there.") {
                    action("Forget this dashboard", danger = true) { forgetting = true }
                }
            }
        }
    }
    if (forgetting) Question("Forget ${dashboard.dashboard}?", "This phone's key is deleted here. To use the dashboard again, scan a new code.", "Forget", { forgetting = false }, danger = true) { model.disconnect() }
}

private class Quality(val bars: Int, val words: String)
/** The middle of the last few, so one slow answer does not count. */
private fun quality(open: Boolean, pings: List<Double>): Quality? {
    if (!open) return Quality(0, "No link")
    if (pings.isEmpty()) return null
    val ms = pings.sorted()[pings.size / 2] * 1000
    val (bars, word) = if (ms < 80) 4 to "Excellent" else if (ms < 150) 3 to "Good" else if (ms < 400) 2 to "Slow" else 1 to "Poor"
    return Quality(bars, "$word · ${ms.roundToInt()} ms")
}
@Composable
private fun Bars(filled: Int) = Row(Modifier.clearAndSetSemantics {}, Arrangement.spacedBy(2.dp), Alignment.Bottom) {
    for (n in 1..4) Box(Modifier.width(4.dp).height((4 + n * 3).dp).background(if (n <= filled) Theme.green else Theme.line, CircleShape))
}
