package technology.tiny.quack.moves

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.icu.text.ListFormatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Card
import technology.tiny.quack.app.Heading
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.Question
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.GalleryMove
import technology.tiny.quack.kit.KnownMove
import technology.tiny.quack.kit.Move
import technology.tiny.quack.kit.MoveCheck
import technology.tiny.quack.kit.QuackError
import technology.tiny.quack.kit.words
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

/** What a move's page is about: something published, or something a duck knows that nobody published. */
sealed interface MoveTopic {
    val id: String
    data class Published(val card: GalleryMove) : MoveTopic { override val id get() = card.id }
    data class Own(val known: KnownMove) : MoveTopic { override val id get() = "own " + known.id }
}

/** One card of a page. */
@Composable
fun MoveCard(title: String = "", modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier.fillMaxWidth(), padding = PaddingValues(18.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (title.isNotEmpty()) Heading(title, trailing = trailing)
            content()
        }
    }
}

/** A sentence that needs attention, with a symbol. */
@Composable
fun MoveNote(text: String, modifier: Modifier = Modifier, sign: String = "exclamationmark.triangle.fill", bad: Boolean = true) {
    Surface(modifier.fillMaxWidth(), RoundedCornerShape(14.dp), if (bad) Theme.cream else Theme.base, if (bad) Theme.amberText else Theme.sub) {
        Row(Modifier.padding(14.dp), Arrangement.spacedBy(12.dp)) {
            Icon(symbol(sign), null, Modifier.size(20.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** Small text on a card's picture. */
@Composable
fun FilmTag(text: String, sign: String, modifier: Modifier = Modifier) {
    Surface(modifier, CircleShape, Theme.pane, Theme.ink) {
        Row(Modifier.padding(start = 8.dp, end = 10.dp, top = 4.dp, bottom = 4.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
            Icon(symbol(sign), null, Modifier.size(14.dp))
            Text(text, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** What a button for running a move needs to know. */
class RunState(val enabled: Boolean, val running: Boolean, val says: String, val press: () -> Unit)

/**
 * Runs a move on ducks that know it, after the usual checks. Asks before a real duck does something it fell over with.
 *
 * @param versions by duck: the same move may have another name or version on each
 */
@Composable
fun RunMoveButton(title: String, versions: Map<String, Move>, seated: Boolean?, button: @Composable (RunState) -> Unit) {
    val flock = LocalFlock.current
    var asking by remember { mutableStateOf(false) }
    // The state of a duck changes many times a second, the answers to these seldom.
    val able by remember(flock, versions, seated) { derivedStateOf { flock.able(versions, seated).isNotEmpty() } }
    val running by remember(flock, versions) { derivedStateOf { versions.any { (id, move) -> flock.calm.duck(id)?.live?.control?.effect == move.name } } }
    fun run() {
        val ducks = flock.able(versions, seated)
        AppModel.shared.attempt {
            ducks.groupBy { versions.getValue(it.id).name }.toSortedMap()
                .map { (name, some) -> flock.send("move", mapOf("name" to name), ids = some.map { it.id }) }.joinToString(" ")
        }
    }
    button(RunState(able && !running, running, if (running) "$title is running" else "Run $title") { if (flock.risky(versions, seated).isEmpty()) run() else asking = true })
    if (asking) {
        val names = remember { flock.risky(versions, seated).map { it.name }.listed() }
        Question(
            "$title fell over in its rehearsal", "Clear the floor and stay close. Stop is always at the bottom of the screen.",
            "Run it on $names anyway", { asking = false }, danger = true,
        ) { run() }
    }
}
private fun Flock.able(versions: Map<String, Move>, seated: Boolean?): List<Duck> =
    versions.keys.sorted().mapNotNull(::duck).filter { MoveCheck(it, versions[it.id], seated).canRun }
private fun Flock.risky(versions: Map<String, Move>, seated: Boolean?): List<Duck> =
    able(versions, seated).filter { MoveCheck(it, versions[it.id], seated) == MoveCheck.Ask }

/** "Run" as the Play Store writes "Install". */
@Composable
fun RunLabel(state: RunState, modifier: Modifier = Modifier) {
    FilledTonalButton(
        state.press, modifier.semantics { contentDescription = state.says }, enabled = state.enabled, contentPadding = PaddingValues(horizontal = 18.dp),
        colors = ButtonDefaults.filledTonalButtonColors(Theme.mint, Theme.green, if (state.running) Theme.mint else Theme.base, Theme.sub.copy(alpha = 0.7f)),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text("Run", Modifier.alpha(if (state.running) 0f else 1f), fontWeight = FontWeight.Bold)
            if (state.running) CircularProgressIndicator(Modifier.size(18.dp), Theme.green, strokeWidth = 2.dp)
        }
    }
}

/** A quiet button of a card: tinted, with the words in green. */
@Composable
fun SoftButton(text: String, modifier: Modifier = Modifier, sign: String? = null, enabled: Boolean = true, color: Color = Theme.green, onClick: () -> Unit) {
    FilledTonalButton(onClick, modifier.heightIn(min = 44.dp), enabled, colors = ButtonDefaults.filledTonalButtonColors(if (color == Theme.green) Theme.mint else Theme.base, color)) {
        if (sign != null) Icon(symbol(sign), null, Modifier.padding(end = 8.dp).size(20.dp))
        Text(text, fontWeight = FontWeight.SemiBold)
    }
}

/** Asks, then makes a duck forget a move. */
@Composable
fun ForgetMove(title: String, versions: Map<String, Move>, onDismiss: () -> Unit) {
    val flock = LocalFlock.current
    val note = "A published move can be learned again from the library."
    fun forget(ids: List<String>) = AppModel.shared.attempt {
        val said = mutableListOf<String>(); val failed = mutableListOf<String>()
        for (id in ids) {
            try { said += flock.api.forget(versions.getValue(id).name, id) }
            catch (e: QuackError) { failed += "${flock.duck(id)?.name ?: id}: ${e.words}" }
        }
        if (failed.isNotEmpty()) throw QuackError.Refused((said + failed).joinToString(". "))
        said.joinToString(". ")
    }
    val ids = versions.keys.sorted()
    if (ids.size < 2) return Question("Forget $title?", note, "Forget it", onDismiss, danger = true) { forget(ids) }
    AlertDialog(
        onDismiss, containerColor = Theme.paper, titleContentColor = Theme.ink, textContentColor = Theme.sub,
        title = { Text("Forget $title?", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Text(note, Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodyLarge)
                val red = ButtonDefaults.buttonColors(Theme.stop, Color.White)
                for (id in ids) SoftButton("${flock.about.firstOrNull { it.id == id }?.name ?: id} forgets it", Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.error) { onDismiss(); forget(listOf(id)) }
                Button({ onDismiss(); forget(ids) }, Modifier.fillMaxWidth().heightIn(min = 44.dp), colors = red) { Text("All of them forget it", fontWeight = FontWeight.SemiBold) }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

/** Goes `by` beyond both edges of its place, such as a row that scrolls under the edge of the screen. */
fun Modifier.bleed(by: Dp): Modifier = layout { it, room ->
    val more = by.roundToPx() * 2
    val view = it.measure(room.copy(minWidth = room.minWidth + more, maxWidth = room.maxWidth + more))
    layout(room.constrainWidth(view.width - more), view.height) { view.place(-more / 2, 0) }
}

/** A grey block where words or a picture will be. */
@Composable
fun Blank(modifier: Modifier, shape: RoundedCornerShape = RoundedCornerShape(6.dp)) = Box(modifier.clip(shape).background(Theme.line.copy(alpha = 0.6f)))

/** "Duck, Pip, and Bo" */
fun List<String>.listed(): String = ListFormatter.getInstance().format(this)
/** With a capital, whatever the dashboard began it with. */
val String.sentence: String get() = replaceFirstChar(Char::uppercase)

/** Opens the share sheet with a link. */
fun Context.share(address: String) {
    val link = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, address)
    try { startActivity(Intent.createChooser(link, null)) } catch (_: ActivityNotFoundException) {}
}
