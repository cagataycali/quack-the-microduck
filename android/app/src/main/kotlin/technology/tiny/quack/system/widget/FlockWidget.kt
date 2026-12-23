package technology.tiny.quack.system.widget

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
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
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.unit.ColorProvider
import technology.tiny.quack.R
import technology.tiny.quack.kit.Age
import technology.tiny.quack.kit.Glance
import technology.tiny.quack.kit.Order
import technology.tiny.quack.kit.sentence
import technology.tiny.quack.kit.status
import technology.tiny.quack.system.Board
import technology.tiny.quack.system.Outcomes

/** Every duck at a glance. */
class FlockWidget : QuackWidget(setOf(chip, bar, small, square, medium, large, huge), shop = medium) {
    @Composable
    override fun Face(shown: Board.Shown, settings: WidgetSettings) {
        val context = LocalContext.current
        val size = LocalSize.current
        val news = shown.glance
        val birds = news?.birds.orEmpty()
        if (news == null || birds.isEmpty()) return EmptyNest(size.height >= medium.height)
        val stale = Age(news.date).isStale
        val low = size.height < square.height
        Nest(birds.singleOrNull()?.color, if (birds.size == 1) duckLink(context, birds[0].id) else link(context, "quack://open/flock"), birds.joinToString(" ") { it.spoken(stale) }, if (low) 6.dp else 14.dp) {
            when {
                low -> Line(birds, news, stale, shown.outcome, wide = size.width >= bar.width)
                birds.size == 1 -> Alone(birds[0], news, stale, shown.outcome, big = size.width >= medium.width)
                size.width < square.width -> Names(birds, news, stale, shown.outcome)
                size.width < medium.width -> Few(birds, news, stale, shown.outcome)
                size.height < large.height -> Column(GlanceModifier.fillMaxSize()) {
                    Header(news, shown.outcome)
                    Spacer(GlanceModifier.height(6.dp))
                    Tiles(birds.take(if (size.width >= huge.width) 6 else 4), stale, GlanceModifier.fillMaxWidth().defaultWeight(), tall = false)
                }
                else -> Column(GlanceModifier.fillMaxSize()) {
                    Header(news, shown.outcome)
                    Spacer(GlanceModifier.height(8.dp))
                    if (birds.size <= 4) birds.chunked(2).forEachIndexed { at, row ->
                        if (at > 0) Spacer(GlanceModifier.height(10.dp))
                        Tiles(row, stale, GlanceModifier.fillMaxWidth().defaultWeight(), tall = true)
                    } else LazyColumn(GlanceModifier.fillMaxWidth().defaultWeight()) { items(birds, { it.id.hashCode().toLong() }) { Listed(it, stale) } }
                }
            }
        }
    }
    @Composable
    private fun Stop() = RoundAction("stop.fill", "Stop all ducks", does(LocalContext.current, Order(Order.Kind.stop)), stop = true)

