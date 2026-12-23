package technology.tiny.quack.system.widget

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.action.actionStartService
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import java.time.Instant
import java.util.Date
import java.util.concurrent.ConcurrentHashMap
import technology.tiny.quack.MainActivity
import technology.tiny.quack.R
import technology.tiny.quack.kit.Age
import technology.tiny.quack.kit.Glance
import technology.tiny.quack.kit.Happening
import technology.tiny.quack.kit.Order
import technology.tiny.quack.kit.Shell
import technology.tiny.quack.kit.sentence
import technology.tiny.quack.kit.status
import technology.tiny.quack.look.QuackColors
import technology.tiny.quack.look.color
import technology.tiny.quack.look.hex
import technology.tiny.quack.system.OrderActivity
import technology.tiny.quack.system.Outcomes
import technology.tiny.quack.system.Portrait
import technology.tiny.quack.system.QuackService
import technology.tiny.quack.system.Sign

// What all widgets are made of. Android draws them in the launcher, by day and by night, so every colour is a pair.

internal fun both(pick: (QuackColors) -> Color): ColorProvider = ColorProvider(pick(QuackColors.light), pick(QuackColors.dark))
internal object Ink {
    val ink = both { it.ink }
    val sub = both { it.sub }
    val green = both { it.green }
    val onGreen = both { it.onGreen }
    val stop = both { it.stop }
    val amber = both { it.amber }
    val amberText = both { it.amberText }
    // The launcher lays a colour over the white of the shape, so a translucent one would come out pale at night. These
    // are mixed with the paper first.
    /** A soft field under a green sign, and paper that also shows on dark paper. */
    val soft = both { it.green.copy(alpha = if (it.dark) 0.2f else 0.14f).compositeOver(it.paper) }
    val field = both { Color.White.copy(alpha = if (it.dark) 0.12f else 1f).compositeOver(it.paper) }
    fun soft(shell: Shell) = ColorProvider(shell.color.copy(alpha = 0.4f).compositeOver(QuackColors.light.paper), (if (shell == Shell.graphite) hex(0x6B6D75) else shell.color).copy(alpha = 0.28f).compositeOver(QuackColors.dark.paper))
    val white = ColorProvider(Color.White, Color.White)
}

// Where a tap leads

internal fun link(context: Context, address: String): Action = actionStartActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address), context, MainActivity::class.java))
internal fun duckLink(context: Context, duck: String, screen: String = "duck"): Action = link(context, "quack://duck/${Uri.encode(duck)}/$screen")
/** A button carries its order out at once. What needs a yes or the app's window opens the small window. */
internal fun does(context: Context, order: Order): Action =
    if (order.kind.opens || order.question() != null) actionStartActivity(OrderActivity.intent(context, order)) else actionStartService(QuackService.intent(context, order), isForegroundService = true)

// Words

/** A widget has one size, so words grow only a little when the person set big letters. */
@Composable
internal fun sized(size: Float): TextUnit { val scale = LocalContext.current.resources.configuration.fontScale; return (size * minOf(scale, 1.25f) / scale).sp }
@Composable
internal fun Words(text: String, size: Float, color: ColorProvider = Ink.ink, bold: Boolean = false, lines: Int = 1, modifier: GlanceModifier = GlanceModifier, align: TextAlign = TextAlign.Start) =
    Text(text, modifier, TextStyle(color, sized(size), if (bold) FontWeight.Bold else FontWeight.Medium, textAlign = align), maxLines = lines)
@Composable
internal fun Symbol(name: String, size: Dp, color: ColorProvider, about: String? = null) =
    Image(ImageProvider(Sign.bitmap(name)), about, GlanceModifier.size(size), colorFilter = ColorFilter.tint(color))

/** A dot and a word for how a duck is, or what became of the last button. Old news is grey. */
@Composable
internal fun MoodLine(bird: Glance.Bird, stale: Boolean, size: Float = 13f, outcome: Outcomes.Outcome? = null) {
    if (outcome != null) return Words(outcome.line, size, if (outcome.failed) Ink.stop else Ink.green, bold = true)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Dot(when { stale || !bird.online -> Ink.sub; bird.warn -> Ink.amber; else -> Ink.green }, (size * 0.55f).dp)
        Spacer(GlanceModifier.width(5.dp))
        Words(bird.status, size, Ink.sub)
    }
}
@Composable
internal fun Dot(color: ColorProvider, size: Dp) = Box(GlanceModifier.size(size).background(ImageProvider(R.drawable.widget_circle), colorFilter = ColorFilter.tint(color))) {}

/** When the dashboard was last heard. A tap asks it again. */
@Composable
internal fun Heard(date: Instant, size: Float = 11f) {
    val context = LocalContext.current
    val old = Age(date).isStale
    val time = Age.stamp(date) { DateFormat.getTimeFormat(context).format(Date.from(it)) }
    val ink = if (old) Ink.amberText else Ink.sub
    Row(GlanceModifier.clickable(actionRunCallback<Refresh>()).padding(vertical = 6.dp).semantics { contentDescription = "Checked $time. Tap to check again" }, verticalAlignment = Alignment.CenterVertically) {
        Symbol(if (old) "clock.badge.exclamationmark" else "arrow.clockwise", (size + 2).dp, ink)
        Spacer(GlanceModifier.width(3.dp))
        Words(time, size, ink)
    }
}

// Buttons

