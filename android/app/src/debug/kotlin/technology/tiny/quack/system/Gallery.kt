package technology.tiny.quack.system

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.os.Bundle
import android.util.TypedValue
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.compose
import androidx.glance.appwidget.composeForPreview
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import technology.tiny.quack.system.widget.AskWidget
import technology.tiny.quack.system.widget.DuckWidget
import technology.tiny.quack.system.widget.FlockWidget
import technology.tiny.quack.system.widget.PictureWidget
import technology.tiny.quack.system.widget.QuackWidget
import technology.tiny.quack.system.widget.TalkWidget

/**
 * Only in debug builds: a widget in the sizes of a launcher's grid, as RemoteViews, one under another.
 *
 *     adb shell am start -n technology.tiny.quack/.system.Gallery --es widget duck --ei from 0
 *     … --ez example true    what the launcher's list shows
 */
@OptIn(ExperimentalGlanceRemoteViewsApi::class)
class Gallery : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(12), px(48), px(12), px(48)) }
        setContentView(ScrollView(this).apply { setBackgroundColor(0xFF6E8FA8.toInt()); addView(column) })
        val widget: QuackWidget = when (intent.getStringExtra("widget")) { "flock" -> FlockWidget(); "ask" -> AskWidget(); "talk" -> TalkWidget(); "picture" -> PictureWidget(); else -> DuckWidget() }
        // As a Pixel gives them, in dp, for 2×1, 4×1, 2×2, 3×2, 4×2, 4×3 and a tablet.
        val sizes = listOf(DpSize(156.dp, 68.dp), DpSize(330.dp, 68.dp), DpSize(156.dp, 160.dp), DpSize(243.dp, 160.dp), DpSize(330.dp, 160.dp), DpSize(330.dp, 256.dp), DpSize(480.dp, 300.dp))
        lifecycleScope.launch {
            for (size in sizes.drop(intent.getIntExtra("from", 0)).take(intent.getIntExtra("count", 9))) {
                val options = Bundle().apply {
                    putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, size.width.value.toInt()); putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, size.width.value.toInt())
                    putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, size.height.value.toInt()); putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, size.height.value.toInt())
                }
                val views = if (intent.getBooleanExtra("example", false)) widget.composeForPreview(this@Gallery, AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN)
                    else widget.compose(this@Gallery, options = options, size = widget.fits(size))
                column.addView(TextView(this@Gallery).apply { text = "${size.width} × ${size.height}"; setTextColor(-1); setPadding(0, px(8), 0, px(2)) })
                val frame = FrameLayout(this@Gallery)
                frame.addView(views.apply(applicationContext, frame), FrameLayout.LayoutParams(-1, -1))
                column.addView(frame, LinearLayout.LayoutParams(px(size.width.value.toInt()), px(size.height.value.toInt())))
            }
        }
    }
    private fun px(dp: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp.toFloat(), resources.displayMetrics).toInt()
}
