package technology.tiny.quack.system.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.QuackTheme
import technology.tiny.quack.app.Section
import technology.tiny.quack.kit.ActionEntity
import technology.tiny.quack.kit.Catalog
import technology.tiny.quack.kit.Order
import technology.tiny.quack.system.ActionPicker
import technology.tiny.quack.system.Board
import technology.tiny.quack.system.NewsWork
import technology.tiny.quack.system.Picks
import technology.tiny.quack.system.PlainPage

/** The settings of one widget: its duck, the two buttons of "Duck", and whether "Camera" shows the picture. Each choice counts at once. */
class WidgetSettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val widget = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        // Everything works without a choice, so going back also leaves the widget where the person put it.
        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widget))
        val receiver = AppWidgetManager.getInstance(this)?.getAppWidgetInfo(widget)?.provider?.className ?: return finish()
        enableEdgeToEdge()
        setContent { QuackTheme { Settings(widget, receiver) } }
    }
    @Composable
    private fun Settings(widget: Int, receiver: String) {
        val catalog = remember { Catalog.saved() }
        var settings by remember { mutableStateOf(WidgetSettings.of(widget)) }
        // Which of the two buttons is being chosen, or -1.
        var picking by rememberSaveable { mutableIntStateOf(-1) }
        fun set(new: WidgetSettings) { settings = new; WidgetSettings.save(widget, new); Board.changed(applicationContext) }
        val duck = catalog.ducks.firstOrNull { it.id == settings.duck }
        if (picking >= 0) {
            BackHandler { picking = -1 }
            return PlainPage(if (picking == 0) "First button" else "Second button", { picking = -1 }) { room ->
                val chosen = settings.actions(catalog).getOrNull(picking)
                ActionPicker(Picks.actions(duck, catalog), chosen?.let { Order.make(it, duck?.id) }, room) { pick ->
                    set(if (picking == 0) settings.copy(first = pick.order?.what) else settings.copy(second = pick.order?.what))
                    picking = -1
                }
            }
        }
        PlainPage("Widget", ::finish) { room ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(room).padding(horizontal = 16.dp), Arrangement.spacedBy(16.dp)) {
                if (catalog.ducks.isEmpty()) Text("Open Quack and pair it with your dashboard. Then you can choose a duck here.", Modifier.padding(vertical = 12.dp))
                else Section("Duck", footer = if (settings.duck == null) "It follows the duck you looked at last in Quack." else "") {
                    choice("Shows", duck, listOf(null) + catalog.ducks, { it?.name ?: "Last shown" }, sign = "bird.fill") { new ->
                        // Another duck may not know the chosen moves.
                        val known = Picks.actions(new, catalog).mapNotNull { it.order?.what }
                        set(settings.copy(duck = new?.id, first = settings.first?.takeIf { it in known }, second = settings.second?.takeIf { it in known }))
                    }
                }
                if (receiver == DuckWidgetReceiver::class.java.name && catalog.ducks.isNotEmpty()) Section("Buttons", footer = "Small sizes show only the first. Stop always stays.") {
                    listOf("First", "Second").forEachIndexed { at, name ->
                        val action: ActionEntity? = settings.actions(catalog).getOrNull(at)
                        row(name, sign = action?.symbol ?: "sparkles", value = action?.label(catalog) ?: "Choose") { picking = at }
                    }
                }
                if (receiver == PictureWidgetReceiver::class.java.name) Section("Camera", footer = "Everybody who sees your home screen sees the picture. It is a new one about every half hour, or when you tap the arrow. This phone keeps only the last.") {
                    switch("Show the camera picture", settings.camera, sign = "camera.fill") { on -> set(settings.copy(camera = on)); if (on) NewsWork.now(applicationContext) }
                }
                Button(::finish, Modifier.fillMaxWidth()) { Text("Done") }
            }
        }
    }
}
