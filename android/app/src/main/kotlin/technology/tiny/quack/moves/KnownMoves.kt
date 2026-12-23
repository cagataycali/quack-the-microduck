package technology.tiny.quack.moves

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.snapping.SnapLayoutInfoProvider
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.drive.ControlsNotice
import technology.tiny.quack.kit.About
import technology.tiny.quack.kit.DriveNotice
import technology.tiny.quack.kit.KnownMove
import technology.tiny.quack.kit.MovesLibrary
import technology.tiny.quack.kit.chosen
import technology.tiny.quack.kit.facts
import technology.tiny.quack.kit.origin
import technology.tiny.quack.look.PixelDuck
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

/** What the chosen ducks can already do, in rows of three as in the Play Store. */
@Composable
internal fun KnownMoves(library: MovesLibrary, open: (MoveTopic) -> Unit) {
    val flock = LocalFlock.current
    val ducks = flock.chosen
    val known = remember(ducks) { KnownMove.all(ducks) }
    val stuck by remember(flock) { derivedStateOf { DriveNotice.all(flock.calm.targets).isNotEmpty() } }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MovesHeading(if (ducks.size == 1) "${ducks[0].name} knows" else "Your ducks know", detail = if (known.isEmpty()) "" else "${known.size}")
        if (stuck) ControlsNotice(showsRelease = false)
        if (known.isEmpty()) NoneKnown(ducks) else BoxWithConstraints {
            val all = known.chunked(if (LocalDensity.current.fontScale > 1.5f) 1 else 3)
            val wide = minOf(420.dp, if (all.size > 1) maxWidth * 0.92f else maxWidth)
            val scroll = rememberScrollState()
            val step = with(LocalDensity.current) { (wide + 14.dp).toPx() }
            Row(
                Modifier.bleed(Theme.edge).horizontalScroll(scroll, flingBehavior = rememberSnapFlingBehavior(remember(scroll, step) { Steps(scroll, step) }))
                    .padding(horizontal = Theme.edge).height(IntrinsicSize.Max),
                Arrangement.spacedBy(14.dp),
            ) {
                for (column in all) Surface(Modifier.width(wide).fillMaxHeight(), RoundedCornerShape(24.dp), Theme.paper, Theme.ink) {
                    Column {
                        column.forEachIndexed { at, one ->
                            if (at > 0) HorizontalDivider(Modifier.padding(start = 86.dp), color = Theme.line)
                            KnownRow(one, ducks, library, open)
                        }
                    }
                }
            }
        }
    }
}

/** Lets a row come to rest where a column begins. */
private class Steps(private val scroll: ScrollState, private val step: Float) : SnapLayoutInfoProvider {
    override fun calculateSnapOffset(velocity: Float): Float {
        val at = scroll.value / step
        val next = if (abs(velocity) < 400) at.roundToInt() else if (velocity > 0) ceil(at).toInt() else floor(at).toInt()
        return (next * step).coerceIn(0f, scroll.maxValue.toFloat()) - scroll.value
    }
}

@Composable
private fun NoneKnown(ducks: List<About>) {
    val flock = LocalFlock.current
    val offline by remember(flock, ducks) { derivedStateOf { ducks.all { flock.calm.duck(it.id)?.live?.online != true } } }
    Surface(Modifier.fillMaxWidth(), RoundedCornerShape(24.dp), Theme.paper) {
        Row(Modifier.padding(18.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            PixelDuck(Modifier.size(40.dp))
            Text(
                if (ducks.isEmpty()) "Choose a duck to see what it knows." else if (offline) "An offline duck does not say what it knows."
                    else "Nothing learned yet. Pick a move from the library and teach it.",
                style = MaterialTheme.typography.bodyMedium, color = Theme.sub,
            )
        }
    }
}

@Composable
private fun KnownRow(known: KnownMove, ducks: List<About>, library: MovesLibrary, open: (MoveTopic) -> Unit) {
    val big = LocalDensity.current.fontScale > 1.5f
    var menu by remember { mutableStateOf(false) }
    var forgetting by remember { mutableStateOf(false) }
    val clip = known.move.origin?.let { library.clip(it.id.substringBefore('#')) }
    val press = { open(library.topic(known)) }
    val run: @Composable () -> Unit = { RunMoveButton(known.move.label, known.versions, null) { RunLabel(it) } }
    Box {
        Column(Modifier.combinedClickable(onClickLabel = "Open the move", onLongClickLabel = "Forget or open", onLongClick = { menu = true }, onClick = press).padding(14.dp), Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                FilmView(clip, plays = false, Modifier.size(58.dp).clip(RoundedCornerShape(14.dp)), width = 240, name = known.move.label)
                Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                    Text(known.move.label, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(known.move.facts, style = MaterialTheme.typography.bodySmall, color = Theme.sub, maxLines = if (big) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis)
                    detail(known, ducks)?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, color = if (known.trusted) Theme.sub else Theme.amberText, maxLines = if (big) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (!big) run()
            }
            if (big) run()
        }
        DropdownMenu(menu, { menu = false }, shape = RoundedCornerShape(16.dp), containerColor = Theme.paper) {
            DropdownMenuItem({ Text("About this move") }, { menu = false; press() }, leadingIcon = { Icon(symbol("info.circle"), null) })
            val red = MaterialTheme.colorScheme.error
            DropdownMenuItem({ Text("Forget", color = red) }, { menu = false; forgetting = true }, leadingIcon = { Icon(symbol("trash"), null, tint = red) })
        }
    }
    if (forgetting) ForgetMove(known.move.label, known.versions) { forgetting = false }
}
private fun detail(known: KnownMove, ducks: List<About>): String? {
    val who = if (ducks.size > 1 && known.versions.size < ducks.size) ducks.filter { it.id in known.versions }.map { it.name }.listed() + " only" else null
    return listOfNotNull(if (known.trusted) null else "Fell in its rehearsal", who).takeIf { it.isNotEmpty() }?.joinToString(" · ")
}
