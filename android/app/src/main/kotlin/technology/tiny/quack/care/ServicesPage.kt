package technology.tiny.quack.care

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.LocalPath
import technology.tiny.quack.app.Page
import technology.tiny.quack.app.Section
import technology.tiny.quack.kit.CareTopic
import technology.tiny.quack.kit.CareUnit
import technology.tiny.quack.kit.CareWords
import technology.tiny.quack.kit.json
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol
import technology.tiny.quack.talk.share

@Composable
fun ServicesPage(care: Care) {
    val path = LocalPath.current
    CarePage(care, CareTopic.services) {
        Reading(care, "system.services") { json ->
            val units = CareUnit.list(json).sortedWith(compareBy({ if (it.isBad) 0 else if (it.isThere) 1 else 2 }, { it.role }))
            Section(footer = "These programs run on the robot itself.") {
                if (units.isEmpty()) note("It lists no programs.")
                for (unit in units) row(
                    unit.role, listOf(CareWords.spoken(unit.state), unit.version).filter { it.isNotEmpty() }.joinToString(" · "), enabled = unit.isThere,
                    onClick = if (unit.isThere) ({ path.push("log ${unit.id}") { LogPage(care, unit) } }) else null,
                    leading = {
                        if (unit.isBad) Icon(symbol("exclamationmark.triangle.fill"), "Attention", tint = Theme.amber)
                        else if (unit.state == "active") Icon(symbol("checkmark.circle.fill"), null, tint = Theme.green)
                        else Icon(symbol("circle.dashed"), null, tint = Theme.sub)
                    },
                    trailing = if (unit.isThere) ({ Text("Log", style = MaterialTheme.typography.labelLarge, color = Theme.green) }) else null,
                )
            }
        }
    }
}

/** The last lines of one program. */
@Composable
private fun LogPage(care: Care, unit: CareUnit) {
    CareOpen(care, CareTopic.services)
    val context = LocalContext.current
    var before by rememberSaveable { mutableStateOf(false) }
    var wanted by rememberSaveable { mutableStateOf("") }
    val params = remember(before) { json("unit" to unit.id, "lines" to 200, "boot" to if (before) -1 else 0) }
    val answer = care.last("system.logs", params)
    val lines = remember(answer) { answer?.get("lines")?.array?.mapNotNull { it.string }.orEmpty() }
    val shown = remember(lines, wanted) { lines.withIndex().reversed().filter { wanted.isBlank() || it.value.contains(wanted.trim(), ignoreCase = true) } }
    val again = remember { Again() }
    Page(unit.role, actions = { IconButton({ context.share(lines.joinToString("\n")) }, enabled = lines.isNotEmpty()) { Icon(symbol("square.and.arrow.up"), "Share the log") } }) { room ->
        Pulling(again.pulled, again::pull, room) {
            LazyColumn(Modifier.fillMaxWidth(), rememberLazyListState(), room.with(side = 16.dp, top = 8.dp, bottom = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                item("head") {
                    Column(Modifier.widthIn(max = 900.dp).padding(bottom = 14.dp), Arrangement.spacedBy(12.dp)) {
                        SearchField(wanted, "Find in the log") { wanted = it }
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            for ((i, name) in listOf("Since it started", "Before that").withIndex()) SegmentedButton(before == (i == 1), { before = i == 1 }, SegmentedButtonDefaults.itemShape(i, 2)) { Text(name) }
                        }
                        CompositionLocalProvider(LocalAgain provides again) { Reading(care, "system.logs", params) {} }
                        if (answer != null) Text(if (shown.isNotEmpty()) "Newest first" else if (wanted.isBlank()) "Nothing was logged." else "No line has that.", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.titleSmall, color = Theme.sub)
                    }
                }
                items(shown, { it.index }) { line ->
                    val top = line.index == shown.first().index; val bottom = line.index == shown.last().index
                    Surface(
                        Modifier.widthIn(max = 900.dp).fillMaxWidth(), color = Theme.paper, contentColor = Theme.ink,
                        shape = RoundedCornerShape(if (top) Theme.radius else 0.dp, if (top) Theme.radius else 0.dp, if (bottom) Theme.radius else 0.dp, if (bottom) Theme.radius else 0.dp),
                    ) { SelectionContainer { Text(line.value, Modifier.padding(horizontal = 16.dp).padding(top = if (top) 14.dp else 4.dp, bottom = if (bottom) 14.dp else 4.dp), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) } }
                }
                if (answer?.get("truncated")?.bool == true) item("rest") { Text("Older lines are left out.", Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall, color = Theme.sub) }
            }
        }
    }
}
