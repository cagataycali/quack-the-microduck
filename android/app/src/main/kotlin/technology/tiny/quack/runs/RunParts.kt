package technology.tiny.quack.runs

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.kit.CareWords
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.Replay
import technology.tiny.quack.kit.Run
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol
import technology.tiny.quack.moves.sentence

/** How a run went, as a person rated it. */
enum class RunRating(val title: String, val sign: String) {
    unrated("Not rated", "circle"), success("Success", "hand.thumbsup.fill"), partial("Partly", "circle.lefthalf.filled"), failure("Failure", "hand.thumbsdown.fill");

    val color: Color
        @Composable @ReadOnlyComposable get() = when (this) { success -> Theme.green; partial -> Theme.amber; failure -> MaterialTheme.colorScheme.error; unrated -> Theme.sub }

    companion object { fun of(id: String): RunRating = entries.firstOrNull { it.name == id } ?: unrated }
}

/** Its title as a heading: commands arrive in small letters. */
val Run.name: String get() = title.ifEmpty { task }.ifEmpty { "Run" }.sentence

/** Who started it, in words. The dashboard has short names for them. */
internal fun starter(source: String): String = when (source) {
    "manual" -> "Person"; "chat" -> "Chat"; "thinker" -> "Thinker"; "guest" -> "Friend"; "voice" -> "Voice"
    else -> CareWords.spoken(source)
}
/** The names of ducks change seldom, so this reads who they are and not how they are. */
internal fun Flock.called(id: String): String = about.firstOrNull { it.id == id }?.name ?: id

/** "9:41", as the phone writes times. */
internal fun Run.time(context: Context): String = DateFormat.getTimeFormat(context).format(Date.from(date))
internal fun dayName(day: LocalDate): String = when (day) {
    LocalDate.now() -> "Today"
    LocalDate.now().minusDays(1) -> "Yesterday"
    else -> DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEdMMMM"), Locale.getDefault()).format(day)
}

@Composable
internal fun RunRow(run: Run, modifier: Modifier = Modifier) {
    val rating = RunRating.of(run.outcome)
    val facts = listOf(run.time(LocalContext.current), LocalFlock.current.called(run.duck), starter(run.source), Replay.clock(run.seconds))
    Row(modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 11.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Icon(symbol(rating.sign), rating.title, tint = rating.color)
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Text(run.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(facts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = Theme.sub)
            if (run.note.isNotEmpty()) Text("“${run.note}”", style = MaterialTheme.typography.bodySmall, color = Theme.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (run.images > 0) Icon(symbol("video.fill"), "With pictures", Modifier.size(18.dp), tint = Theme.sub)
    }
}
