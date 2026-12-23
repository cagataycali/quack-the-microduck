package technology.tiny.quack.care

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.util.Locale
import kotlin.math.max
import kotlinx.coroutines.delay
import technology.tiny.quack.app.Section
import technology.tiny.quack.app.SectionScope
import technology.tiny.quack.kit.CareFact
import technology.tiny.quack.kit.CareTopic
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.monospacedDigit
import technology.tiny.quack.look.symbol
import technology.tiny.quack.settings.Haptic

// The rows that only Care has. The common ones are in app/Rows.kt.

/** The room around the inside of a row. */
internal val rowRoom = PaddingValues(horizontal = 16.dp, vertical = 12.dp)

/** A name and what it is. Stands under each other when both do not fit on one line. */
@Composable
fun FactRow(label: String, value: String?, modifier: Modifier = Modifier) {
    val style = MaterialTheme.typography.bodyLarge
    Layout({
        Text(label, style = style)
        SelectionContainer { Text(value ?: "—", style = style.monospacedDigit(), color = Theme.sub) }
    }, modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) { (name, said), room ->
        val gap = 16.dp.roundToPx()
        val loose = room.copy(minWidth = 0, minHeight = 0)
        val a = name.maxIntrinsicWidth(Constraints.Infinity); val b = said.maxIntrinsicWidth(Constraints.Infinity)
        if (a + gap + b <= room.maxWidth) {
            val left = name.measure(loose); val right = said.measure(loose)
            layout(room.maxWidth, max(left.height, right.height)) { left.placeRelative(0, 0); right.placeRelative(room.maxWidth - right.width, left[FirstBaseline] - right[FirstBaseline].coerceAtMost(left[FirstBaseline])) }
        } else {
            val over = name.measure(loose); val under = said.measure(loose)
            layout(room.maxWidth, over.height + 2.dp.roundToPx() + under.height) { over.placeRelative(0, 0); under.placeRelative(0, over.height + 2.dp.roundToPx()) }
        }
    }
}
fun SectionScope.fact(label: String, value: String?) = item { FactRow(label, value, Modifier.padding(rowRoom)) }
fun SectionScope.facts(all: List<CareFact>) = all.forEach { fact(it.label, it.value) }

enum class Tone { quiet, good, soon }
/** A sentence, with a sign before it when it needs one. */
fun SectionScope.note(text: String, sign: String? = null, tone: Tone = Tone.quiet) = item {
    Row(Modifier.fillMaxWidth().padding(rowRoom).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(14.dp)) {
        if (sign != null) Icon(symbol(sign), null, tint = when (tone) { Tone.quiet -> Theme.sub; Tone.good -> Theme.green; Tone.soon -> Theme.amber })
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = if (tone == Tone.quiet) Theme.sub else Theme.ink)
    }
}
fun SectionScope.warning(text: String) = item {
    Row(Modifier.fillMaxWidth().padding(rowRoom).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(14.dp)) {
        Icon(symbol("exclamationmark.triangle.fill"), "Attention", tint = Theme.amber)
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
    }
}
fun SectionScope.waiting(text: String) = item {
    Row(Modifier.padding(rowRoom).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.5.dp)
        Text(text, style = MaterialTheme.typography.bodyLarge, color = Theme.sub)
    }
}
/** The one button of a group that matters most. */
fun SectionScope.main(text: String, enabled: Boolean = true, onClick: () -> Unit) = item { Button(onClick, Modifier.fillMaxWidth().padding(rowRoom).heightIn(min = 48.dp), enabled) { Text(text, style = MaterialTheme.typography.titleMedium) } }

/** A small button at the end of a row. */
@Composable
fun RowButton(text: String, enabled: Boolean = true, onClick: () -> Unit) = FilledTonalButton(onClick, Modifier.heightIn(min = 40.dp), enabled) { Text(text) }

