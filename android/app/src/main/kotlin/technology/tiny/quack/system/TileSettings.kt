package technology.tiny.quack.system

import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import technology.tiny.quack.MainActivity
import technology.tiny.quack.app.QuackTheme
import technology.tiny.quack.app.Section
import technology.tiny.quack.kit.ActionEntity
import technology.tiny.quack.kit.Catalog
import technology.tiny.quack.kit.JSON
import technology.tiny.quack.kit.Order
import technology.tiny.quack.kit.Reads
import technology.tiny.quack.kit.Vault
import technology.tiny.quack.kit.Writes
import technology.tiny.quack.kit.keep
import technology.tiny.quack.kit.read
import technology.tiny.quack.kit.sparse

/** What the person chose for a tile: the duck of "Wake or rest" and "Thinker", and the command of "Duck action". */
data class TileSettings(val duck: String? = null, val order: Order? = null) : Writes {
    override val json: JSON get() = sparse("duck" to duck, "order" to order)
    companion object : Reads<TileSettings> {
        const val WAKE = "tile wake"
        const val ACTION = "tile action"
        const val THINKER = "tile thinker"
        override fun read(json: JSON): TileSettings = TileSettings(json["duck"].string, Order.read(json["order"]))
        fun of(tile: String): TileSettings = Vault.defaults.read(tile, TileSettings) ?: TileSettings()
        fun save(tile: String, settings: TileSettings) = Vault.defaults.keep(tile, settings)
        /** Another dashboard has other ducks. */
        fun clear() { for (tile in listOf(WAKE, ACTION, THINKER)) Vault.defaults[tile] = null }
    }
}

/** Opens when the person holds a tile in Quick Settings. Tiles without a choice lead to the page about all of this. */
class TileSettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        val held = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_COMPONENT_NAME, ComponentName::class.java) else intent.getParcelableExtra(Intent.EXTRA_COMPONENT_NAME)
        val tile = when (held?.className) {
            WakeTile::class.java.name -> TileSettings.WAKE
            ActionTile::class.java.name -> TileSettings.ACTION
            ThinkerTile::class.java.name -> TileSettings.THINKER
            else -> null
        }
        if (tile == null) {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("quack://open/shortcuts"), this, MainActivity::class.java))
            return finish()
        }
        enableEdgeToEdge()
        setContent { QuackTheme { Settings(tile) } }
    }
    @Composable
    private fun Settings(tile: String) {
        val catalog = remember { Catalog.saved() }
        var settings by remember { mutableStateOf(TileSettings.of(tile)) }
        fun set(new: TileSettings) { settings = new; TileSettings.save(tile, new); Board.changed(applicationContext) }
        val duck = catalog.ducks.firstOrNull { it.id == settings.duck }
        val title = getString(when (tile) { TileSettings.WAKE -> technology.tiny.quack.R.string.tile_wake; TileSettings.ACTION -> technology.tiny.quack.R.string.tile_action; else -> technology.tiny.quack.R.string.tile_thinker })
        PlainPage(title, ::finish) { room ->
            if (catalog.ducks.isEmpty()) return@PlainPage Text("Open Quack and pair it with your dashboard first.", Modifier.padding(room).padding(24.dp))
            val choice: @Composable () -> Unit = {
                Section(footer = if (duck == null) "It follows the duck you looked at last in Quack." else "") {
                    choice("Duck", duck, listOf(null) + catalog.ducks, { it?.name ?: "Last shown" }, sign = "bird.fill") { new -> set(TileSettings(new?.id, settings.order?.copy(duck = new?.id))) }
                }
            }
            if (tile != TileSettings.ACTION) return@PlainPage Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(room).padding(16.dp), Arrangement.spacedBy(16.dp)) { choice() }
            val now = settings.order ?: ActionEntity.usual(0, catalog)?.let { Order.make(it, duck?.id) }
            Column(Modifier.padding(top = room.calculateTopPadding())) {
                Column(Modifier.padding(16.dp)) { choice() }
                ActionPicker(Picks.all(duck, catalog), now, androidx.compose.foundation.layout.PaddingValues(bottom = room.calculateBottomPadding()), Modifier.weight(1f)) { pick -> set(TileSettings(duck?.id, pick.order)); finish() }
            }
        }
    }
}
