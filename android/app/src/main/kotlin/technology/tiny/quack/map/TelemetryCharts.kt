package technology.tiny.quack.map

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import technology.tiny.quack.app.Args
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.Readings
import technology.tiny.quack.kit.near
import technology.tiny.quack.kit.titled
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.monospacedDigit
import technology.tiny.quack.look.symbol

/** The four values that matter, each with its last minute. A tap opens one large, with a scale to read it by. */
@Composable
fun ReadingTiles(duck: Duck, readings: Readings) {
    // For a picture: --es chart loop
    var open by rememberSaveable { mutableStateOf(Args.string("chart")?.let { wish -> Readings.Value.entries.firstOrNull { it.name == wish } }) }
    // Stays while it closes.
    var last by remember { mutableStateOf(open ?: Readings.Value.battery) }
    val scale = LocalDensity.current.fontScale
    BoxWithConstraints {
        val columns = if (scale > 1.5f) 1 else if (maxWidth >= 600.dp && scale < 1.2f) 4 else 2
        Column {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                for (line in Readings.Value.entries.chunked(columns)) Row(Modifier.height(IntrinsicSize.Max), Arrangement.spacedBy(12.dp)) {
                    for (which in line) Tile(which, duck, readings, open == which, Modifier.weight(1f).fillMaxHeight()) { open = if (open == which) null else which.also { last = it } }
                }
            }
            AnimatedVisibility(open != null) { MinuteChart(last, readings, Modifier.padding(top = 12.dp)) }
        }
    }
}
@Composable
private fun Tile(which: Readings.Value, duck: Duck, readings: Readings, open: Boolean, modifier: Modifier, turn: () -> Unit) = Surface(
    turn, modifier.semantics { onClick(if (open) "Closes the chart" else "Opens the last minute as a chart", null) }, shape = RoundedCornerShape(Theme.radius), color = Theme.paper, contentColor = Theme.ink,
    border = if (open) BorderStroke(2.dp, Theme.green) else null,
) {
    Column(Modifier.padding(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(symbol(which.sign), null, Modifier.size(16.dp), tint = Theme.sub)
            Text(which.title, style = MaterialTheme.typography.labelMedium, color = Theme.sub)
        }
        Text(Readings.value(which, duck.live)?.let(which::words) ?: "—", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.headlineSmall.monospacedDigit(), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(detail(which, duck), Modifier.padding(top = 2.dp), style = MaterialTheme.typography.labelMedium.monospacedDigit(), color = Theme.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val colors = Theme.colors
        Canvas(Modifier.padding(top = 10.dp).fillMaxWidth().height(30.dp).clearAndSetSemantics {}) { line(readings[which], readings.scale(which), size, colors) }
    }
}
private fun detail(which: Readings.Value, duck: Duck): String {
    val live = duck.live
    if (!live.online) return "Offline"
    return when (which) {
        Readings.Value.battery -> live.health.battery?.volts?.let { String.format(Locale.ROOT, "%.2f volts", it) } ?: " "
        Readings.Value.loop -> live.loop?.let { if (it.missed == 0.0) "None missed" else "${near(it.missed)} missed" } ?: " "
        Readings.Value.temperature -> live.health.motors?.let { motors -> motors.maxC?.let { "Motors ${near(it)}°" + (motors.hottest?.let { joint -> ", ${joint.titled.lowercase()}" } ?: "") } } ?: "Computer"
        Readings.Value.speed -> live.move?.applied?.takeIf { it.size == 3 }?.let { if (hypot(it[0], it[1]) >= 0.01) "Walking" else if (abs(it[2]) >= 0.05) "Turning" else "Standing still" } ?: " "
    }
}

internal val Readings.Value.title: String
    get() = when (this) { Readings.Value.battery -> "Battery"; Readings.Value.loop -> "Control loop"; Readings.Value.temperature -> "Temperature"; Readings.Value.speed -> "Speed" }
private val Readings.Value.sign: String
    get() = when (this) { Readings.Value.battery -> "bolt.fill"; Readings.Value.loop -> "waveform.path.ecg"; Readings.Value.temperature -> "thermometer.medium"; Readings.Value.speed -> "speedometer" }
internal fun Readings.Value.words(v: Double): String = when (this) {
    Readings.Value.battery -> "${near(v)}%"
    Readings.Value.loop -> String.format(Locale.ROOT, "%.1f Hz", v)
    Readings.Value.temperature -> String.format(Locale.ROOT, "%.0f °C", v)
    Readings.Value.speed -> String.format(Locale.ROOT, "%.2f m/s", v)
}
/** What the number means, for whoever opens the chart. */
internal val Readings.Value.about: String
    get() = when (this) {
        Readings.Value.battery -> "Charge left."
        Readings.Value.loop -> "How often a second the robot reads its joints and moves them. It should stay level."
        Readings.Value.temperature -> "The robot’s own computer. Motors are measured apart."
        Readings.Value.speed -> "How fast it is told to walk, after its own limits."
    }
