package technology.tiny.quack.runs

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.Section
import technology.tiny.quack.app.Sheet
import technology.tiny.quack.kit.API
import technology.tiny.quack.kit.CareWords
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.QuackError
import technology.tiny.quack.kit.Run
import technology.tiny.quack.kit.RunShelf
import technology.tiny.quack.kit.RunSync
import technology.tiny.quack.kit.Vault
import technology.tiny.quack.kit.save
import technology.tiny.quack.kit.sync
import technology.tiny.quack.kit.syncProgress
import technology.tiny.quack.kit.words
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.monospacedDigit
import technology.tiny.quack.look.symbol
import technology.tiny.quack.moves.MoveNote
import technology.tiny.quack.moves.SoftButton

/** Which runs an export or a sync is about: one, or everything on the dashboard that fits a duck and an outcome. */
internal class RunScope private constructor(
    val run: String, val duck: String, val outcome: String, val count: Int,
    /** The dashboard cannot filter by who started a run or by words, so those filters do not count here. */
    val wider: Boolean,
) {
    constructor(run: Run) : this(run.id, "", "", 1, false)
    constructor(shelf: RunShelf) : this("", shelf.filter.duck, shelf.filter.outcome, shelf.info?.count ?: 0, shelf.filter.isLocal)
    fun words(flock: Flock): String {
        if (run.isNotEmpty()) return "This run"
        val rated = if (outcome == RunRating.unrated.name) "not rated yet" else "rated ${RunRating.of(outcome).title.lowercase()}"
        val parts = listOfNotNull(if (duck.isEmpty()) null else "of ${flock.called(duck)}", if (outcome.isEmpty()) null else rated)
        return "$count ${if (count == 1) "run" else "runs"}" + if (parts.isEmpty()) "" else " " + parts.joinToString(", ")
    }
}

@Composable
internal fun MainButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) =
    Button(onClick, modifier.fillMaxWidth().heightIn(min = 52.dp), enabled, colors = ButtonDefaults.buttonColors(Theme.green, Theme.onGreen, Theme.base, Theme.sub)) { Text(text, style = MaterialTheme.typography.titleSmall, color = if (enabled) Theme.onGreen else Theme.sub) }

/** Fetches the ZIP, then hands it to another app or saves it where the person says. */
@Composable
internal fun ExportSheet(api: API, scope: RunScope, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val model = AppModel.shared
    // It belongs to the sheet: closing it ends the download.
    val work = rememberCoroutineScope()
    var bytes by remember { mutableStateOf(0L) }
    var file by remember { mutableStateOf<File?>(null) }
    var trouble by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    val place = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { to ->
        val from = file
        if (to != null && from != null) model.attempt { context.copy(from, to); "Saved" }
    }
    fun fetch() {
        trouble = null; bytes = 0
        val one = scope.run.isNotEmpty()
        val query = if (one) mapOf("id" to scope.run) else mapOf("duck" to scope.duck, "outcome" to scope.outcome)
        job = work.launch {
            try {
                file = api.save("/api/runs/export", query, if (one) "quack-run-${scope.run}.zip" else "quack-runs.zip") { so, _ -> bytes = so }
                bytes = file!!.length()
            } catch (e: CancellationException) { throw e } catch (e: Exception) { trouble = e.words } finally { job = null }
        }
    }
    Sheet(onDismiss, "Export") {
        Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp), Arrangement.spacedBy(18.dp), Alignment.CenterHorizontally) {
            val made = file
            Icon(symbol(if (made == null) "doc.zipper" else "checkmark.circle.fill"), null, Modifier.size(56.dp), tint = Theme.green)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(scope.words(LocalFlock.current), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                val size = CareWords.size(bytes.toDouble())
                Text(
                    if (job != null) { if (bytes > 0) "$size so far" else "The dashboard packs it…" } else if (made != null) "$size, ready to share"
                        else "One ZIP with commands, measurements and your ratings, and the pictures, sound and text you share for training.",
                    style = MaterialTheme.typography.bodyLarge.monospacedDigit(), color = Theme.sub, textAlign = TextAlign.Center,
                )
                if (scope.wider && job == null && made == null) Text("Search words and who started a run do not narrow an export.", style = MaterialTheme.typography.bodyMedium, color = Theme.amberText, textAlign = TextAlign.Center)
            }
            trouble?.let { MoveNote(it) }
            if (made != null) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                MainButton("Share") { model.attempt(quiet = true) { file = context.hand(made, "application/zip"); "" } }
                SoftButton("Save to this phone", Modifier.fillMaxWidth(), "square.and.arrow.down") { try { place.launch(made.name) } catch (_: ActivityNotFoundException) { model.say("No app on this phone can take that.", bad = true) } }
            } else if (job != null) CircularProgressIndicator(color = Theme.green)
            else MainButton(if (trouble == null) "Make the file" else "Try again") { fetch() }
            Text("Pictures, sound and chats can show people and private things. Look before you share.", style = MaterialTheme.typography.bodyMedium, color = Theme.sub, textAlign = TextAlign.Center)
        }
    }
}
/**
 * Lets another app read this one file. Only what lies in the shared folder can be read at all, so the file moves there,
 * and what was shared before goes.
 */
