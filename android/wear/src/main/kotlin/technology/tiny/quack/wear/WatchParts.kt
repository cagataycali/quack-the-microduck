package technology.tiny.quack.wear

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnItemScope
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.Dialog
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.LocalContentColor
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import technology.tiny.quack.kit.Glance
import technology.tiny.quack.look.PixelDuck
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

// The watch's own small parts.

/** One line that gets smaller instead of losing letters. With big text on a small watch there is no other room. */
@Composable
fun WatchFit(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = LocalContentColor.current) = BasicText(
    text, modifier, style.copy(color = color, textAlign = TextAlign.Center), maxLines = 1, softWrap = false,
    autoSize = TextAutoSize.StepBased(minFontSize = style.fontSize * 0.45f, maxFontSize = style.fontSize, stepSize = 0.5.sp),
)

/** The title at the top of a list, below the clock. */
@Composable
fun WatchTitle(text: String, trailing: @Composable (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(bottom = 2.dp), Arrangement.Center, Alignment.CenterVertically) {
        Text(text, style = WatchFont.title, color = Theme.ink, maxLines = 1)
        if (trailing != null) trailing()
    }
}

/** A line that opens a screen or does one thing. It bends with the round edge like every list on a watch. */
@Composable
fun TransformingLazyColumnItemScope.WatchRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    symbol: String? = null,
    enabled: Boolean = true,
    busy: Boolean = false,
    strong: Boolean = false,
    trailing: @Composable (RowScope.() -> Unit)? = null,
) {
    val bend = rememberTransformationSpec()
    val ink = if (strong) Theme.onGreen else Theme.ink
    Button(
        onClick, modifier.fillMaxWidth().transformedHeight(this, bend), enabled = enabled, transformation = SurfaceTransformation(bend),
        shape = RoundedCornerShape(22.dp), contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (strong) Theme.green else Theme.base, contentColor = ink, disabledContainerColor = Theme.paper, disabledContentColor = Theme.sub.copy(alpha = 0.6f),
        ),
    ) {
        if (busy) WatchBusy(Modifier.size(20.dp)) else if (symbol != null) {
            Icon(symbol(symbol), null, Modifier.size(20.dp), tint = if (!enabled) Theme.sub.copy(alpha = 0.6f) else if (strong) Theme.onGreen else Theme.green)
        }
        if (busy || symbol != null) Box(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = WatchFont.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!detail.isNullOrEmpty()) Text(detail, style = WatchFont.small, color = if (strong) ink else Theme.sub, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        trailing?.invoke(this)
    }
}
@Composable
fun WatchBusy(modifier: Modifier = Modifier) = CircularProgressIndicator(modifier, strokeWidth = 2.5.dp)

/** One of two cards beside each other. */
@Composable
fun RowScope.WatchTile(title: String, symbol: String, onClick: () -> Unit, strong: Boolean = false) {
    Button(
        onClick, Modifier.weight(1f).heightIn(min = 52.dp), shape = RoundedCornerShape(22.dp), contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
        colors = ButtonDefaults.buttonColors(containerColor = if (strong) Theme.green else Theme.base, contentColor = if (strong) Theme.onGreen else Theme.ink),
    ) {
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(symbol(symbol), null, Modifier.size(22.dp), tint = if (strong) Theme.onGreen else Theme.green)
            WatchFit(title, WatchFont.label)
        }
    }
}

/** The one thing to do on this screen. */
@Composable
fun WatchGo(title: String, onClick: () -> Unit, modifier: Modifier = Modifier, busy: Boolean = false, enabled: Boolean = true, symbol: String? = null) {
    Button(onClick, modifier.fillMaxWidth(), enabled = enabled && !busy, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
        Row(Modifier.weight(1f), Arrangement.Center, Alignment.CenterVertically) {
            if (busy) WatchBusy(Modifier.size(20.dp)) else {
                if (symbol != null) { Icon(symbol(symbol), null, Modifier.size(20.dp)); Box(Modifier.width(6.dp)) }
                WatchFit(title, WatchFont.title, Modifier.weight(1f, fill = false))
            }
        }
    }
}

/** Asks before something moves by itself. Stop stays where it is, unlike in the system's own dialogs. */
@Composable
fun WatchQuestion(visible: Boolean, text: String, yes: String, close: () -> Unit, agreed: () -> Unit) {
    Dialog(visible, close) {
        WatchPage(titled = false) {
            item { Text(text, Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp), Theme.ink, textAlign = TextAlign.Center, style = WatchFont.label) }
            item { WatchGo(yes, { close(); agreed() }) }
            item { WatchRow("Cancel", close) }
        }
    }
}

/** The duck with its battery around it. */
@Composable
fun WatchBattery(bird: Glance.Bird, size: Dp, modifier: Modifier = Modifier) {
    // The last level of a duck that is away says nothing.
    val level by animateFloatAsState(if (bird.online) (bird.battery ?: 0) / 100f else 0f, label = "battery")
    val color = batteryColor(bird.battery)
    val line = Theme.line
    Box(
        modifier.size(size).drawBehind {
            val width = this.size.minDimension * 0.1f
            val stroke = Stroke(width, cap = StrokeCap.Round)
            val at = Offset(width / 2, width / 2)
            val room = Size(this.size.width - width, this.size.height - width)
            drawArc(line, 0f, 360f, false, at, room, style = stroke)
            if (level > 0) drawArc(color, -90f, 360 * level.coerceAtLeast(0.02f), false, at, room, style = stroke)
        },
        Alignment.Center,
    ) { PixelDuck(Modifier.width(size * 0.6f).alpha(if (bird.online) 1f else 0.4f), shell = bird.color) }
}
@Composable
fun batteryColor(percent: Int?): Color = if (percent == null) Theme.sub else if (percent < 15) Theme.stop else if (percent < 30) Theme.amber else Theme.green

/** What it does, else how it is. */
val Glance.Bird.now: String get() = doing.ifEmpty { mood }
/** "Quackers, ready, battery 86 percent". */
val Glance.Bird.spoken: String
    get() = listOfNotNull(name, now, battery?.takeIf { online }?.let { "battery $it percent" }, if (isReal) null else "simulated").joinToString(", ")

/** Something that stands in the way, on its own soft card. */
@Composable
fun WatchCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier.fillMaxWidth().background(Theme.cream, RoundedCornerShape(22.dp)).padding(horizontal = 12.dp, vertical = 9.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally,
    ) { content() }
}
