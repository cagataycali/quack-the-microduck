package technology.tiny.quack.system

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import technology.tiny.quack.MainActivity
import technology.tiny.quack.R
import technology.tiny.quack.kit.Catalog
import technology.tiny.quack.kit.Order

/** What a long press on the app's icon shows: Stop, Talk, Ask, and the ducks by name. Each can also be dragged to the home screen. */
object LauncherShortcuts {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> android.util.Log.w("Quack", "No shortcuts", e) })

    fun update(context: Context) { scope.launch { write(context, Catalog.saved()) } }
    private suspend fun write(context: Context, catalog: Catalog) {
        if (catalog.ducks.isEmpty()) {
            // Those that a person dragged to the home screen stay there. They would only fail, so they turn grey and say why.
            val gone = ShortcutManagerCompat.getShortcuts(context, ShortcutManagerCompat.FLAG_MATCH_PINNED or ShortcutManagerCompat.FLAG_MATCH_DYNAMIC).map { it.id }
            ShortcutManagerCompat.removeAllDynamicShortcuts(context)
            if (gone.isNotEmpty()) ShortcutManagerCompat.disableShortcuts(context, gone, "Pair Quack with your dashboard first.")
            return
        }
        val stop = basic(context, "stop", R.string.shortcut_stop, R.string.shortcut_stop_long, "stop.fill", OrderActivity.intent(context, Order(Order.Kind.stop)), red = true)
        val talk = basic(context, "talk", R.string.shortcut_talk, R.string.shortcut_talk_long, "mic.fill", OrderActivity.intent(context, Order(Order.Kind.talk)))
        val ask = basic(context, "ask", R.string.shortcut_ask, R.string.shortcut_ask_long, "text.bubble.fill", link(context, "quack://open/talk"))
        val ducks = catalog.ducks.map { duck ->
            Portrait.load(duck.id)
            ShortcutInfoCompat.Builder(context, "duck ${duck.id}").setShortLabel(duck.name).setLongLabel(duck.name)
                .setIcon(IconCompat.createWithAdaptiveBitmap(Sign.portrait(duck.id, duck.color))).setIntent(link(context, "quack://duck/${Uri.encode(duck.id)}/duck")).build()
        }
        // Launchers show four of them. One duck is on the first screen anyway, several are worth a place.
        val all = if (ducks.size > 1) listOf(stop, talk) + ducks + ask else listOf(stop, talk, ask) + ducks
        val room = ShortcutManagerCompat.getMaxShortcutCountPerActivity(context)
        val shown = all.take(room).mapIndexed { rank, one -> ShortcutInfoCompat.Builder(one).setRank(rank).build() }
        ShortcutManagerCompat.enableShortcuts(context, shown)
        ShortcutManagerCompat.setDynamicShortcuts(context, shown)
    }
    private fun basic(context: Context, id: String, short: Int, long: Int, sign: String, intent: Intent, red: Boolean = false) =
        ShortcutInfoCompat.Builder(context, id).setShortLabel(context.getString(short)).setLongLabel(context.getString(long)).setIcon(icon(context, sign, red)).setIntent(intent).build()

    /** One command as an icon on the home screen. */
    fun of(context: Context, order: Order, title: String): ShortcutInfoCompat =
        ShortcutInfoCompat.Builder(context, "order " + order.json.line).setShortLabel(title).setLongLabel(title)
            .setIcon(icon(context, order.symbol, order.kind == Order.Kind.stop)).setIntent(OrderActivity.intent(context, order)).build()

    fun canPin(context: Context): Boolean = ShortcutManagerCompat.isRequestPinShortcutSupported(context)
    /** The launcher asks the person where it should go. */
    fun pin(context: Context, order: Order, title: String) { ShortcutManagerCompat.requestPinShortcut(context, of(context, order, title), null) }

    private fun icon(context: Context, sign: String, red: Boolean) = IconCompat.createWithAdaptiveBitmap(Sign.onDisc(sign, context.getColor(if (red) R.color.stop else R.color.green)))
    private fun link(context: Context, address: String) = Intent(Intent.ACTION_VIEW, Uri.parse(address), context, MainActivity::class.java)
}
