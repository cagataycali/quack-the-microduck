package technology.tiny.quack.flock

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Alignment
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.withTimeoutOrNull
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.Screen
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.Shell
import technology.tiny.quack.kit.canRelease
import technology.tiny.quack.kit.mean
import technology.tiny.quack.kit.titled
import technology.tiny.quack.kit.versionsDiffer
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

/** The person's letters are so large that things beside each other go below each other. */
val bigText: Boolean @Composable @ReadOnlyComposable get() = LocalDensity.current.fontScale > 1.5f

enum class Tone { plain, good, warn }

/** A small fact with a sign, for example "Thinker on". */
@Composable
fun FactChip(text: String, sign: String, tone: Tone = Tone.plain) {
    val ink = when (tone) { Tone.good -> Theme.green; Tone.warn -> Theme.amberText; Tone.plain -> Theme.sub }
    Surface(shape = CircleShape, color = when (tone) { Tone.good -> Theme.mint; Tone.warn -> Theme.cream; Tone.plain -> Theme.base }, contentColor = ink) {
        Row(Modifier.heightIn(min = 28.dp).padding(horizontal = 10.dp, vertical = 5.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            Icon(symbol(sign), null, Modifier.size(16.dp))
            Text(text, style = MaterialTheme.typography.labelMedium)
        }
    }
}

/** A command on a card, in a soft colour of its own. `label` is what TalkBack says, with the duck it is for. */
@Composable
fun Act(text: String, sign: String, label: String = text, color: Color = Theme.green, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(onClick, Modifier.semantics { contentDescription = label }.alpha(if (enabled) 1f else 0.4f), enabled, CircleShape, color.copy(alpha = if (Theme.isDark) 0.24f else 0.13f), if (color == Theme.stop && Theme.isDark) MaterialTheme.colorScheme.error else color) {
        Row(Modifier.heightIn(min = 40.dp).padding(horizontal = if (text.isEmpty()) 12.dp else 14.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Icon(symbol(sign), null, Modifier.size(18.dp))
            if (text.isNotEmpty()) Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

/** As many equal columns as fit. Each card keeps its own height, and the next one in its column follows right below it. */
@Composable
fun CardGrid(least: Dp = 320.dp, gap: Dp = 14.dp, content: @Composable () -> Unit) = Layout(content, Modifier.fillMaxWidth()) { all, room ->
    val space = gap.roundToPx()
    val columns = ((room.maxWidth + space) / (least.roundToPx() + space)).coerceIn(1, maxOf(1, all.size))
    val wide = (room.maxWidth - space * (columns - 1)) / columns
    val cards = all.map { it.measure(room.copy(wide, wide, 0)) }
    val ends = IntArray(columns)
    val tops = cards.mapIndexed { i, card -> ends[i % columns].also { ends[i % columns] = it + card.height + space } }
    layout(room.maxWidth, maxOf(0, ends.max() - space)) { cards.forEachIndexed { i, card -> card.placeRelative(i % columns * (wide + space), tops[i]) } }
}

/** As many equal columns as fit, and everything in a row as tall as the tallest. */
@Composable
fun EvenGrid(least: Dp, modifier: Modifier = Modifier, gap: Dp = 12.dp, content: @Composable () -> Unit) {
    Layout(content, modifier) { all, room ->
        val space = gap.roundToPx()
        val columns = ((room.maxWidth + space) / (least.roundToPx() + space)).coerceIn(1, maxOf(1, all.size))
        val wide = (room.maxWidth - space * (columns - 1)) / columns
        val rows = all.chunked(columns).map { row ->
            val tall = row.maxOf { it.minIntrinsicHeight(wide) }
            row.map { it.measure(room.copy(wide, wide, tall, tall)) }
        }
        layout(room.maxWidth, rows.sumOf { it[0].height } + space * maxOf(0, rows.size - 1)) {
            var y = 0
            for (row in rows) { row.forEachIndexed { i, one -> one.placeRelative(i * (wide + space), y) }; y += row[0].height + space }
        }
    }
}

/**
 * What a list or card says about a duck. Small and comparable, because a duck's live state changes 15 times a second and
 * a card should only be composed again when one of these does.
 */
@Immutable
data class DuckFacts(
    val id: String,
    val name: String,
    val color: Shell,
    val isReal: Boolean,
    val online: Boolean,
    val warn: Boolean,
    /** One word: "Stand", "Fallen", "Offline". */
    val mood: String,
    /** What it performs or plays now, or "". */
    val doing: String,
    val battery: Int?,
    /** Who holds the controls, in words. Null when nothing is worth saying. */
    val controls: String?,
    val controlsTone: Tone,
    /** Why it is offline or cannot move. */
    val trouble: String,
    val canTake: Boolean,
    val canRelease: Boolean,
    val versionsDiffer: Boolean,
    /** A command goes to it now. */
    val meant: Boolean,
) {
    /** The line under the name. */
    val status: String
        get() = when {
            !online -> trouble.ifEmpty { mood }
            warn -> if (trouble.isEmpty() || trouble == mood) mood else "$mood · $trouble"
            else -> doing.ifEmpty { mood }
        }

    companion object {
        operator fun invoke(duck: Duck, meant: Boolean = true): DuckFacts {
            val c = duck.live.control
            val online = duck.live.online
            val trouble = if (online) c.blocked.orEmpty() else duck.live.error
            val (controls, tone) = when {
                !online -> null to Tone.plain
                c.busy -> (if (c.guest) "${c.holder ?: "A friend"} has the controls" else "Another screen has the controls") to Tone.warn
                c.holding -> (if (c.keep) "Controls on until you release" else "You have the controls") to Tone.good
                !c.armed && trouble.isEmpty() -> (if (c.paused) "Controls paused" else "Controls off") to Tone.plain
                c.keep && duck.isReal -> "Controls kept on" to Tone.plain
                else -> null to Tone.plain
            }
            return DuckFacts(
                duck.id, duck.name, duck.color, duck.isReal, online, duck.mood.warn, duck.mood.text,
                doing = duck.performing.ifEmpty { duck.live.games.firstOrNull()?.name?.titled.orEmpty() }, battery = if (online) duck.battery else null,
                controls, tone, trouble, canTake = online && !c.armed && c.blocked.isNullOrEmpty(), duck.canRelease, duck.versionsDiffer, meant,
            )
        }
    }
}

/**
 * A part that shows how a duck moves. It alone is composed again with every reading, 15 times a second, and not the
 * screen around it.
 */
@Composable
fun Moving(id: String?, content: @Composable (Duck) -> Unit) { if (id != null) LocalFlock.current.duck(id)?.let { content(it) } }

/**
 * A part for a duck's camera. Without frames around what the duck sees it is composed again only when it sees or does
 * something else: the picture itself changes without that. It stays the same part when `frames` changes, so the camera
 * goes on.
 */
@Composable
fun Seeing(id: String, frames: Boolean = false, content: @Composable (Duck) -> Unit) {
    val flock = LocalFlock.current
    val duck by remember(flock, id, frames) {
        derivedStateOf {
            if (frames) flock.duck(id) else flock.calm.duck(id)?.let { calm ->
                val names = flock.duck(id)?.shownBoxes.orEmpty().map { it.copy(box = emptyList(), score = null) }
                calm.copy(live = calm.live.copy(sees = names, found = null))
            }
        }
    }
    duck?.let { content(it) }
}

val Flock.facts: List<DuckFacts>
    get() = calm.run { val meant = targets.map { it.id }.toSet(); ducks.map { DuckFacts(it, it.id in meant) } }
fun Flock.facts(id: String): DuckFacts? = facts.firstOrNull { it.id == id }

/** Chooses who commands go to and remembers a single duck like every other way of opening one. */
fun AppModel.mean(ids: Set<String>) {
    val flock = flock ?: return
    if (ids.size == 1) show(ids.first()) else flock.mean(ids)
}
fun AppModel.toggle(id: String) {
    val flock = flock ?: return
    val now = flock.targets.map { it.id }.toSet()
    mean(if (id in now) now - id else now + id)
}
/** One duck, on another screen. */
fun AppModel.go(screen: Screen, duck: String) { show(duck); go(screen) }

/** Pulled down by hand: tries to connect now instead of after the pause, and asks for the settings again. */
suspend fun AppModel.refresh() {
    flock?.start()
    withTimeoutOrNull(4000) { loadSettings() }
}
