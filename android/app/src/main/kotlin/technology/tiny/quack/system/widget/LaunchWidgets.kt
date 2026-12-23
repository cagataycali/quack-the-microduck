package technology.tiny.quack.system.widget

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import technology.tiny.quack.R
import technology.tiny.quack.kit.Glance
import technology.tiny.quack.kit.News
import technology.tiny.quack.kit.Order
import technology.tiny.quack.system.Board

/** One tap to the chat. The wide one also leads into a call. */
class AskWidget : QuackWidget(setOf(chip, bar, small, medium), shop = small) {
    @Composable
    override fun Face(shown: Board.Shown, settings: WidgetSettings) {
        val context = LocalContext.current
        val size = LocalSize.current
        val bird = News.bird(settings.duck, shown.glance, shown.last)
        val name = bird?.name ?: "your duck"
        val low = size.height < medium.height
        Nest(bird?.color, if (bird != null) duckLink(context, bird.id, "talk") else link(context, "quack://open/talk"), "Ask $name", if (low) 6.dp else 14.dp) {
            if (low) Row(GlanceModifier.fillMaxSize().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                DuckPicture(bird, GlanceModifier.width(38.dp).fillMaxHeight())
                Spacer(GlanceModifier.width(8.dp))
                Words("Ask $name…", 15f, Ink.sub, modifier = GlanceModifier.defaultWeight())
                if (size.width >= bar.width) Mic(bird, name)
            } else if (size.width < medium.width) {
                Box(GlanceModifier.fillMaxSize(), Alignment.BottomEnd) { DuckPicture(bird, GlanceModifier.size(66.dp, 74.dp)) }
                // A duck with a speech bubble that waits for words.
                Column(GlanceModifier.fillMaxWidth().background(ImageProvider(R.drawable.widget_tile), colorFilter = ColorFilter.tint(Ink.field)).padding(horizontal = 12.dp, vertical = 9.dp)) {
                    Words("Ask $name", 15f, bold = true)
                    Words("anything…", 14f, Ink.sub)
                }
            } else {
                Box(GlanceModifier.fillMaxSize().padding(bottom = 40.dp), Alignment.TopEnd) { DuckPicture(bird, GlanceModifier.size(76.dp, 84.dp)) }
                Column(GlanceModifier.fillMaxSize()) {
                    Words("What should $name do?", 18f, bold = true, lines = 2, modifier = GlanceModifier.padding(end = 84.dp))
                    Spacer(GlanceModifier.defaultWeight())
                    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(GlanceModifier.defaultWeight().height(48.dp).background(ImageProvider(R.drawable.widget_pill), colorFilter = ColorFilter.tint(Ink.field)).padding(horizontal = 16.dp), Alignment.CenterStart) { Words("Ask $name…", 15f, Ink.sub) }
                        Spacer(GlanceModifier.width(8.dp))
                        Mic(bird, name)
                    }
                }
            }
        }
    }
}
/** One tap into a voice call. */
class TalkWidget : QuackWidget(setOf(chip, small), shop = small) {
    @Composable
    override fun Face(shown: Board.Shown, settings: WidgetSettings) {
        val context = LocalContext.current
        val bird = News.bird(settings.duck, shown.glance, shown.last)
        val name = bird?.name ?: "your duck"
        val low = LocalSize.current.height < small.height
        Nest(bird?.color, does(context, Order(Order.Kind.talk, bird?.id)), "Talk to $name", if (low) 6.dp else 14.dp) {
            if (low) Row(GlanceModifier.fillMaxSize().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Words("Talk to $name", 14f, bold = true, lines = 2, modifier = GlanceModifier.defaultWeight())
                Mic(bird, name)
            } else {
                Box(GlanceModifier.fillMaxSize(), Alignment.BottomEnd) { DuckPicture(bird, GlanceModifier.size(84.dp, 92.dp)) }
                Column(GlanceModifier.fillMaxSize()) {
                    Words("Talk", 19f, bold = true)
                    Words("to $name", 13f, Ink.sub)
                    Spacer(GlanceModifier.defaultWeight())
                    Mic(bird, name)
                }
            }
        }
    }
}
@Composable
private fun Mic(bird: Glance.Bird?, name: String) = RoundAction("mic.fill", "Talk to $name", does(LocalContext.current, Order(Order.Kind.talk, bird?.id)), go = true, size = 46.dp)
