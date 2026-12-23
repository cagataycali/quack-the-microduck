package technology.tiny.quack.shortcuts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.LocalPath
import technology.tiny.quack.app.Page
import technology.tiny.quack.app.Question
import technology.tiny.quack.app.Section
import technology.tiny.quack.kit.Catalog
import technology.tiny.quack.kit.Outside
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol
import technology.tiny.quack.system.ActionPicker
import technology.tiny.quack.system.LauncherShortcuts
import technology.tiny.quack.system.OutsideReceiver
import technology.tiny.quack.system.Picks
import technology.tiny.quack.talk.copySecret

/** Lets Tasker and the like command the duck: the switch, the key, whether a real duck may walk, and how it is done. */
@Composable
internal fun OutsidePage() = Page("Commands from other apps") { room ->
    val context = LocalContext.current
    var outside by remember { mutableStateOf(Outside.saved()) }
    var asking by remember { mutableStateOf("") }
    fun set(new: Outside) { outside = new; new.save() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(room).padding(horizontal = 16.dp), Arrangement.spacedBy(24.dp)) {
        Section(footer = "Only apps on this phone can do it, and only with the key. Stop needs no key.") {
            switch("Allow commands", outside.on, sign = "link") { on -> set(outside.copy(on = on, key = outside.key.ifEmpty { Outside.newKey() }, walks = outside.walks && on)) }
        }
        if (outside.on) {
            Section("Key", footer = "Another app sends it with every command. A new key shuts out all apps that have the old one.") {
                item { KeyRow(outside.key) { context.copySecret(it) } }
                action("Make a new key", sign = "arrow.clockwise") { asking = "key" }
            }
            Section(footer = "Another app cannot see whether the floor is clear. A trip to a place still asks you each time.") {
                switch("May move a real duck", outside.walks, "Walking, turning, expressions and moves, also when nobody is near", sign = "figure.walk") { on -> if (on) asking = "walk" else set(outside.copy(walks = false)) }
            }
            Section("How to send one", footer = "Quack answers with ${Outside.ANSWER} to the app named in “${Outside.REPLY}”, with the extras ok, text, action and ${Outside.ID}.") {
                item { Fact("Kind", "Broadcast") }
                item { Fact("Package", context.packageName) }
                item { Fact("Class", OutsideReceiver::class.java.name) }
                item { Fact("Action", Outside.PREFIX + "LOOK") }
                item { Fact("Extras", "${Outside.SECRET}: your key\ndirection: down\nduck: a name, or leave it out") }
            }
            Section("Commands", footer = "Every command also takes “duck”. Words in brackets may be left out.") { for ((name, extras) in Outside.help) item { Fact(name, extras.ifEmpty { "No extras" }) } }
        }
    }
    when (asking) {
        "key" -> Question("Make a new key?", "Tasks with the old key stop working until you give them the new one.", "New key", { asking = "" }) { asking = ""; set(outside.copy(key = Outside.newKey())) }
        "walk" -> Question("Let other apps move a real duck?", "It may walk while nobody looks. Only allow it where the floor is clear, with no stairs or edges.", "Allow", { asking = "" }) { asking = ""; set(outside.copy(walks = true)) }
    }
}
@Composable
private fun KeyRow(key: String, copy: (String) -> Unit) = technology.tiny.quack.app.RowLine(key, trailing = { IconButton({ copy(key) }) { Icon(symbol("doc.on.doc"), "Copy the key", tint = Theme.green) } })
/** Something to type into another app, so it can be selected. */
@Composable
private fun Fact(name: String, text: String) = Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(2.dp)) {
    Text(name, style = MaterialTheme.typography.labelLarge, color = Theme.sub)
    SelectionContainer { Text(text, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace), color = Theme.ink) }
}

/** Every command there is. A tap puts it on the home screen. */
@Composable
internal fun AllCommandsPage() = Page("All commands") { room ->
    val context = LocalContext.current
    val catalog = remember { Catalog.saved() }
    val path = LocalPath.current
    val can = LauncherShortcuts.canPin(context)
    Column {
        ActionPicker(remember { Picks.all(null, catalog) }, null, PaddingValues(top = room.calculateTopPadding(), bottom = room.calculateBottomPadding()), head = if (can) "Tap a command to put it on your home screen." else "Your launcher takes no icons from apps. Hold a free place on it and choose Widgets, Duck command.") { pick ->
            val order = pick.order ?: return@ActionPicker
            if (can) { LauncherShortcuts.pin(context, order, pick.title); path.back() }
        }
    }
}
