package technology.tiny.quack.look

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import technology.tiny.quack.kit.Shell

/** Digits of one width, so a number that changes does not make its neighbours jump. */
fun TextStyle.monospacedDigit(): TextStyle = copy(fontFeatureSettings = "tnum")

/** A battery with its level, green, amber under 30 and red under 15. Empty while nobody knows it. */
@Composable
fun BatteryLabel(percent: Int?, modifier: Modifier = Modifier, style: TextStyle = TextStyle(fontSize = 12.sp)) {
    if (percent == null) return
    val color = if (percent < 15) Theme.stop else if (percent < 30) Theme.amberText else Theme.sub
    val sign = symbol(if (percent < 13) "battery.0percent" else if (percent < 38) "battery.25percent" else if (percent < 63) "battery.50percent" else if (percent < 88) "battery.75percent" else "battery.100percent")
    Row(modifier.clearAndSetSemantics { contentDescription = "Battery $percent percent" }, Arrangement.spacedBy(2.dp), Alignment.CenterVertically) {
        val size = with(LocalDensity.current) { (if (style.fontSize.isSpecified) style.fontSize else 12.sp).toDp() * 1.35f }
        Image(sign, null, Modifier.size(size), colorFilter = ColorFilter.tint(color))
        BasicText("$percent%", style = style.monospacedDigit().copy(color = color), maxLines = 1)
    }
}

/** A coloured dot for online, offline or needs a look. */
@Composable
fun StatusDot(online: Boolean, modifier: Modifier = Modifier, warn: Boolean = false) {
    Spacer(modifier.size(8.dp).background(if (!online) Theme.sub.copy(alpha = 0.5f) else if (warn) Theme.amber else Theme.green, CircleShape))
}

/** The pixel duck in its own colour on a soft tile. */
@Composable
fun DuckBadge(color: Shell?, size: Dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).background((color?.color ?: Theme.mint).copy(alpha = 0.45f), RoundedCornerShape(size * 0.28f)).padding(size * 0.12f), Alignment.Center) {
        PixelDuck(shell = color ?: Shell.cream)
    }
}
