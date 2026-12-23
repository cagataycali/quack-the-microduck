package technology.tiny.quack.shortcuts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.LocalPath
import technology.tiny.quack.app.Page
import technology.tiny.quack.app.Section
import technology.tiny.quack.app.Unavailable
import technology.tiny.quack.system.Board

/**
 * Everything a person can do with a duck without opening Quack, and where it goes: the home screen, Quick Settings,
 * notifications and other apps. What "Siri and Shortcuts" is on iPhone; Android has no assistant that takes commands from
 * an app without Google's services.
 */
@Composable
fun ShortcutsScreen() = Page("Shortcuts and widgets") { room ->
    val shown by Board.now.collectAsState()
    val catalog = shown.catalog
    val path = LocalPath.current
    val open = outsideOn()
    if (catalog.ducks.isEmpty()) return@Page Unavailable("No duck here yet", "square.grid.2x2.fill", text = "The names of your ducks arrive as soon as Quack reaches your dashboard.", room = room)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(room).padding(horizontal = 16.dp), Arrangement.spacedBy(24.dp)) {
        val sayings = remember(catalog) { sayings(catalog) }
        ShortcutsHero(sayings.map { it.title })
        Section("Commands", footer = "The arrow puts a command on your home screen as an icon. Stop, looking around, sounds, the light and the battery also work while the phone is locked. Walking, the camera and the chat ask you to unlock it first.") {
            for (saying in sayings) item { SayingRow(saying) }
            row("All commands", "Expressions, moves, places, games and the light", sign = "square.2.layers.3d.fill", onClick = { path.push("all commands") { AllCommandsPage() } })
        }
        WidgetRows()
        TileRows()
        NotificationRows()
        Section("Other apps", footer = "Apps such as Tasker or MacroDroid can start a command at a time, at a place or with a tag.") {
            row("Commands from other apps", value = if (open) "On" else "Off", sign = "link", onClick = { path.push("other apps") { OutsidePage() } })
        }
    }
}
