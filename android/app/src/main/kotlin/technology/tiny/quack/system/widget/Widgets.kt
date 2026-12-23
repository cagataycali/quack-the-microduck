package technology.tiny.quack.system.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.updateAll
import kotlin.reflect.KClass
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import technology.tiny.quack.BuildConfig
import technology.tiny.quack.kit.News
import technology.tiny.quack.kit.Vault
import technology.tiny.quack.system.NewsWork

// The launcher knows widgets by these names. A changed name would take the widget from everybody's home screen.
abstract class QuackWidgetReceiver(override val glanceAppWidget: GlanceAppWidget) : GlanceAppWidgetReceiver() {
    override fun onEnabled(context: Context) { super.onEnabled(context); NewsWork.plan(context); NewsWork.now(context) }
    override fun onDisabled(context: Context) { super.onDisabled(context); NewsWork.plan(context) }
}
class DuckWidgetReceiver : QuackWidgetReceiver(DuckWidget())
class FlockWidgetReceiver : QuackWidgetReceiver(FlockWidget())
class PictureWidgetReceiver : QuackWidgetReceiver(PictureWidget())
class AskWidgetReceiver : QuackWidgetReceiver(AskWidget())
class TalkWidgetReceiver : QuackWidgetReceiver(TalkWidget())

object Widgets {
    private class Kind(val receiver: KClass<out GlanceAppWidgetReceiver>, val widget: GlanceAppWidget)
    private val kinds = listOf(
        Kind(DuckWidgetReceiver::class, DuckWidget()), Kind(FlockWidgetReceiver::class, FlockWidget()), Kind(PictureWidgetReceiver::class, PictureWidget()),
        Kind(AskWidgetReceiver::class, AskWidget()), Kind(TalkWidgetReceiver::class, TalkWidget()),
    )
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> Log.w("Quack", "A widget was not drawn", e) })
    /** One look at all of them at a time, and only one more waits. */
    private val wishes = Channel<Context>(Channel.CONFLATED)
    init { scope.launch { for (context in wishes) for (kind in kinds) if (kind.isPlaced(context)) try { kind.widget.updateAll(context); Log.d("Quack", "Drew the widget ${kind.widget.javaClass.simpleName}") } catch (e: IllegalStateException) { Log.w("Quack", "A widget was not drawn", e) } } }

    fun redraw(context: Context) { wishes.trySend(context.applicationContext) }

    private fun Kind.isPlaced(context: Context): Boolean = placed(context, receiver.java).isNotEmpty()
    private fun placed(context: Context, receiver: Class<*>): IntArray =
        AppWidgetManager.getInstance(context)?.getAppWidgetIds(ComponentName(context, receiver)) ?: IntArray(0)
    fun any(context: Context): Boolean = kinds.any { it.isPlaced(context) }
    /** Back to how each was placed: their ducks are gone, and the camera of another home needs a new yes. */
    fun forget(context: Context) { for (kind in kinds) placed(context, kind.receiver.java).forEach(WidgetSettings::forget) }
    /** The ducks whose camera a widget shows. */
    fun cameras(context: Context): List<String> = placed(context, PictureWidgetReceiver::class.java).map(WidgetSettings::of).filter { it.camera }.mapNotNull { News.bird(it.duck, technology.tiny.quack.kit.Glance.saved())?.id }.distinct()

    /** Pictures of the widgets for the launcher's list. Android 15 and later draw them from this, once for each version of the app. */
    suspend fun previews(context: Context) {
        if (Build.VERSION.SDK_INT < 35 || Vault.defaults[PREVIEWS] == VERSION) return
        val manager = GlanceAppWidgetManager(context)
        // Android takes only a few of them in an hour. What is left is done the next time.
        for (kind in kinds) if (manager.setWidgetPreviews(kind.receiver) != GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS) return
        Vault.defaults[PREVIEWS] = VERSION
    }
    private const val PREVIEWS = "widget previews"
    private val VERSION = BuildConfig.VERSION_CODE.toString()
}