    /** The worst news of all, or that there is none. */
    @Composable
    private fun Line(birds: List<Glance.Bird>, news: Glance, stale: Boolean, outcome: Outcomes.Outcome?, wide: Boolean) = Row(GlanceModifier.fillMaxSize().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (wide) for (bird in birds.take(3)) DuckPicture(bird, GlanceModifier.width(32.dp).fillMaxHeight(), stale || !bird.online)
        if (wide) Spacer(GlanceModifier.width(8.dp))
        val worst = birds.firstOrNull { !it.online } ?: birds.firstOrNull { it.warn }
        Column(GlanceModifier.defaultWeight()) {
            Words(if (birds.size == 1) birds[0].name else "Flock", 15f, bold = true)
            when {
                outcome != null -> Words(outcome.line, 13f, if (outcome.failed) Ink.stop else Ink.green, bold = true)
                birds.size == 1 -> MoodLine(birds[0], stale)
                else -> Words(if (stale) "Old news" else worst?.let { "${it.name}: ${it.status.lowercase()}" } ?: if (wide) "${birds.size} ducks are fine" else "All are fine", 13f, Ink.sub)
            }
        }
        if (wide) Heard(news.date)
        Stop()
    }
    @Composable
    private fun Alone(bird: Glance.Bird, news: Glance, stale: Boolean, outcome: Outcomes.Outcome?, big: Boolean) {
        Box(GlanceModifier.fillMaxSize(), Alignment.BottomEnd) { DuckPicture(bird, GlanceModifier.fillMaxHeight().width(if (big) 130.dp else 84.dp).padding(top = if (big) 26.dp else 48.dp), stale || !bird.online) }
        Column(GlanceModifier.fillMaxSize()) {
            Row(GlanceModifier.fillMaxWidth()) {
                Column(GlanceModifier.defaultWeight()) {
                    Words(bird.name, if (big) 22f else 18f, bold = true)
                    MoodLine(bird, stale, if (big) 14f else 13f, outcome)
                    if (big && bird.thinker) Words("Thinker is on", 12f, Ink.green, bold = true)
                    Heard(news.date)
                }
                Ring(bird.battery, if (big) 46.dp else 36.dp)
            }
            Spacer(GlanceModifier.defaultWeight())
            if (big) StopPill(GlanceModifier.width(96.dp).height(44.dp)) else Stop()
        }
    }
    @Composable
    private fun Header(news: Glance, outcome: Outcomes.Outcome?) = Row(GlanceModifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(GlanceModifier.defaultWeight()) {
            Words("Flock", 18f, bold = true)
            if (outcome != null) Words(outcome.line, 12f, if (outcome.failed) Ink.stop else Ink.green, bold = true)
        }
        Heard(news.date)
        Spacer(GlanceModifier.width(10.dp))
        StopPill(GlanceModifier.width(88.dp).height(40.dp))
    }
    @Composable
    private fun Top(news: Glance, outcome: Outcomes.Outcome?) = Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(GlanceModifier.defaultWeight()) {
            Words("Flock", 15f, bold = true)
            if (outcome != null) Words(outcome.line, 11f, if (outcome.failed) Ink.stop else Ink.green, bold = true) else Heard(news.date)
        }
        Stop()
    }
    /** Two by two cells: a line for each duck. Pictures would leave no room for the names. */
    @Composable
    private fun Names(birds: List<Glance.Bird>, news: Glance, stale: Boolean, outcome: Outcomes.Outcome?) = Column(GlanceModifier.fillMaxSize()) {
        Top(news, outcome)
        val room = if (birds.size > 3) 2 else 3
        for (bird in birds.sortedBy { it.online && !it.warn }.take(room)) Row(GlanceModifier.fillMaxWidth().defaultWeight().clickable(duckLink(LocalContext.current, bird.id)).semantics { contentDescription = bird.sentence }, verticalAlignment = Alignment.CenterVertically) {
            Dot(when { stale || !bird.online -> Ink.sub; bird.warn -> Ink.amber; else -> Ink.green }, 8.dp)
            Spacer(GlanceModifier.width(6.dp))
            Words(bird.name, 13f, bold = true, modifier = GlanceModifier.defaultWeight())
            Words(if (!bird.online) "Offline" else if (bird.warn) bird.mood else bird.battery?.let { "$it%" } ?: bird.status, 12f, Ink.sub)
        }
        if (birds.size > room) Words("and ${birds.size - room} more", 12f, Ink.sub)
    }
    /** Three by two: up to three heads, or two and how many more. */
    @Composable
    private fun Few(birds: List<Glance.Bird>, news: Glance, stale: Boolean, outcome: Outcomes.Outcome?) = Column(GlanceModifier.fillMaxSize()) {
        Top(news, outcome)
        Tiles(if (birds.size > 3) birds.take(2) else birds, stale, GlanceModifier.fillMaxWidth().defaultWeight(), tall = false, more = if (birds.size > 3) birds.size - 2 else 0)
    }
    @Composable
    private fun Tiles(birds: List<Glance.Bird>, stale: Boolean, modifier: GlanceModifier, tall: Boolean, more: Int = 0) = Row(modifier) {
        birds.forEachIndexed { at, bird ->
            if (at > 0) Spacer(GlanceModifier.width(8.dp))
            Tile(bird, stale, GlanceModifier.defaultWeight().fillMaxHeight(), tall)
        }
        if (more > 0) {
            Spacer(GlanceModifier.width(8.dp))
            Box(GlanceModifier.defaultWeight().fillMaxHeight().field(Ink.field), Alignment.Center) { Words("+$more", 16f, Ink.sub, bold = true) }
        }
    }
    /** A duck looking over the edge of its own tile. */
    @Composable
    private fun Tile(bird: Glance.Bird, stale: Boolean, modifier: GlanceModifier, tall: Boolean) {
        val context = LocalContext.current
        Box(modifier.field(Ink.soft(bird.color)).clickable(duckLink(context, bird.id), R.drawable.widget_ripple).semantics { contentDescription = bird.sentence }.padding(8.dp)) {
            Box(GlanceModifier.fillMaxSize(), Alignment.BottomEnd) { DuckPicture(bird, GlanceModifier.fillMaxHeight().width(if (tall) 90.dp else 36.dp).padding(top = if (tall) 18.dp else 24.dp), stale || !bird.online) }
            Column(GlanceModifier.fillMaxSize()) {
                Row(GlanceModifier.fillMaxWidth()) {
                    Column(GlanceModifier.defaultWeight()) {
                        Words(bird.name, if (tall) 15f else 13f, bold = true)
                        MoodLine(bird, stale, if (tall) 12f else 11f)
                        if (!tall && bird.battery != null) Words("${bird.battery}%", 11f, Ink.sub, bold = true)
                    }
                    if (tall) Ring(bird.battery, 32.dp)
                }
            }
        }
    }
    @Composable
    private fun Listed(bird: Glance.Bird, stale: Boolean) = Row(
        GlanceModifier.fillMaxWidth().height(52.dp).clickable(duckLink(LocalContext.current, bird.id)).semantics { contentDescription = bird.sentence }, verticalAlignment = Alignment.CenterVertically,
    ) {
        DuckPicture(bird, GlanceModifier.size(40.dp, 46.dp), stale || !bird.online)
        Spacer(GlanceModifier.width(8.dp))
        Column(GlanceModifier.defaultWeight()) { Words(bird.name, 15f, bold = true); MoodLine(bird, stale, 12f) }
        Ring(bird.battery, 36.dp)
    }
    private fun GlanceModifier.field(color: ColorProvider) = background(ImageProvider(R.drawable.widget_tile), colorFilter = ColorFilter.tint(color))
}
