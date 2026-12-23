package technology.tiny.quack.care

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Args
import technology.tiny.quack.app.Loading
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.Page
import technology.tiny.quack.app.Screen
import technology.tiny.quack.app.Section
import technology.tiny.quack.app.Unavailable
import technology.tiny.quack.flock.DuckPicker
import technology.tiny.quack.kit.CareAdvice
import technology.tiny.quack.kit.CareDesk
import technology.tiny.quack.kit.CareWords
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.look.BatteryLabel
import technology.tiny.quack.look.DuckBadge
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

/** Everything about a duck's own health, body and software. */
@Composable
fun CareScreen() {
    val flock = LocalFlock.current
    val context = LocalContext.current
    LaunchedEffect(Unit) { CareWords.hours24 = DateFormat.is24HourFormat(context) }
    var chosen by rememberSaveable { mutableStateOf(Args.string("careDuck")) }
    LaunchedEffect(flock.about.isEmpty()) { if (flock.about.isNotEmpty()) chosen?.let { chosen = null; AppModel.shared.show(it) } }
    // Who is chosen, without reading how it is now.
    val about = if (flock.about.size == 1) flock.about.first() else flock.about.firstOrNull { it.id == flock.open }
    Page("Care", actions = { DuckPicker() }, wide = true) { room ->
        if (about != null) key(about.id) { CareHome(retain(flock) { Care(about, CareDesk.of(flock)) }, room) }
        else if (flock.about.isNotEmpty()) CareChooser(room)
        else if (flock.connection == Flock.Connection.open) Unavailable("No ducks yet", "heart", text = "Add a duck on the Flock tab. Its health and settings appear here.", room = room)
        else if (flock.connection == Flock.Connection.signedOut || flock.connection == Flock.Connection.lost) Away(flock.connection, room)
        else Loading("Connecting…", Modifier.padding(room))
    }
}

/** No dashboard answers, so nothing is known about any duck. */
@Composable
private fun Away(link: Flock.Connection, room: PaddingValues) = Unavailable(
    link.apart?.title ?: "", if (link == Flock.Connection.signedOut) "qrcode.viewfinder" else "wifi.slash", text = link.apart?.text ?: "", room = room,
) { FilledTonalButton({ AppModel.shared.go(Screen.pair) }) { Text("Scan a dashboard's code") } }

/** With the whole flock shown there is no one duck to look after yet. */
@Composable
private fun CareChooser(room: PaddingValues) {
    val flock = LocalFlock.current
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(room).padding(16.dp), Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
            val advice by remember(flock) { derivedStateOf { flock.ducks.associate { it.id to CareAdvice.list(it).firstOrNull()?.title } } }
            Section("Who needs care?") {
                for (duck in flock.calm.ducks) row(
                    duck.name, flock.connection.apart?.title ?: advice[duck.id] ?: "All is well", onClick = { AppModel.shared.show(duck.id) }, leading = { DuckBadge(duck.color, 44.dp) },
                    trailing = {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            BatteryLabel(duck.battery, style = MaterialTheme.typography.bodyMedium)
                            Icon(symbol("chevron.right"), null, tint = Theme.sub)
                        }
                    },
                )
            }
        }
    }
}
