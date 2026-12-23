package technology.tiny.quack.map

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import kotlin.math.min
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.low
import technology.tiny.quack.app.windowSize
import technology.tiny.quack.kit.Depth
import technology.tiny.quack.kit.DepthNearest
import technology.tiny.quack.kit.MapAge
import technology.tiny.quack.kit.MapLength
import technology.tiny.quack.kit.Sensor
import technology.tiny.quack.kit.isWhole
import technology.tiny.quack.kit.near
import technology.tiny.quack.kit.nearest
import technology.tiny.quack.kit.nearness
import technology.tiny.quack.look.Rounded
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.hex
import technology.tiny.quack.look.monospacedDigit
import technology.tiny.quack.look.symbol

/** What the distance sensor in the head sees: eight by eight distances, near ones dark. */
@Composable
fun DepthBoard(id: String, room: PaddingValues) {
    val flock = LocalFlock.current
    val duck = flock.calm.duck(id) ?: return
    val depth by remember(id) { derivedStateOf { flock.duck(id)?.live?.depth } }
    val seen = depth?.seen
    val nearest = remember(seen) { seen?.nearest }
    val saying: @Composable () -> Unit = {
        Column(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
            Text(nearest?.let { MapLength.words(it.metres) } ?: if (seen == null) "—" else "Clear", style = MaterialTheme.typography.displayLarge.monospacedDigit(), textAlign = TextAlign.Center)
            Text(words(duck.name, duck.live.online, depth, nearest), style = MaterialTheme.typography.titleMedium, color = Theme.sub, textAlign = TextAlign.Center)
        }
    }
    val picture: @Composable (Modifier) -> Unit = { if (seen != null) DepthPicture(seen, it) else Empty(depth?.trouble != null || !duck.live.online, it) }
    val explaining: @Composable () -> Unit = { if (seen != null) Explained(duck.name, depth?.age) }

    if (windowSize().low) Row(Modifier.fillMaxSize().padding(room).padding(horizontal = 18.dp, vertical = 8.dp), Arrangement.spacedBy(24.dp), Alignment.CenterVertically) {
        picture(Modifier.fillMaxHeight())
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) { saying(); explaining() }
    } else BoxWithConstraints(Modifier.fillMaxSize()) {
        // The nearest things are in the lowest row, so on a short phone the picture is as small as it takes to see that one too.
        val high = maxHeight - room.calculateTopPadding() - room.calculateBottomPadding() - 44.dp - 100.dp * LocalDensity.current.fontScale
        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(room), Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 476.dp).padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 24.dp), Arrangement.spacedBy(20.dp), Alignment.CenterHorizontally) {
                saying(); picture(Modifier.widthIn(max = max(high, 260.dp)).fillMaxWidth()); explaining()
            }
        }
    }
}
private fun words(name: String, online: Boolean, depth: Sensor<Depth>?, nearest: DepthNearest?): String = when {
    !online -> "$name is offline"
    depth?.trouble != null -> depth.trouble!!
    depth?.seen == null -> "Waiting for the distance sensor"
    else -> nearest?.let { "Nearest thing: ${it.side}" } ?: "Nothing in reach"
}
@Composable
private fun Explained(name: String, age: Double?) = Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Near", style = MaterialTheme.typography.labelMedium, color = Theme.sub)
        Spacer(Modifier.weight(1f).height(8.dp).background(Brush.horizontalGradient((0..8).map { shade(1 - it / 8.0) }), CircleShape))
        Text("Far", style = MaterialTheme.typography.labelMedium, color = Theme.sub)
    }
    Text("Centimetres, as $name sees it. A dash means nothing in reach there.", style = MaterialTheme.typography.bodySmall, color = Theme.sub, textAlign = TextAlign.Center)
    if (age != null && age > 1) Text("Measured ${MapAge.words(age)}", style = MaterialTheme.typography.bodySmall, color = Theme.sub)
}
@Composable
private fun Empty(nothing: Boolean, modifier: Modifier) = Box(modifier.aspectRatio(1f, matchHeightConstraintsFirst = true).background(Theme.paper, RoundedCornerShape(24.dp)), Alignment.Center) {
    if (nothing) Icon(symbol("ruler"), null, Modifier.size(40.dp), tint = Theme.sub) else CircularProgressIndicator()
}

@Composable
fun DepthPicture(depth: Depth, modifier: Modifier = Modifier) {
    val nearest = remember(depth) { depth.nearest }
    val letters = rememberTextMeasurer(96)
    val c = Theme.colors
    val shape = maxOf(1, depth.cols).toFloat() / maxOf(1, depth.rows)
    Canvas(modifier.aspectRatio(shape, matchHeightConstraintsFirst = true).semantics {
        contentDescription = "Distances"
        stateDescription = nearest?.let { "Nearest thing ${MapLength.words(it.metres)} away, ${it.side}" } ?: "Nothing in reach"
    }) {
        if (!depth.isWhole) return@Canvas
        val gap = 3.dp.toPx()
        val box = Size((size.width - gap * (depth.cols - 1)) / depth.cols, (size.height - gap * (depth.rows - 1)) / depth.rows)
        val side = min(box.width, box.height)
        val round = CornerRadius(side * 0.24f)
        val style = TextStyle(fontSize = (side * 0.34f).toSp(), fontWeight = FontWeight.SemiBold, fontFamily = Rounded)
        depth.mm.forEachIndexed { i, mm ->
            val corner = Offset(i % depth.cols * (box.width + gap), i / depth.cols * (box.height + gap))
            val dark = mm?.let(Depth::nearness)
            drawRoundRect(dark?.let(::shade) ?: c.paper, corner, box, round)
            if (i == nearest?.index) { val line = 3.dp.toPx(); drawRoundRect(c.amber, corner + Offset(line / 2, line / 2), Size(box.width - line, box.height - line), round, Stroke(line)) }
            val text = letters.measure(mm?.let { near(it / 10).toString() } ?: "–", style)
            // White or nearly black, whichever is easier to read on this green.
            val ink = if (dark == null) c.sub else if (shade(dark).luminance() < 0.18f) Color.White else hex(0x10241A)
            drawText(text, ink, corner + Offset((box.width - text.size.width) / 2, (box.height - text.size.height) / 2))
        }
    }
}
/** From the dashboard's palest mint to its deepest green. */
private fun shade(near: Double): Color = lerp(hex(0xE2F3E8), hex(0x00532F), near.toFloat())