/** A round button with a sign: soft, red for Stop, green for the one thing a widget is for, dark `over` a picture. Its field for the finger is at least 48 dp. */
@Composable
internal fun RoundAction(sign: String, name: String, action: Action, stop: Boolean = false, go: Boolean = false, over: Boolean = false, size: Dp = 42.dp) {
    val back = when { stop -> Ink.stop; go -> Ink.green; else -> Ink.soft }
    val ink = when { stop || over -> Ink.white; go -> Ink.onGreen; else -> Ink.green }
    Box(GlanceModifier.size(maxOf(48.dp, size)).clickable(action, R.drawable.widget_ripple).semantics { contentDescription = name }, Alignment.Center) {
        val disc = GlanceModifier.size(size)
        Box(if (over) disc.background(ImageProvider(R.drawable.widget_shade_disc)) else disc.background(ImageProvider(R.drawable.widget_circle), colorFilter = ColorFilter.tint(back)), Alignment.Center) {
            Symbol(sign, size * 0.52f, ink)
        }
    }
}
/** A button with a sign over a word, as wide as it may be. */
@Composable
internal fun TileAction(sign: String, title: String, action: Action, modifier: GlanceModifier, stop: Boolean = false, about: String = title) {
    Box(modifier.background(ImageProvider(R.drawable.widget_tile), colorFilter = ColorFilter.tint(if (stop) Ink.stop else Ink.soft)).clickable(action, R.drawable.widget_ripple).semantics { contentDescription = about }.padding(horizontal = 4.dp), Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Symbol(sign, 22.dp, if (stop) Ink.white else Ink.green)
            Spacer(GlanceModifier.height(2.dp))
            Words(title, 12f, if (stop) Ink.white else Ink.green, bold = true, align = TextAlign.Center)
        }
    }
}
@Composable
internal fun StopPill(modifier: GlanceModifier) {
    val context = LocalContext.current
    Row(modifier.background(ImageProvider(R.drawable.widget_pill), colorFilter = ColorFilter.tint(Ink.stop)).clickable(does(context, Order(Order.Kind.stop)), R.drawable.widget_ripple).semantics { contentDescription = "Stop all ducks" },
        Alignment.CenterHorizontally, Alignment.CenterVertically) {
        Symbol("stop.fill", 20.dp, Ink.white)
        Spacer(GlanceModifier.width(4.dp))
        Words("Stop", 14f, Ink.white, bold = true)
    }
}

// Pictures

/** The page behind a duck: its own colour fading into paper. */
@Composable
internal fun Nest(shell: Shell?, action: Action, about: String? = null, padding: Dp = 14.dp, content: @Composable () -> Unit) {
    val back = when (shell) { Shell.cream -> R.drawable.nest_cream; Shell.sky -> R.drawable.nest_sky; Shell.lavender -> R.drawable.nest_lavender; Shell.graphite -> R.drawable.nest_graphite; null -> R.drawable.nest_mint }
    var page = GlanceModifier.fillMaxSize().appWidgetBackground().background(ImageProvider(back)).cornerRadius(R.dimen.widget_corner).clickable(action, R.drawable.widget_ripple)
    if (about != null) page = page.semantics { contentDescription = about }
    Box(page.padding(padding), Alignment.TopStart, content)
}
/** The duck itself, as the app drew it. */
@Composable
internal fun DuckPicture(bird: Glance.Bird?, modifier: GlanceModifier, faded: Boolean = false) =
    Image(ImageProvider(Portrait.whole(bird?.id, bird?.color ?: Shell.cream)), null, if (faded) 0.5f else 1f, modifier, ContentScale.Fit)

/** The battery as a ring with its number. */
@SuppressLint("RestrictedApi")
@Composable
internal fun Ring(percent: Int?, size: Dp) {
    val color = when { percent == null -> Ink.sub; percent < Happening.LOW -> Ink.stop; percent < 30 -> Ink.amber; else -> Ink.green }
    Box(GlanceModifier.size(size).semantics { contentDescription = percent?.let { "Battery $it percent" } ?: "Battery unknown" }, Alignment.Center) {
        Image(ImageProvider(Rings.of(percent ?: 0)), null, GlanceModifier.size(size), colorFilter = ColorFilter.tint(color))
        if (percent != null) Words("$percent", size.value * 0.34f, Ink.ink, bold = true) else Symbol("bolt.slash.fill", size * 0.36f, Ink.sub)
    }
}
private object Rings {
    private val drawn = ConcurrentHashMap<Int, Bitmap>()
    fun of(percent: Int): Bitmap = drawn.getOrPut(percent) {
        val side = 144
        val line = side * 0.11f
        Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).also { picture ->
            val canvas = Canvas(picture)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = line; strokeCap = Paint.Cap.ROUND; color = 0x30FFFFFF }
            val room = RectF(line / 2, line / 2, side - line / 2, side - line / 2)
            canvas.drawOval(room, paint)
            paint.color = 0xFFFFFFFF.toInt()
            if (percent > 0) canvas.drawArc(room, -90f, 3.6f * percent.coerceAtMost(100), false, paint)
        }
    }
}

/** Before a dashboard is paired, or when it has no ducks. */
@Composable
internal fun EmptyNest(tall: Boolean) {
    val context = LocalContext.current
    Nest(null, link(context, "quack://open/duck"), padding = if (tall) 14.dp else 10.dp) {
        Column {
            Words("No duck here yet", if (tall) 16f else 14f, bold = true)
            Words(if (tall) "Open Quack to pair your dashboard." else "Open Quack to pair", 12f, Ink.sub, lines = if (tall) 3 else 1)
        }
        if (tall) Box(GlanceModifier.fillMaxSize(), Alignment.BottomEnd) { DuckPicture(null, GlanceModifier.size(84.dp, 78.dp)) }
    }
}
/** What a screen reader says about the whole widget. */
internal fun Glance.Bird.spoken(stale: Boolean): String = if (stale) "$sentence This is old news." else sentence
