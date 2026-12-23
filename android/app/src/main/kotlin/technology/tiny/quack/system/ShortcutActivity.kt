package technology.tiny.quack.system

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.pm.ShortcutManagerCompat
import technology.tiny.quack.app.QuackTheme
import technology.tiny.quack.app.Section
import technology.tiny.quack.kit.Catalog

/** "Duck command" in the launcher's list of widgets: one command, chosen here, becomes an icon on the home screen. */
class ShortcutActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        enableEdgeToEdge()
        setContent { QuackTheme { Choose() } }
    }
    @Composable
    private fun Choose() = PlainPage(getString(technology.tiny.quack.R.string.shortcut_make), ::finish) { room ->
        val catalog = remember { Catalog.saved() }
        var id by rememberSaveable { mutableStateOf<String?>(null) }
        val duck = catalog.ducks.firstOrNull { it.id == id }
        if (catalog.ducks.isEmpty()) return@PlainPage Text("Open Quack and pair it with your dashboard first.", Modifier.padding(room).padding(24.dp))
        Column(Modifier.padding(top = room.calculateTopPadding())) {
            if (catalog.ducks.size > 1) Section(modifier = Modifier.padding(16.dp)) { choice("Duck", duck, listOf(null) + catalog.ducks, { it?.name ?: "Last shown" }, sign = "bird.fill") { id = it?.id } }
            ActionPicker(Picks.all(duck, catalog), null, PaddingValues(bottom = room.calculateBottomPadding()), Modifier.weight(1f)) { pick ->
                val order = pick.order ?: return@ActionPicker
                val made = LauncherShortcuts.of(this@ShortcutActivity, order, pick.title)
                setResult(RESULT_OK, ShortcutManagerCompat.createShortcutResultIntent(this@ShortcutActivity, made) ?: Intent())
                finish()
            }
        }
    }
}
