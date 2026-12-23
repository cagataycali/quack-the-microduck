package technology.tiny.quack.system.widget

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.LocalSize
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
import technology.tiny.quack.kit.ActionEntity
import technology.tiny.quack.kit.Age
import technology.tiny.quack.kit.Glance
import technology.tiny.quack.kit.News
import technology.tiny.quack.kit.Order
import technology.tiny.quack.system.Board
import technology.tiny.quack.system.Outcomes

/** One duck, with Stop and the two actions its person chose. */
class DuckWidget : QuackWidget(setOf(chip, bar, small, medium, large, huge), shop = medium) {
    @Composable
    override fun Face(shown: Board.Shown, settings: WidgetSettings) {
        val context = LocalContext.current
        val size = LocalSize.current
        val news = shown.glance
        val bird = News.bird(settings.duck, news, shown.last)
        if (bird == null || news == null) return EmptyNest(size.height >= medium.height)
        val look = Look(bird, news, settings.actions(shown.catalog), shown.outcome)
        Nest(bird.color, duckLink(context, bird.id), bird.spoken(look.stale), if (size.height < small.height && size.height < medium.height) 6.dp else 14.dp) {
            when {
                size.height < medium.height -> if (size.width < bar.width) Chip(look) else Bar(look)
                size.width < medium.width -> Small(look)
                size.height < large.height -> Medium(look)
                else -> Large(look, wide = size.width >= huge.width)
            }
        }
    }
    private class Look(val bird: Glance.Bird, val news: Glance, val actions: List<ActionEntity>, val outcome: Outcomes.Outcome?) {
        val stale = Age(news.date).isStale
        val faded = stale || !bird.online
    }
    @Composable
    private fun Name(look: Look, size: Float, modifier: GlanceModifier = GlanceModifier) = Column(modifier) {
        Words(look.bird.name, size, bold = true)
        MoodLine(look.bird, look.stale, outcome = look.outcome)
    }
    @Composable
    private fun Stop() = RoundAction("stop.fill", "Stop all ducks", does(LocalContext.current, Order(Order.Kind.stop)), stop = true)
    @Composable
    private fun Round(look: Look, action: ActionEntity) = RoundAction(action.symbol, action.label(), does(LocalContext.current, Order.make(action, look.bird.id)))

    @Composable
    private fun Chip(look: Look) = Row(GlanceModifier.fillMaxSize().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) { Name(look, 15f, GlanceModifier.defaultWeight()); Stop() }
    @Composable
    private fun Bar(look: Look) = Row(GlanceModifier.fillMaxSize().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        DuckPicture(look.bird, GlanceModifier.width(38.dp).fillMaxHeight(), look.faded)
        Spacer(GlanceModifier.width(8.dp))
        Name(look, 15f, GlanceModifier.defaultWeight())
        for (action in look.actions.take(1)) Round(look, action)
        Stop()
    }
    @Composable
    private fun Small(look: Look) {
        Box(GlanceModifier.fillMaxSize().padding(bottom = 32.dp), Alignment.BottomEnd) { DuckPicture(look.bird, GlanceModifier.size(58.dp, 66.dp), look.faded) }
        Column(GlanceModifier.fillMaxSize()) {
            Row(GlanceModifier.fillMaxWidth()) { Name(look, 17f, GlanceModifier.defaultWeight()); Ring(look.bird.battery, 34.dp) }
            Heard(look.news.date)
            Spacer(GlanceModifier.defaultWeight())
            Row(GlanceModifier.fillMaxWidth()) {
                for (action in look.actions.take(1)) Round(look, action)
                Spacer(GlanceModifier.defaultWeight())
                Stop()
            }
        }
    }
    @Composable
    private fun Medium(look: Look) = Row(GlanceModifier.fillMaxSize()) {
        Box(GlanceModifier.defaultWeight().fillMaxHeight()) {
            Box(GlanceModifier.fillMaxSize(), Alignment.BottomEnd) { DuckPicture(look.bird, GlanceModifier.size(78.dp, 88.dp), look.faded) }
            Column(GlanceModifier.fillMaxSize()) {
                Row(GlanceModifier.fillMaxWidth()) { Name(look, 18f, GlanceModifier.defaultWeight()); Ring(look.bird.battery, 36.dp) }
                Spacer(GlanceModifier.defaultWeight())
                Heard(look.news.date)
            }
        }
        Spacer(GlanceModifier.width(12.dp))
        Column(GlanceModifier.defaultWeight().fillMaxHeight()) { Tiles(look, listOf(false, true)) }
    }
    @Composable
    private fun Large(look: Look, wide: Boolean) = Column(GlanceModifier.fillMaxSize()) {
        val duck = look.bird
        Box(GlanceModifier.fillMaxWidth().defaultWeight()) {
            // Beside the battery, not behind it.
            Box(GlanceModifier.fillMaxSize().padding(end = if (wide) 0.dp else 44.dp), if (wide) Alignment.Center else Alignment.BottomEnd) { DuckPicture(duck, GlanceModifier.fillMaxHeight().width(if (wide) 200.dp else 110.dp), look.faded) }
            Column(GlanceModifier.fillMaxSize()) {
                Row(GlanceModifier.fillMaxWidth()) { Name(look, 22f, GlanceModifier.defaultWeight()); Ring(duck.battery, 46.dp) }
                if (duck.thinker) Fact("brain", "Thinker")
                if (duck.call) Fact("phone.fill", "In a call")
                Spacer(GlanceModifier.defaultWeight())
                Heard(look.news.date, 12f)
            }
        }
        Spacer(GlanceModifier.height(8.dp))
        Column(GlanceModifier.fillMaxWidth().height(116.dp)) { Tiles(look, listOf(false, true), all = true) }
    }
    @Composable
    private fun Fact(sign: String, text: String) = Row(GlanceModifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Symbol(sign, 15.dp, Ink.green); Spacer(GlanceModifier.width(4.dp)); Words(text, 12f, Ink.green, bold = true)
    }
    /** The chosen actions above, Talk and Stop below. With `all` there is room for the chat and the map too. */
    @Composable
    private fun androidx.glance.layout.ColumnScope.Tiles(look: Look, rows: List<Boolean>, all: Boolean = false) {
        val context = LocalContext.current
        for (below in rows) {
            if (below) Spacer(GlanceModifier.height(8.dp))
            Row(GlanceModifier.fillMaxWidth().defaultWeight()) {
                val tile = GlanceModifier.defaultWeight().fillMaxHeight()
                if (below) {
                    TileAction("mic.fill", "Talk", does(context, Order(Order.Kind.talk, look.bird.id)), tile, about = "Talk to ${look.bird.name}")
                    if (all) { Spacer(GlanceModifier.width(8.dp)); TileAction("map.fill", "Map", duckLink(context, look.bird.id, "map"), tile) }
                    Spacer(GlanceModifier.width(8.dp))
                    TileAction("stop.fill", "Stop", does(context, Order(Order.Kind.stop)), tile, stop = true, about = "Stop all ducks")
                } else {
                    look.actions.forEachIndexed { at, action ->
                        if (at > 0) Spacer(GlanceModifier.width(8.dp))
                        TileAction(action.symbol, action.label(), does(context, Order.make(action, look.bird.id)), tile)
                    }
                    if (all) { Spacer(GlanceModifier.width(8.dp)); TileAction("text.bubble.fill", "Ask", duckLink(context, look.bird.id, "talk"), tile, about = "Ask ${look.bird.name}") }
                }
            }
        }
    }
}