private suspend fun Context.hand(file: File, type: String): File {
    val shared = withContext(Dispatchers.IO) {
        val folder = File(cacheDir, "shared")
        if (file.parentFile == folder) return@withContext file
        folder.deleteRecursively(); folder.mkdirs()
        File(folder, file.name).also { if (!file.renameTo(it)) file.copyTo(it, overwrite = true) }
    }
    val address = FileProvider.getUriForFile(this, "$packageName.files", shared)
    val send = Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, address).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(shared.name, address)
    try { startActivity(Intent.createChooser(send, null)) } catch (_: ActivityNotFoundException) { throw QuackError.Refused("No app on this phone can take that.") }
    return shared
}
private suspend fun Context.copy(from: File, to: Uri) = withContext(Dispatchers.IO) {
    try { (contentResolver.openOutputStream(to, "wt") ?: throw java.io.IOException()).use { out -> from.inputStream().use { it.copyTo(out) } } }
    catch (_: java.io.IOException) { throw QuackError.Refused("The file could not be saved there.") }
}

/** Sends runs to a dataset on Hugging Face. The dashboard does the work, so it goes on when this closes. */
@Composable
internal fun SyncSheet(api: API, scope: RunScope, onDismiss: () -> Unit) {
    val flock = LocalFlock.current
    // Never kept with the state of the screen: the token is in it.
    var form by remember { mutableStateOf(RunSync.Form(repo = Vault.defaults["runsDataset"].orEmpty())) }
    var now by remember { mutableStateOf<RunSync?>(null) }
    var trouble by remember { mutableStateOf<String?>(null) }
    var starting by remember { mutableStateOf(false) }
    var round by remember { mutableIntStateOf(0) }
    LaunchedEffect(round) {
        while (true) {
            try { val new = api.syncProgress(); now = new; if (!new.running) break } catch (e: CancellationException) { throw e } catch (e: Exception) { trouble = e.words }
            delay(1500)
        }
    }
    fun start() {
        starting = true; trouble = null
        AppModel.shared.scope.launch {
            try {
                val new = api.sync(form, scope.count, scope.run, scope.duck, scope.outcome)
                now = new; form = form.copy(repo = new.repo, token = "", open = false); round += 1
                Vault.defaults["runsDataset"] = new.repo
            } catch (e: CancellationException) { throw e } catch (e: Exception) { trouble = e.words } finally { starting = false }
        }
    }
    val running = now?.running == true
    Sheet(onDismiss, "Hugging Face") {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp), Arrangement.spacedBy(22.dp)) {
            now?.takeIf { it.repo.isNotEmpty() }?.let { Progress(it) }
            Section("Where to", footer = "The token is used for this one time. Quack does not keep it.") {
                item {
                    TextField(
                        form.repo, { form = form.copy(repo = it, open = false) }, Modifier.fillMaxWidth(), label = { Text("Dataset") }, placeholder = { Text("owner/dataset") }, singleLine = true, shape = RoundedCornerShape(0.dp),
                        keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri), colors = fieldColors(),
                    )
                }
                item {
                    TextField(
                        form.token, { form = form.copy(token = it) }, Modifier.fillMaxWidth(), label = { Text("Write token") }, placeholder = { Text("hf_…") }, singleLine = true, shape = RoundedCornerShape(0.dp),
                        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Password), colors = fieldColors(),
                    )
                }
                link("Make a write token", "https://huggingface.co/settings/tokens")
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Section(footer = if (form.open) "" else "A new dataset is private.") {
                    switch("Make the dataset if it is missing", form.create) { form = form.copy(create = it) }
                    switch("Allow a public dataset", form.open) { form = form.copy(open = it) }
                }
                if (form.open) MoveNote("Anyone could download these runs, with faces and private text in them.")
            }
            trouble?.let { MoveNote(it) }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                MainButton(if (running || starting) "Sending…" else "Send ${scope.words(flock).replaceFirstChar(Char::lowercase)}", enabled = !starting && !running && form.dataset != null && form.key != null && scope.count > 0) { start() }
                Text(
                    "Ratings, measurements and commands go along, and the pictures, sound and text you share for training. Deleting a run here does not delete it there." +
                        if (scope.wider) " Search words and who started a run do not narrow this." else "",
                    Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.bodySmall, color = Theme.sub,
                )
            }
        }
    }
}
@Composable
private fun Progress(now: RunSync) = Section(if (now.running) "Going on now" else "Last time") {
    item {
        Column(Modifier.fillMaxWidth().padding(16.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(now.repo, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                if (now.running) CircularProgressIndicator(Modifier.size(20.dp), Theme.green, strokeWidth = 2.dp)
            }
            LinearProgressIndicator({ now.part.toFloat() }, Modifier.fillMaxWidth(), if (now.error.isEmpty()) Theme.green else Theme.amber, Theme.line)
            Text("${now.checked} of ${now.total} checked · ${now.changed} sent", style = MaterialTheme.typography.bodyMedium.monospacedDigit(), color = Theme.sub)
            if (now.error.isNotEmpty()) Text(now.error, style = MaterialTheme.typography.bodyMedium, color = Theme.amberText)
        }
    }
    now.page?.let { link("Open the dataset", it.toString()) }
}

/** What is recorded, and what leaves the dashboard in exports and syncs. */
@Composable
internal fun RunSettings(shelf: RunShelf, onDismiss: () -> Unit) {
    val model = AppModel.shared
    fun set(job: suspend () -> Unit) = model.attempt(quiet = true) { job(); "" }
    Sheet(onDismiss, "Recording") {
        val info = shelf.info
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp), Arrangement.spacedBy(22.dp)) {
            if (info == null) Text(shelf.trouble ?: "Not connected.", Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.bodyLarge, color = Theme.sub) else {
                Section(footer = "Each run keeps commands, joints, balance, map, depth and what was recognised, ten times a second, with the camera, the microphone and the text of the request. It covers every duck, and friends who drive them.") {
                    switch("Record runs", info.enabled) { set { shelf.set(enabled = it) } }
                }
                Section("Share for training", footer = "Exports and Hugging Face leave out what is off here. It is still kept on the dashboard.") {
                    switch("Camera pictures and video", info.camera) { set { shelf.set(camera = it) } }
                    switch("Microphone sound", info.audio) { set { shelf.set(audio = it) } }
                    switch("Agents' words and thoughts", info.text) { set { shelf.set(text = it) } }
                }
                Section("Storage") {
                    row("Used by runs", value = CareWords.size(info.bytes))
                    row("Free on the dashboard's computer", value = CareWords.size(info.free))
                }
            }
        }
    }
}
