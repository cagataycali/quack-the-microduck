package technology.tiny.quack.settings

import android.content.ClipData
import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Args
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.Page
import technology.tiny.quack.app.RowLine
import technology.tiny.quack.app.Section
import technology.tiny.quack.app.low
import technology.tiny.quack.app.windowSize
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.words
import technology.tiny.quack.look.DuckBadge
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol
import technology.tiny.quack.onboarding.CodeMaker
import technology.tiny.quack.onboarding.NextButton

private class Invitation {
    var name by mutableStateOf("")
    /** Null until the person changes something: then it is the ducks that are meant everywhere. */
    var chosen by mutableStateOf<Set<String>?>(null)
    var control by mutableStateOf(true)
    var supervised by mutableStateOf(true)
    var hours by mutableIntStateOf(24)
    var busy by mutableStateOf(false)
    var error by mutableStateOf("")
    var link by mutableStateOf("")
    fun picked(flock: Flock): Set<String> = chosen ?: flock.targets.map { it.id }.toSet()
}
/** The lengths the dashboard accepts. */
private val lengths = listOf(1 to "1 hour", 24 to "1 day", 168 to "1 week", 720 to "30 days")

/** Makes an invitation and hands the link over: share it, copy it or let the friend scan it. A page, so no careless swipe loses the link. */
@Composable
fun InvitePage() {
    val flock = LocalFlock.current
    val form = retain { Invitation() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { Args.string("inviteLink")?.let { form.name = "Ada"; form.link = it } }
    fun create() {
        form.busy = true; form.error = ""
        scope.launch {
            try {
                val made = flock.api.invite(form.name.trim(), form.picked(flock).toList(), form.control, form.supervised, form.hours)
                if (made.isNullOrEmpty()) form.error = "The dashboard sent no link. Try again." else form.link = made
            } catch (e: CancellationException) { throw e } catch (e: Exception) { form.error = e.words } finally { form.busy = false }
        }
    }
    if (form.link.isNotEmpty()) return Page("Ready") { room -> Ready(form, Modifier.padding(room)) }
    val able = form.name.isNotBlank() && form.picked(flock).isNotEmpty()
    Page("Invite a friend") { room ->
        Groups(room) {
            item {
                Section("Who", footer = "They open the link in a browser and need no account. They cannot chat, add moves or change settings.") {
                    item {
                        OutlinedTextField(
                            form.name, { form.name = it.take(40) }, Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 14.dp), label = { Text("Name") }, placeholder = { Text("Ada") },
                            singleLine = true, keyboardOptions = KeyboardOptions(KeyboardCapitalization.Words),
                        )
                    }
                }
            }
            item {
                Section("Ducks") {
                    val picked = form.picked(flock)
                    for (duck in flock.about) item {
                        val on = duck.id in picked
                        RowLine(duck.name, leading = { DuckBadge(duck.color, 36.dp) }, modifier = Modifier.toggleable(on, role = Role.Switch) { form.chosen = if (it) picked + duck.id else picked - duck.id }) { Switch(on, null) }
                    }
                }
            }
            item {
                Section("They may", footer = if (!form.control) "" else if (form.supervised) "When you close Quack and every dashboard page, their controls pause." else "They can drive even while you are away.") {
                    item {
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                            listOf(true to "Drive", false to "Only watch").forEachIndexed { i, (value, name) -> SegmentedButton(form.control == value, { form.control = value }, SegmentedButtonDefaults.itemShape(i, 2)) { Text(name) } }
                        }
                    }
                    if (form.control) switch("Only while I am here", form.supervised) { form.supervised = it }
                    choice("For", lengths.first { it.first == form.hours }, lengths, { it.second }) { form.hours = it.first }
                }
            }
            if (form.error.isNotEmpty()) item { Section { item { Trouble(form.error) } } }
            item { if (form.busy) Box(Modifier.fillMaxWidth().heightIn(min = 56.dp), Alignment.Center) { CircularProgressIndicator() } else NextButton("Create the invitation", icon = "person.badge.plus", enabled = able) { create() } }
        }
    }
}

@Composable
private fun Ready(form: Invitation, modifier: Modifier) {
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val link = form.link
    val code = remember(link) { runCatching { CodeMaker.image(link).asImageBitmap() }.getOrNull() }
    // White also in the dark: many scanners do not read light codes.
    val picture: @Composable (Modifier) -> Unit = { size ->
        if (code != null) Image(
            code, "QR code of the invitation",
            size.aspectRatio(1f).background(Color.White, RoundedCornerShape(28.dp)).border(1.dp, Theme.line, RoundedCornerShape(28.dp)).padding(22.dp),
            filterQuality = FilterQuality.None,
        )
    }
    val across = windowSize().low
    Row(modifier.fillMaxSize().padding(horizontal = if (across) 16.dp else 0.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        // Sideways the whole code stands beside the words. Half a code is of no use.
        if (across) picture(Modifier.fillMaxHeight().padding(vertical = 4.dp))
        Column(Modifier.widthIn(max = 480.dp).align(if (across) Alignment.CenterVertically else Alignment.Top).verticalScroll(rememberScrollState()).padding(if (across) 12.dp else 24.dp), Arrangement.spacedBy(if (across) 12.dp else 20.dp), Alignment.CenterHorizontally) {
            if (!across) picture(Modifier.widthIn(max = 276.dp).fillMaxWidth())
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Invitation for ${form.name}", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                Text("Send the link or let ${form.name} scan it. It opens once, within a day, and then stays in that browser.", style = MaterialTheme.typography.bodyMedium, color = Theme.sub, textAlign = TextAlign.Center)
            }
            NextButton("Share the link", icon = "square.and.arrow.up") {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "Drive my ducks").putExtra(Intent.EXTRA_TEXT, "Come and play with my ducks: $link")
                context.startActivity(Intent.createChooser(send, "Invitation for ${form.name}"))
            }
            FilledTonalButton({ scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Invitation", link))); AppModel.shared.say("Link copied") } }, Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { Icon(symbol("doc.on.doc"), null, Modifier.size(22.dp)); Text("Copy", style = MaterialTheme.typography.titleMedium) }
            }
            TextButton({ form.link = ""; form.name = "" }, Modifier.heightIn(min = 48.dp)) { Text("Invite someone else", style = MaterialTheme.typography.titleSmall) }
        }
    }
}
