package technology.tiny.quack.system

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import technology.tiny.quack.kit.Age
import technology.tiny.quack.kit.ActionEntity
import technology.tiny.quack.kit.Catalog
import technology.tiny.quack.kit.Consent
import technology.tiny.quack.kit.Glance
import technology.tiny.quack.kit.News
import technology.tiny.quack.kit.Order
import technology.tiny.quack.kit.Vault

/**
 * A button in Quick Settings. It is drawn from what the phone knows whenever the person opens the panel; only then it
 * asks the dashboard once. A tap carries the order out in [QuackService], and the tile says what came of it.
 */
abstract class QuackTile(private val sign: String) : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watching: Job? = null

    /** What it shows for this duck, and what a tap does. Null when there is nothing to do yet. */
    internal abstract fun face(shown: Board.Shown, bird: Glance.Bird?): Face?
    internal class Face(val order: Order, val name: String, val about: String, val on: Boolean = false, val sign: String? = null)
    /** The duck chosen for this tile. The simple ones follow the duck last shown. */
    protected open val duck: String? get() = null

    override fun onStartListening() {
        watching?.cancel()
        watching = scope.launch {
            launch { Board.now.collectLatest(::draw) }
            if (asks && Vault.load() != null) { News.load(fresh = 10.0); Board.changed(this@QuackTile) }
        }
    }
    /** Shows something that changes at the dashboard. */
    protected open val asks: Boolean get() = false
    override fun onStopListening() { watching?.cancel() }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    private fun face(shown: Board.Shown): Face? = if (shown.catalog.ducks.isEmpty()) null else face(shown, News.bird(duck, shown.glance, shown.last))
    private fun draw(shown: Board.Shown) {
        val tile = qsTile ?: return
        val face = face(shown)
        val outcome = shown.outcome?.takeIf { it.order == face?.order }
        tile.state = when { face == null -> Tile.STATE_UNAVAILABLE; face.on || outcome?.state is Outcomes.State.Running -> Tile.STATE_ACTIVE; else -> Tile.STATE_INACTIVE }
        tile.icon = Icon.createWithBitmap(Sign.bitmap(face?.sign ?: sign))
        if (face != null) tile.label = face.name
        val under = outcome?.line ?: face?.about ?: "Pair Quack first"
        // Before Android 10 a tile has one line. What became of a tap matters more than its name.
        if (Build.VERSION.SDK_INT >= 29) tile.subtitle = under else if (outcome != null || face == null) tile.label = under
        tile.contentDescription = listOfNotNull(face?.name, under).filter { it.isNotEmpty() }.joinToString(", ")
        tile.updateTile()
    }
    override fun onClick() {
        val order = face(Board.now.value)?.order ?: return
        val go = {
            if (order.kind.opens || order.question() != null) show(OrderActivity.intent(this, order)) else QuackService.order(this, order)
        }
        // Stop, a look and a sound work on a locked phone. Android asks for the finger or the code first for the rest.
        if (order.isFree || !isLocked) go() else unlockAndRun { go() }
    }
    @Suppress("DEPRECATION")
    private fun show(intent: Intent) {
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        else startActivityAndCollapse(intent)
    }
}

class StopTile : QuackTile("stop.fill") {
    override fun face(shown: Board.Shown, bird: Glance.Bird?) = Face(Order(Order.Kind.stop), getString(technology.tiny.quack.R.string.tile_stop), if (shown.catalog.ducks.size > 1) "All ducks" else "")
}
class TalkTile : QuackTile("mic.fill") {
    override fun face(shown: Board.Shown, bird: Glance.Bird?) = Face(Order(Order.Kind.talk, bird?.id), "Talk to ${bird?.name ?: "duck"}", "", on = bird?.call == true)
}
/** Wakes a duck that rests, and lets one rest that is awake. A real one asks first, in the small window. */
class WakeTile : QuackTile("power") {
    override val asks get() = true
    override val duck get() = TileSettings.of(TileSettings.WAKE).duck
    override fun face(shown: Board.Shown, bird: Glance.Bird?): Face? {
        bird ?: return null
        val up = !bird.rests
        return Face(Order(Order.Kind.wake, bird.id, on = !up), bird.name, if (!bird.online) "Offline" else if (up) "Awake. Tap to rest" else "Rests. Tap to wake", on = up && bird.online, sign = if (up) "sun.max.fill" else "moon.fill")
    }
}
/** One thing the person chose, such as a sound. */
class ActionTile : QuackTile("sparkles") {
    override val duck get() = TileSettings.of(TileSettings.ACTION).duck
    override fun face(shown: Board.Shown, bird: Glance.Bird?): Face? {
        val order = TileSettings.of(TileSettings.ACTION).order ?: ActionEntity.usual(0, shown.catalog)?.let { Order.make(it) } ?: return null
        val name = order.duck?.let { id -> shown.catalog.ducks.firstOrNull { it.id == id }?.name } ?: bird?.name.orEmpty()
        return Face(order, order.label(shown.catalog), name, sign = order.symbol)
    }
}
class ThinkerTile : QuackTile("brain") {
    override val asks get() = true
    override val duck get() = TileSettings.of(TileSettings.THINKER).duck
    override fun face(shown: Board.Shown, bird: Glance.Bird?): Face? {
        bird ?: return null
        val old = shown.glance?.let { Age(it.date).isStale } != false
        val about = when {
            // It was pressed before the person allowed the AI service. A tile cannot ask.
            Consent.phone.wanted(within = 60.0) == technology.tiny.quack.kit.SharedKind.thinker -> "Open Quack first"
            old -> bird.name
            else -> "${bird.name}: ${if (bird.thinker) "on" else "off"}"
        }
        return Face(Order(Order.Kind.thinker, bird.id, on = !bird.thinker), getString(technology.tiny.quack.R.string.tile_thinker), about, on = bird.thinker && !old)
    }
}

object Tiles {
    val all = listOf(StopTile::class.java, TalkTile::class.java, WakeTile::class.java, ActionTile::class.java, ThinkerTile::class.java)
    /** Asks Android to put it into Quick Settings, from Android 13 on. `done` is true when it is there now. */
    fun add(context: Context, tile: Class<out QuackTile>, name: Int, sign: Int, done: (Boolean) -> Unit) {
        if (Build.VERSION.SDK_INT < 33) return done(false)
        val bar = context.getSystemService(android.app.StatusBarManager::class.java) ?: return done(false)
        bar.requestAddTileService(ComponentName(context, tile), context.getString(name), Icon.createWithResource(context, sign), context.mainExecutor) { result ->
            done(result == android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED || result == android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED)
        }
    }
}
