package technology.tiny.quack.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import technology.tiny.quack.app.Loading
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.Page
import technology.tiny.quack.app.Section
import technology.tiny.quack.app.SectionScope
import technology.tiny.quack.app.Unavailable
import technology.tiny.quack.kit.Channel
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.Row as LogRow
import technology.tiny.quack.kit.titled
import technology.tiny.quack.kit.words
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.monospacedDigit
import technology.tiny.quack.look.symbol

/** The dashboard's log: what people, agents and the ducks did, newest first. */
@Composable
fun ActivityPage() {
    val flock = LocalFlock.current
    var rows by remember { mutableStateOf<List<LogRow>?>(null) }
    var only by rememberSaveable { mutableStateOf<Channel?>(null) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(flock.connection == Flock.Connection.open) {
        while (true) {
            try { rows = flock.api.log().reversed(); error = "" } catch (e: CancellationException) { throw e } catch (e: Exception) { error = e.words }
            delay(3500)
        }
    }
    Page("Activity log", actions = { Filter(only) { only = it } }) { room ->
        val shown = rows.orEmpty().filter { only == null || it.channel == only?.name }
        when {
            rows == null && error.isEmpty() -> Loading("Loading the log…", Modifier.padding(room))
            shown.isEmpty() && error.isEmpty() -> Unavailable("Nothing here recently", "clock", room = room, text = "Control actions, agent replies and tool calls appear here.")
            else -> {
                val time = rememberDates("jms")
                Groups(room, gap = 2.dp) {
                    if (error.isNotEmpty()) item { Section(modifier = Modifier.padding(bottom = 22.dp)) { item { Trouble(error) } } }
                    itemsIndexed(shown, key = { _, row -> row.id }) { i, row -> LogLine(row, time(row.date), names = flock.about.size > 1, i == 0, i == shown.lastIndex) }
                }
            }
        }
    }
}
@Composable
private fun LogLine(row: LogRow, time: String, names: Boolean, first: Boolean, last: Boolean) = Surface(
    // One group, as every other list, but only the rows in sight exist.
    Modifier.fillMaxWidth(), rowShape(first, last), Theme.paper, Theme.ink,
) {
    val warns = row.kind == "warning"
    Row(Modifier.semantics(mergeDescendants = true) {}.padding(16.dp, 14.dp), Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(34.dp).background(if (warns) Theme.cream else Theme.mint, CircleShape), Alignment.Center) { Icon(symbol(row.sign), null, Modifier.size(18.dp), tint = if (warns) Theme.amberText else Theme.green) }
        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(listOf(row.actor, row.kind, if (names) row.duck else "").filter { it.isNotEmpty() }.joinToString(" · "), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = Theme.sub)
                Text(time, style = MaterialTheme.typography.labelMedium.monospacedDigit(), color = Theme.sub)
            }
            SelectionContainer { Text(row.text, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}
private val LogRow.sign: String
    get() = when {
        kind == "thought" -> "lightbulb.fill"
        actor == "agent" -> "sparkles"
        kind == "warning" -> "exclamationmark.triangle.fill"
        isPerson -> "bubble.left.fill"
        kind == "settings" -> "gearshape.fill"
        actor == "system" -> "antenna.radiowaves.left.and.right"
        else -> "gamecontroller.fill"
    }
@Composable
private fun Filter(only: Channel?, choose: (Channel?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton({ open = true }) { Icon(symbol("line.3.horizontal.decrease"), "Show", tint = if (only == null) Theme.ink else Theme.green) }
        DropdownMenu(open, { open = false }, shape = MaterialTheme.shapes.medium, containerColor = Theme.paper) {
            for (one in listOf(null) + Channel.entries) DropdownMenuItem(
                { Text(if (one == null) "Everything" else if (one == Channel.chat) "Dashboard" else one.name.titled) }, { open = false; choose(one) },
                trailingIcon = if (one == only) ({ Icon(symbol("checkmark"), "Chosen", tint = Theme.green) }) else null,
            )
        }
    }
}

/** Whose work Quack builds on. The first part is the same as in the dashboard's `licenses/README.md`. */
@Composable
fun LicencesPage() = Page("Credits and licences") { room ->
    Groups(room) {
        item { Section { row("Quack is open source under the MIT licence. Copyright 2026 Cagatay Cali. It is an independent project, not made or endorsed by Pollen Robotics.") } }
        item {
            Section("In this app") {
                credit("MicroDuck", "Pollen Robotics · Apache 2.0. The robot, its expressions and its voice.", "https://github.com/pollen-robotics/microduck")
                credit("The duck's shape", "Pollen Robotics · CC BY-NC-SA 4.0. Adapted from their MicroDuck design files: the 3D duck, and the pixel duck drawn from it. Not for commercial use.", "https://github.com/pollen-robotics/microduck_rl")
                credit("Nunito", "The Nunito Project Authors · SIL Open Font License 1.1. The rounded letters of titles.", "https://github.com/googlefonts/nunito")
                credit("Material Icons", "Google · Apache 2.0. The signs on buttons.", "https://github.com/google/material-design-icons")
            }
        }
        item {
            Section("Software in this app") {
                credit("Android Jetpack", "The Android Open Source Project · Apache 2.0. Compose, CameraX, Media3, Glance and WorkManager.", "https://github.com/androidx/androidx")
                credit("Kotlin", "JetBrains · Apache 2.0. The language, its coroutines and its serialization.", "https://github.com/JetBrains/kotlin")
                credit("OkHttp and Okio", "Square · Apache 2.0. The link to the dashboard.", "https://github.com/square/okhttp")
                credit("Guava and Dagger", "Google · Apache 2.0. Small tools the parts above are built with.", "https://github.com/google/guava")
                credit("Jakarta Inject", "Eclipse Foundation · Apache 2.0. How those parts find each other.", "https://github.com/jakartaee/inject")
                credit("Protocol Buffers", "Google · BSD 3-Clause. How widgets and tiles remember what they show.", "https://github.com/protocolbuffers/protobuf")
                credit("Public Suffix List", "Mozilla · MPL 2.0. Tells OkHttp where the name of a website begins.", "https://publicsuffix.org")
                credit("ZXing", "The ZXing authors · Apache 2.0. Reads and draws QR codes on this phone.", "https://github.com/zxing/zxing")
                credit("Google Play services", "Google · its own terms. Only the part that talks to a watch.", "https://developers.google.com/android/guides/overview")
            }
        }
        item {
            Section("The licences in full") {
                link("Apache 2.0", "https://www.apache.org/licenses/LICENSE-2.0")
                link("BSD 3-Clause, of Protocol Buffers", "https://github.com/protocolbuffers/protobuf/blob/main/LICENSE")
                link("MPL 2.0", "https://www.mozilla.org/MPL/2.0/")
                link("CC BY-NC-SA 4.0", "https://creativecommons.org/licenses/by-nc-sa/4.0/")
                link("SIL Open Font License 1.1", "https://openfontlicense.org/open-font-license-official-text/")
                link("MIT, for Quack itself", Links.source + "/blob/main/LICENSE")
            }
        }
        item {
            Section("Downloaded by your dashboard", footer = "The dashboard lists its own credits with its source code.") {
                credit("Moves", "Policies you find on Hugging Face belong to their publishers. Each one links to its page.", "https://huggingface.co/pollen-robotics/microduck-policies")
            }
        }
    }
}
private fun SectionScope.credit(title: String, text: String, page: String) = link(title, page, text)
