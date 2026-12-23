package technology.tiny.quack.onboarding

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import technology.tiny.quack.app.LimitedText
import technology.tiny.quack.app.LocalRoom
import technology.tiny.quack.app.low
import technology.tiny.quack.app.windowSize
import technology.tiny.quack.kit.Shell
import technology.tiny.quack.look.PixelDuck
import technology.tiny.quack.look.Rounded
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.reduceMotion

/** Words so big that pictures have to make room for them. */
internal val bigText: Boolean @Composable get() = LocalDensity.current.fontScale > 1.5f

/**
 * The onboarding's stage: ducks looking over the edge of a card that says what happens.
 *
 * @param named the app's name over the ducks, where there is room for it
 */
@Composable
fun Stage(shells: List<Shell>, quacks: Int, tap: () -> Unit, named: Boolean = false, card: @Composable () -> Unit) {
    val room = LocalRoom.current
    val side = LocalLayoutDirection.current
    val big = bigText
    val ducks: @Composable (Modifier) -> Unit = { modifier ->
        Box(modifier.clickable(remember { MutableInteractionSource() }, null, onClick = tap).clearAndSetSemantics {}) {
            DuckRow(shells, Modifier.fillMaxSize().padding(top = 12.dp), quacks, above = if (named && !big) 80 else 0)
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Theme.mint, Theme.base)))) {
        val tall = maxHeight
        val across = windowSize().low
        val top = room.calculateTopPadding()
        val inside: @Composable () -> Unit = {
            Surface(shape = RoundedCornerShape(topStart = 36.dp, topEnd = 36.dp), color = Theme.paper, contentColor = Theme.ink, shadowElevation = 12.dp) {
                Box(Modifier.padding(top = 28.dp, bottom = room.calculateBottomPadding() + 12.dp)) { card() }
            }
        }
        if (across) Row(Modifier.fillMaxSize().padding(start = room.calculateStartPadding(side), end = room.calculateEndPadding(side) + 12.dp), verticalAlignment = Alignment.Bottom) {
            Box(Modifier.weight(1f).fillMaxHeight().padding(top = top)) { ducks(Modifier.fillMaxSize()); if (named) Name(Modifier.align(Alignment.TopCenter)) }
            Box(Modifier.width(440.dp).heightIn(max = tall - top - 8.dp)) { inside() }
        } else Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(top = top), Alignment.TopCenter) {
                ducks(Modifier.widthIn(max = 560.dp).fillMaxSize())
                if (named && !big) Name()
            }
            // The card takes what it needs, and the ducks keep a little.
            Box(Modifier.widthIn(max = 620.dp).fillMaxWidth().heightIn(max = tall - top - if (big) 60.dp else 170.dp)) { inside() }
        }
    }
}

@Composable
private fun Name(modifier: Modifier = Modifier) = LimitedText {
    Text("Quack", modifier.padding(top = 20.dp).semantics { heading() }, color = Theme.green, style = TextStyle(fontFamily = Rounded, fontWeight = FontWeight.ExtraBold, fontSize = 46.sp))
}

/** What a card says, and under it what to do. A small screen or big text makes the words scroll; the buttons stay. */
@Composable
fun StepCard(buttons: @Composable ColumnScope.() -> Unit, words: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(18.dp)) {
        Column(
            Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
            Arrangement.spacedBy(20.dp), Alignment.CenterHorizontally, content = words,
        )
        // Bigger words would push the text above off a small screen.
        LimitedText(1.5f) { Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally, content = buttons) }
    }
}

/** Centre and width as parts of the row's width, how far it sinks, and whether it faces left. */
private class Spot(val x: Float, val width: Float, val sink: Float, val left: Boolean)
private val spots = listOf(Spot(0.5f, 0.62f, 0.08f, false), Spot(0.12f, 0.34f, 0.3f, false), Spot(0.89f, 0.34f, 0.3f, true), Spot(0.24f, 0.24f, -0.42f, false))

/**
 * Up to four ducks, the first one in front. They reach below their frame, so what comes next must cover them.
 *
 * @param above room to leave over the first duck, for the name
 */
@Composable
fun DuckRow(shells: List<Shell>, modifier: Modifier = Modifier, quacks: Int = 0, above: Int = 0) {
    val still = reduceMotion()
    BoxWithConstraints(modifier) {
        val wide = min(maxWidth, (maxHeight - above.dp).coerceAtLeast(0.dp) * 1.55f)
        val middle = maxWidth / 2
        val floor = maxHeight
        for ((n, shell) in shells.take(spots.size).withIndex().reversed()) key(n, shell) {
            val spot = spots[n]
            val width = wide * spot.width
            // How far it still is below its place, in its own heights.
            val below = remember { Animatable(if (still) 0f else 1f) }
            LaunchedEffect(Unit) { delay(n * 120L + 100); below.animateTo(0f, spring(dampingRatio = 0.62f, stiffness = 120f)) }
            PixelDuck(
                Modifier.offset(middle + wide * (spot.x - 0.5f) - width / 2, floor - width + width * spot.sink).width(width)
                    .graphicsLayer { scaleX = if (spot.left) -1f else 1f; translationY = below.value * size.height },
                shell, animated = true, quacks = if (n == 0) quacks else 0, bust = true,
            )
        }
    }
}
