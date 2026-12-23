package technology.tiny.quack.flock

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Args
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.Sheet
import technology.tiny.quack.app.Unavailable
import technology.tiny.quack.kit.DuckBook
import technology.tiny.quack.kit.DuckForm
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.Shell
import technology.tiny.quack.kit.addDuck
import technology.tiny.quack.kit.duckBook
import technology.tiny.quack.kit.suggested
import technology.tiny.quack.kit.words
import technology.tiny.quack.look.DuckBadge
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

/** The list of ducks as the dashboard keeps it, read once when a form opens. */
internal class BookReader {
    var book by mutableStateOf<DuckBook?>(null); private set
    var error by mutableStateOf("")
    suspend fun read(flock: Flock) {
        try { book = flock.api.duckBook() } catch (e: CancellationException) { throw e } catch (e: Exception) { error = e.words }
    }
}

/** Two taps to a simulated duck; a real one needs its address and the code from its card. */
@Composable
fun AddDuckSheet(onDismiss: () -> Unit) {
    val model = AppModel.shared
    val flock = LocalFlock.current
    val reader = remember { BookReader() }
    var busy by remember { mutableStateOf(false) }
    var wantsReal by remember { mutableStateOf(Args.bool("real")) }
    LaunchedEffect(flock) { reader.read(flock) }
    val book = reader.book
    val real = wantsReal && book != null
    val preview = model.settings?.preview == true

    Sheet(onDismiss, if (real) "Real duck" else "Add a duck") { close ->
        if (real && book != null) { DuckForms(null, book) { close(onDismiss) }; return@Sheet }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 20.dp), Arrangement.spacedBy(14.dp)) {
            val next = DuckForm.suggested(book?.ducks.orEmpty())
            Way("Simulated duck", "Practise without a robot. ${next.name} joins at once; rename it any time.", next.color, "bird", !busy && book != null, {
                busy = true; reader.error = ""
                // In the app's own scope: closing the sheet must not leave a duck half added.
                model.scope.launch {
                    try {
                        val id = flock.api.addDuck(next)
                        // Someone who looked at one duck goes on with the new one.
                        if (flock.focus != null) model.show(id)
                        model.say("${next.name} joined the flock"); close(onDismiss)
                    } catch (e: CancellationException) { throw e } catch (e: Exception) { reader.error = e.words } finally { busy = false }
                }
            }) { if (busy) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.5.dp) else Icon(symbol("plus.circle.fill"), null, tint = Theme.green) }
            Way(
                "Real MicroDuck", if (preview) "This local preview runs simulated ducks only. Add real ones on a deployed dashboard." else "Needs its address on your network and the setup code on its card.",
                null, "qrcode", !preview && book != null, { wantsReal = true },
            ) { Icon(symbol("chevron.right"), null, tint = Theme.sub) }
            if (reader.error.isNotEmpty()) Trouble(reader.error)
            Text("People and agents call a duck by its name, so each name is used once.", style = MaterialTheme.typography.bodySmall, color = Theme.sub)
        }
    }
}

@Composable
private fun Way(title: String, text: String, badge: Shell?, sign: String, enabled: Boolean, choose: () -> Unit, end: @Composable () -> Unit) =
    Surface(choose, Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.6f), enabled, RoundedCornerShape(Theme.radius), Theme.base, Theme.ink) {
        Row(Modifier.padding(16.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            if (badge != null) DuckBadge(badge, 52.dp)
            else Box(Modifier.size(52.dp).background(Theme.mint, CircleShape), Alignment.Center) { Icon(symbol(sign), null, Modifier.size(26.dp), tint = Theme.green) }
            Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(text, style = MaterialTheme.typography.bodyMedium, color = Theme.sub)
            }
            end()
        }
    }

/** Why it did not work, in the dashboard's words. */
@Composable
internal fun Trouble(text: String, modifier: Modifier = Modifier) = Row(modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Assertive }, Arrangement.spacedBy(10.dp)) {
    Icon(symbol("exclamationmark.triangle.fill"), null, tint = Theme.amberText)
    Text(text, style = MaterialTheme.typography.bodyMedium, color = Theme.amberText)
}

/** Changes or removes a duck that is already there. */
@Composable
fun DuckEditor(id: String, onDismiss: () -> Unit) {
    val flock = LocalFlock.current
    val reader = remember(id) { BookReader() }
    LaunchedEffect(flock, id) { reader.read(flock) }
    Sheet(onDismiss, "Duck settings") { close ->
        val book = reader.book
        when {
            book != null && book.ducks.any { it.id == id } -> DuckForms(id, book) { close(onDismiss) }
            book != null || reader.error.isNotEmpty() -> Unavailable("Not available", "bird", Modifier.height(320.dp), reader.error.ifEmpty { "That duck is not on this dashboard any more." })
            else -> Box(Modifier.fillMaxWidth().height(240.dp), Alignment.Center) { CircularProgressIndicator() }
        }
    }
}
