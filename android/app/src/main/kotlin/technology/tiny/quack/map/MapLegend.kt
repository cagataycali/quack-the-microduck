package technology.tiny.quack.map

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.Floating
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

/** What the marks on the map mean. */
@Composable
fun MapLegend(id: String, close: () -> Unit) {
    val name = LocalFlock.current.about.firstOrNull { it.id == id }?.name ?: "The duck"
    val c = Theme.colors
    val rows: List<Pair<String, @Composable () -> Unit>> = listOf(
        "$name, and where it looks" to { Icon(symbol("location.north.fill"), null, Modifier.size(20.dp), tint = c.amber) },
        "Pale: where it last was" to { Icon(symbol("location.north"), null, Modifier.size(20.dp), tint = c.amber.copy(alpha = 0.45f)) },
        "Floor it has seen" to { Spacer(Modifier.size(18.dp).background(MapColor.floor(c), RoundedCornerShape(5.dp))) },
        "Walls and furniture" to { Spacer(Modifier.size(18.dp, 6.dp).background(MapColor.wall(c), RoundedCornerShape(2.dp))) },
        "Stops, where it looked around" to { Spacer(Modifier.size(7.dp).background(c.green.copy(alpha = 0.5f), CircleShape)) },
        "A place with a name" to { Spacer(Modifier.size(10.dp).background(c.ink, CircleShape)) },
        "Seen by its camera; pale is older" to { Box(Modifier.size(20.dp).background(c.cream, CircleShape), Alignment.Center) { Icon(symbol("eye.fill"), null, Modifier.size(13.dp), tint = c.amberText) } },
        "The way it is taking" to { Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) { repeat(3) { Spacer(Modifier.size(4.dp).background(c.amber, CircleShape)) } } },
    )
    Floating(shape = RoundedCornerShape(24.dp), color = c.paper) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 6.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("On this map", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                IconButton(close) { Icon(symbol("xmark"), "Close", Modifier.size(20.dp), tint = c.sub) }
            }
            BoxWithConstraints(Modifier.padding(end = 10.dp)) {
                val columns = if (maxWidth / LocalDensity.current.fontScale >= 280.dp) 2 else 1
                // Side by side they are for a phone held sideways, where all four lines have to fit.
                Column(verticalArrangement = Arrangement.spacedBy(if (columns == 2) 7.dp else 10.dp)) {
                    for (line in rows.chunked(columns)) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        for ((text, mark) in line) Row(Modifier.weight(1f).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                            Box(Modifier.width(22.dp), Alignment.Center) { mark() }
                            Text(text, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}