/** Something that is not as it should be, in small letters under what it is about. */
@Composable
fun SmallWarning(text: String) = Row(Modifier.padding(top = 2.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
    Icon(symbol("exclamationmark.triangle.fill"), "Attention", Modifier.size(15.dp), tint = Theme.amberText)
    Text(text, style = MaterialTheme.typography.bodySmall, color = Theme.amberText)
}

/** A row that opens to show what is inside. Hold `open` outside when rows above it come and go. */
fun SectionScope.fold(title: String, open: MutableState<Boolean>? = null, enabled: Boolean = true, content: @Composable ColumnScope.() -> Unit) = item {
    val own = rememberSaveable(title) { mutableStateOf(false) }
    Fold(open ?: own, enabled, { Text(title, style = MaterialTheme.typography.bodyLarge) }, content)
}
@Composable
internal fun Fold(open: MutableState<Boolean>, enabled: Boolean = true, label: @Composable () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val turn by animateFloatAsState(if (open.value) 180f else 0f)
    Column {
        Surface({ open.value = !open.value }, Modifier.semantics { stateDescription = if (open.value) "Expanded" else "Collapsed" }, enabled, color = Color.Transparent, contentColor = Theme.ink) {
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(rowRoom).alpha(if (enabled) 1f else 0.5f), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { label() }
                Icon(symbol("chevron.down"), null, Modifier.rotate(turn), tint = Theme.sub)
            }
        }
        AnimatedVisibility(open.value) { Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp), Arrangement.spacedBy(10.dp), content = content) }
    }
}
/** Facts that few people need, folded away. */
fun SectionScope.more(title: String, facts: List<CareFact>) { if (facts.isNotEmpty()) fold(title) { for (fact in facts) FactRow(fact.label, fact.value) } }

/** What a page is doing now, or how the last thing ended. */
@Composable
fun JobNote(care: Care, topic: CareTopic) {
    val job = care.desk.job(care.id, topic); val note = care.desk.note(care.id, topic)
    Haptic(HapticFeedbackType.Confirm, note) { note?.bad == false }
    Haptic(HapticFeedbackType.Reject, note) { note?.bad == true }
    if (job != null) Section(modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { item { JobRow(job.doing, job.since) } }
    else if (note != null) Section(modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        item {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                if (note.bad) Icon(symbol("exclamationmark.triangle.fill"), "It did not work", tint = Theme.amber) else Icon(symbol("checkmark.circle.fill"), null, tint = Theme.green)
                Text(note.text, Modifier.weight(1f).padding(vertical = 14.dp), style = MaterialTheme.typography.bodyLarge)
                IconButton({ care.desk.clearNote(care.id, topic) }) { Icon(symbol("xmark"), "Close this message", Modifier.size(20.dp), tint = Theme.sub) }
            }
        }
    }
}
@Composable
private fun JobRow(doing: String, since: Instant) {
    Row(Modifier.padding(rowRoom).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
        Column {
            Text("$doing…", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Since(since)
        }
    }
}
/** How long it takes already. Not read aloud: it would never stop. */
@Composable
private fun Since(since: Instant) {
    var seconds by remember(since) { mutableLongStateOf(Instant.now().epochSecond - since.epochSecond) }
    LaunchedEffect(since) { while (true) { delay(1000 - System.currentTimeMillis() % 1000); seconds = max(0, Instant.now().epochSecond - since.epochSecond) } }
    Text("%d:%02d".format(Locale.ROOT, seconds / 60, seconds % 60), Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.labelMedium.monospacedDigit(), color = Theme.sub)
}

/** How far something is, in percent, or that it goes on when nobody knows how far. */
@Composable
fun ProgressLine(what: String, percent: Double?, detail: String = "", modifier: Modifier = Modifier) {
    val at by animateFloatAsState(((percent ?: 0.0) / 100).toFloat().coerceIn(0f, 1f))
    Column(modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.spacedBy(8.dp)) {
        Row {
            Text(what, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            if (percent != null) Text("${percent.roundedInt()}%", style = MaterialTheme.typography.labelLarge.monospacedDigit(), color = Theme.sub)
        }
        val bar = Modifier.fillMaxWidth().clearAndSetSemantics {}
        if (percent != null) LinearProgressIndicator({ at }, bar, trackColor = Theme.base, drawStopIndicator = {}) else LinearProgressIndicator(bar, trackColor = Theme.base)
        if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodySmall, color = Theme.sub)
    }
}
internal fun Double.roundedInt(): Int = Math.round(this).toInt()
