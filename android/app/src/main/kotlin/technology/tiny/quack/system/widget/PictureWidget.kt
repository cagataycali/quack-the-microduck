package technology.tiny.quack.system.widget

import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.actionParametersOf
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import java.util.Date
import technology.tiny.quack.R
import technology.tiny.quack.kit.Age
import technology.tiny.quack.kit.News
import technology.tiny.quack.system.Album
import technology.tiny.quack.system.Board

/** The last camera picture. Shown only when its person switched it on in the widget's settings. */
class PictureWidget : QuackWidget(setOf(small, medium, large), shop = medium) {
    @Composable
    override fun Face(shown: Board.Shown, settings: WidgetSettings) {
        val context = LocalContext.current
        val size = LocalSize.current
        val bird = News.bird(settings.duck, shown.glance, shown.last) ?: return EmptyNest(true)
        val picture = if (settings.camera) Album.kept(bird.id) else null
        val taken = Album.date(bird.id)
        val wide = size.width >= medium.width
        if (picture == null || taken == null) return Nest(bird.color, duckLink(context, bird.id, "drive")) {
            if (wide) Box(GlanceModifier.fillMaxSize(), Alignment.BottomEnd) { DuckPicture(bird, GlanceModifier.size(84.dp, 92.dp)) }
            Column(GlanceModifier.fillMaxSize().padding(end = if (wide) 88.dp else 0.dp)) {
                Symbol(if (settings.camera) "camera.fill" else "eye.slash", 22.dp, Ink.green)
                Spacer(GlanceModifier.height(4.dp))
                Words(if (settings.camera) "No picture yet" else "The camera is off here", 15f, bold = true, lines = 2)
                Words(if (settings.camera) "${bird.name} sent none." else "Hold this widget, open its settings and switch it on.", 12f, Ink.sub, lines = 4)
            }
        }
        val time = Age.stamp(taken) { DateFormat.getTimeFormat(context).format(Date.from(it)) }
        Nest(bird.color, duckLink(context, bird.id, "drive"), "What ${bird.name} saw, $time", padding = 0.dp) {
            Image(ImageProvider(picture), null, GlanceModifier.fillMaxSize().cornerRadius(R.dimen.widget_corner), ContentScale.Crop)
            Column(GlanceModifier.fillMaxSize()) {
                Spacer(GlanceModifier.defaultWeight())
                Row(GlanceModifier.fillMaxWidth().background(ImageProvider(R.drawable.widget_shade)).padding(start = 14.dp, end = 4.dp, top = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(GlanceModifier.defaultWeight()) { Words(bird.name, 15f, Ink.white, bold = true); Words(time, 12f, Ink.white) }
                    RoundAction("arrow.clockwise", "Take a new picture", actionRunCallback<Refresh>(actionParametersOf(Refresh.camera to true)), size = 36.dp, over = true)
                }
            }
        }
    }
}
