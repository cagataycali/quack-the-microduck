package technology.tiny.quack.system.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.PreviewSizeMode
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.provideContent
import technology.tiny.quack.kit.Catalog
import technology.tiny.quack.kit.News
import technology.tiny.quack.system.Board

/** What every widget of Quack does the same: it shows the [Board] and its own settings, and a made-up duck in the launcher's list. */
abstract class QuackWidget(private val sizes: Set<DpSize>, private val shop: DpSize) : GlanceAppWidget() {
    override val sizeMode: SizeMode get() = SizeMode.Responsive(sizes)
    override val previewSizeMode: PreviewSizeMode get() = SizeMode.Responsive(setOf(shop))

    /** The size that Android would take for this much room. */
    internal fun fits(room: DpSize): DpSize = sizes.filter { it.width <= room.width && it.height <= room.height }.maxByOrNull { it.width.value * it.height.value } ?: sizes.first()

    @Composable
    internal abstract fun Face(shown: Board.Shown, settings: WidgetSettings)

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val number = GlanceAppWidgetManager(context).getAppWidgetId(id)
        Board.prepare()
        provideContent {
            val shown by Board.now.collectAsState()
            Face(shown, remember(shown.version) { WidgetSettings.of(number) })
        }
    }
    override suspend fun providePreview(context: Context, widgetCategory: Int) = provideContent { Face(example, WidgetSettings()) }
    override suspend fun onDelete(context: Context, glanceId: GlanceId) = WidgetSettings.forget(GlanceAppWidgetManager(context).getAppWidgetId(glanceId))

    companion object {
        /** A name that no real duck has, so its picture is the one that comes with the app. */
        private val example: Board.Shown
            get() = Board.Shown(News.example, Catalog(sounds = listOf("quack"), liked = listOf("sound:quack", "step:look up")).example(), null, null, 0)
        private fun Catalog.example() = copy(ducks = News.example.birds.map { Catalog.Entry(it.id, it.name, it.color, true, true, emptyList(), emptyList(), emptyList()) })

        // From two by one cells to a quarter of a tablet. Android takes the largest that fits.
        internal val chip = DpSize(110.dp, 48.dp)
        internal val bar = DpSize(230.dp, 48.dp)
        internal val small = DpSize(130.dp, 130.dp)
        /** Three cells wide. */
        internal val square = DpSize(200.dp, 120.dp)
        internal val medium = DpSize(250.dp, 120.dp)
        internal val large = DpSize(250.dp, 230.dp)
        internal val huge = DpSize(420.dp, 230.dp)
    }
}
