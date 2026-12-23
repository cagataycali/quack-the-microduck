package technology.tiny.quack.map

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Args
import technology.tiny.quack.app.Card
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.LocalPath
import technology.tiny.quack.app.Question
import technology.tiny.quack.kit.About
import technology.tiny.quack.kit.Replay
import technology.tiny.quack.kit.Take
import technology.tiny.quack.kit.delete
import technology.tiny.quack.kit.replay
import technology.tiny.quack.kit.takeFile
import technology.tiny.quack.kit.takes
import technology.tiny.quack.kit.words
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.monospacedDigit
import technology.tiny.quack.look.symbol

/** Records how the duck moves, for up to ten minutes, and plays it back on the 3D duck. `running` are the seconds of a recording under way. */
@Composable
fun RecordingsCard(id: String, about: About, online: Boolean, running: Double?) {
    val model = AppModel.shared
    val api = LocalFlock.current.api
    val context = LocalContext.current
    val path = LocalPath.current
    val scope = rememberCoroutineScope()
    var takes by retain { mutableStateOf<List<Take>?>(null) }
    var trouble by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var opening by remember { mutableStateOf<String?>(null) }
    var leaving by remember { mutableStateOf<Take?>(null) }

    suspend fun <T> tried(job: suspend () -> T): T? = try { job() } catch (e: CancellationException) { throw e } catch (e: Exception) { model.say(e.words, bad = true); null }
    fun change(job: suspend () -> List<Take>) {
        if (busy) return
        busy = true
        scope.launch { try { tried(job)?.let { takes = it; trouble = null } } finally { busy = false } }
    }
    fun open(take: Take) {
        opening = take.id
        scope.launch {
            try {
                val found = tried { api.replay(take, id) } ?: return@launch
                if (found.frames.isEmpty()) model.say("That recording is empty", bad = true) else path.push("replay") { ReplayScreen(found, about) }
            } finally { opening = null }
        }
    }
    fun share(take: Take) { scope.launch { tried { context.share(api.takeFile(take, id, context.shelf())) } } }

    LaunchedEffect(running == null) {
        try { takes = api.takes(id); trouble = null } catch (e: CancellationException) { throw e } catch (e: Exception) { trouble = e.words }
        // For a picture: --ez replay true
        if (Args.bool("replay") && path.pages.size < 2) { delay(500); takes?.firstOrNull()?.let(::open) }
    }

    Card(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val large = LocalDensity.current.fontScale > 1.3f
            val button: @Composable (Modifier) -> Unit = { modifier ->
                val colors = if (running == null) ButtonDefaults.filledTonalButtonColors(Theme.mint, Theme.green) else ButtonDefaults.filledTonalButtonColors(Theme.ink, Theme.paper)
                FilledTonalButton({ val on = running == null; change { api.takes(id, record = on) } }, modifier.heightIn(min = 48.dp), !busy && online, colors = colors, contentPadding = PaddingValues(horizontal = 18.dp)) {
                    Icon(symbol(if (running == null) "circle.fill" else "stop.fill"), null, Modifier.size(if (running == null) 14.dp else 20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (running == null) "Record" else "Finish", style = MaterialTheme.typography.labelLarge)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(28.dp), Alignment.Center) { Icon(symbol("record.circle"), null, tint = Theme.green) }
                Column(Modifier.weight(1f)) {
                    Text("Recordings", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                    Text(if (running == null) "Up to ten minutes of movement" else "Recording · ${Replay.clock(running)}", style = MaterialTheme.typography.bodyMedium.monospacedDigit(), color = Theme.sub)
                }
                if (!large) button(Modifier)
            }
            if (large) button(Modifier.fillMaxWidth())
            trouble?.let { Trouble(it) }
            val list = takes
            if (list == null && trouble == null) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).size(28.dp))
            if (list?.isEmpty() == true && trouble == null) Text("Nothing recorded yet. A recording plays back on the 3D duck.", style = MaterialTheme.typography.bodyMedium, color = Theme.sub)
            if (!list.isNullOrEmpty()) Column {
                list.forEachIndexed { i, take ->
                    if (i > 0) Line()
                    TakeRow(take, opening == take.id, opening == null, { open(take) }, { share(take) }) { leaving = take }
                }
            }
        }
    }
    leaving?.let { take -> Question("Delete this recording?", "", "Delete", { leaving = null }, danger = true) { change { api.delete(take.id, id) } } }
}
@Composable
private fun TakeRow(take: Take, opening: Boolean, enabled: Boolean, open: () -> Unit, share: () -> Unit, delete: () -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.weight(1f).clickable(enabled, "Replays it", onClick = open).heightIn(min = 60.dp).padding(vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Box(Modifier.width(28.dp), Alignment.Center) { if (opening) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.5.dp) else Icon(symbol("play.fill"), null, tint = Theme.green) }
        Column(Modifier.weight(1f)) {
            Text(take.moment(context), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(DateUtils.formatDateTime(context, take.date.toEpochMilli(), DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_NO_YEAR), style = MaterialTheme.typography.labelMedium, color = Theme.sub)
        }
        Text(Replay.clock(take.seconds), style = MaterialTheme.typography.bodyMedium.monospacedDigit(), color = Theme.sub)
    }
    Box {
        IconButton({ menu = true }) { Icon(symbol("ellipsis"), "More", tint = Theme.sub) }
        DropdownMenu(menu, { menu = false }, shape = RoundedCornerShape(16.dp), containerColor = Theme.paper) {
            DropdownMenuItem({ Text("Share the file") }, { menu = false; share() }, leadingIcon = { Icon(symbol("square.and.arrow.up"), null) })
            val red = MaterialTheme.colorScheme.error
            DropdownMenuItem({ Text("Delete…", color = red) }, { menu = false; delete() }, leadingIcon = { Icon(symbol("trash"), null, tint = red) })
        }
    }
}
/** "Monday, 14:05", as the phone writes times. */
internal fun Take.moment(context: Context): String = DateUtils.formatDateTime(context, date.toEpochMilli(), DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_TIME)

/** One place for files on their way to another app, emptied each time so that they do not pile up. */
private suspend fun Context.shelf(): File = File(cacheDir, "shared").also { withContext(Dispatchers.IO) { it.deleteRecursively() } }
private fun Context.share(file: File) {
    val address = FileProvider.getUriForFile(this, "$packageName.files", file)
    val send = Intent(Intent.ACTION_SEND).setType("application/json").putExtra(Intent.EXTRA_STREAM, address).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(file.name, address)
    startActivity(Intent.createChooser(send, file.name))
}
