package technology.tiny.quack.drive

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import technology.tiny.quack.app.Floating
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.near
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.monospacedDigit
import technology.tiny.quack.look.symbol

/** How fast the duck really goes beside what it was asked, and what held it back. */
@Composable
fun DriveReadout(duck: Duck) {
    val does = duck.move?.applied ?: emptyList()
    val limits = duck.move?.limitedBy ?: emptyList()
    val going = length(does)
    val wanted = length(duck.move?.requested ?: emptyList())
    val spin = if (does.size > 2) Math.toDegrees(abs(does[2])) else 0.0
    val turns = spin > 3 && going < 0.02
    val style = MaterialTheme.typography.labelLarge.monospacedDigit()
    Floating(Modifier.clearAndSetSemantics { contentDescription = if (turns) "It turns ${near(spin)} degrees a second" else "It walks ${metres(going)} metres a second" }, CircleShape) {
        Row(Modifier.heightIn(min = 40.dp).padding(horizontal = 14.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Icon(symbol(if (turns) "arrow.triangle.2.circlepath" else "gauge.with.needle"), null, Modifier.size(20.dp), tint = Theme.green)
            if (turns) Text("${near(spin)}° a second", style = style) else Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(metres(going), style = style, fontWeight = FontWeight.Bold)
                if (wanted > going + 0.02) Text("of ${metres(wanted)}", style = style, color = Theme.faint)
                Text("m/s", style = style, color = Theme.faint)
            }
            if (limits.isNotEmpty()) Text("held back by ${limits.joinToString(", ") { it.replace("_", " ") }}", Modifier.weight(1f, fill = false), Theme.amberText, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
private fun metres(v: Double) = String.format(Locale.getDefault(), "%.2f", v)
private fun length(v: List<Double>) = if (v.size > 1) hypot(v[0], v[1]) else 0.0
