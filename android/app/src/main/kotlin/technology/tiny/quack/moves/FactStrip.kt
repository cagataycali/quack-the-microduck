package technology.tiny.quack.moves

import android.icu.text.CompactDecimalFormat
import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import technology.tiny.quack.kit.GalleryMove
import technology.tiny.quack.kit.Policy
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.monospacedDigit
import technology.tiny.quack.look.symbol

private class Fact(val name: String, val note: String, val value: String = "", val sign: String? = null)

private fun facts(card: GalleryMove, policy: Policy?): List<Fact> = buildList {
    val short = CompactDecimalFormat.getInstance(Locale.getDefault(), CompactDecimalFormat.CompactStyle.SHORT)
    if (policy != null && policy.problem.isEmpty()) {
        val seconds = policy.seconds
        add(Fact("Length", if (seconds == null) "until stopped" else "seconds", seconds?.let { String.format(Locale.getDefault(), "%.1f", it) } ?: "∞"))
        add(Fact("Starts", if (policy.seated) "sitting" else "standing", sign = if (policy.seated) "chair.fill" else "figure.stand"))
    }
    if (policy != null || card.changed.isNotEmpty()) {
        val rolls = card.rollers || policy?.mode == "roller"
        add(Fact("On", if (rolls) "rollers" else "its feet", sign = if (rolls) "figure.skating" else "figure.walk"))
    }
    val likes = maxOf(card.likes, policy?.likes ?: 0)
    if (likes > 0 || card.changed.isNotEmpty()) add(Fact("Likes", if (likes == 1) "person" else "people", short.format(likes.toLong())))
    if (card.downloads > 0) add(Fact("Downloads", "on the Hub", short.format(card.downloads.toLong())))
    if (card.event.isNotEmpty()) add(Fact("Event", card.event.replace("-", " "), sign = "trophy.fill"))
    if (card.license.isNotEmpty()) add(Fact("Licence", card.license, sign = "doc.text.fill"))
    card.date?.atZone(ZoneId.systemDefault())?.let { date ->
        val day = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(Locale.getDefault(), "dMMM"), Locale.getDefault())
        add(Fact("Changed", "${date.year}", day.format(date)))
    }
}

/** The facts of a move in a row, as the Play Store shows them for an app. */
@Composable
internal fun FactStrip(card: GalleryMove, policy: Policy?, modifier: Modifier = Modifier) {
    val all = remember(card, policy) { facts(card, policy) }
    if (all.isEmpty()) return
    Row(modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Theme.edge - 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        all.forEachIndexed { at, fact ->
            if (at > 0) Box(Modifier.size(1.dp, 38.dp).background(Theme.line))
            Column(
                Modifier.widthIn(min = 88.dp).padding(horizontal = 12.dp).clearAndSetSemantics { contentDescription = "${fact.name}: ${fact.value} ${fact.note}" },
                Arrangement.spacedBy(3.dp), Alignment.CenterHorizontally,
            ) {
                Text(fact.name, style = MaterialTheme.typography.labelSmall, color = Theme.sub)
                Box(Modifier.heightIn(min = 28.dp), Alignment.Center) {
                    if (fact.sign != null) Icon(symbol(fact.sign), null, Modifier.size(24.dp), tint = Theme.ink)
                    else Text(fact.value, style = MaterialTheme.typography.titleLarge.monospacedDigit(), fontWeight = FontWeight.Bold)
                }
                Text(fact.note, style = MaterialTheme.typography.bodySmall, color = Theme.sub, maxLines = 1)
            }
        }
    }
}
