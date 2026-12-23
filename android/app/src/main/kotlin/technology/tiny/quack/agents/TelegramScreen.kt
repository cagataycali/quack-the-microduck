package technology.tiny.quack.agents

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SecureTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.Instant
import kotlinx.coroutines.launch
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.Question
import technology.tiny.quack.app.Section
import technology.tiny.quack.app.Sheet
import technology.tiny.quack.kit.QuackError
import technology.tiny.quack.kit.TelegramInfo
import technology.tiny.quack.kit.words
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol
import technology.tiny.quack.talk.ago
import technology.tiny.quack.talk.share

/** A link that lets one person in. `people` is how many there were before. */
internal class Invite(val url: String, val until: Instant, val people: Int)

/** The dashboard's Telegram bot, and who may write to it. */
@Composable
internal fun TelegramScreen(agents: AgentsModel) {
    val model = AppModel.shared
    val api = LocalFlock.current.api
    // Not saved with the screen: it is a secret.
    val token = retain { TextFieldState() }
    var invite by retain { mutableStateOf<Invite?>(null) }
    var removing by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf<TelegramInfo.Person?>(null) }
    val now = agents.info?.telegram
    LaunchedEffect(now?.people?.size) { invite?.let { if (now != null && now.people.size > it.people) { invite = null; model.say("Somebody joined") } } }

    AgentsPage("Telegram", agents, problem = agents.problem.ifEmpty { now?.error.orEmpty() }) { all ->
        val info = all.telegram
        val free = !agents.busy
        if (!info.hasToken) {
            part("start") {
                Section("Make a bot", footer = "Then you can chat with your ducks, get photos and stop them from Telegram.") {
                    listOf("Open @BotFather in Telegram and send /newbot.", "Give your bot a name.", "Copy the token it sends you, and paste it here.").forEachIndexed { i, text -> item { Step(i + 1, text) } }
                    link("Open @BotFather", "https://t.me/BotFather")
                }
            }
            part("token") {
                val isBlank by remember { derivedStateOf { token.text.isBlank() } }
                Section(footer = "The token goes to your dashboard and never comes back to this device.") {
                    item { SecretField(token, "Bot token") }
                    action("Connect bot", "paperplane.fill", enabled = free && !isBlank) {
                        val new = token.text.trim().toString()
                        model.scope.launch { if (agents.change { api.set(telegram = true, token = new) }) token.clearText() }
                    }
                }
            }
            return@AgentsPage
        }
        part("bot") {
            Section {
                item {
                    Row(
                        Modifier.fillMaxWidth().toggleable(info.on, enabled = free, role = Role.Switch) { on -> agents.act { api.set(telegram = on) } }.padding(horizontal = 16.dp, vertical = 12.dp),
                        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                            Text(if (info.username.isEmpty()) "Telegram bot" else "@${info.username}", style = MaterialTheme.typography.titleMedium)
                            Text(info.words, color = if (info.error.isEmpty()) Theme.sub else Theme.amberText, style = MaterialTheme.typography.bodyMedium)
                        }
                        Switch(info.on, null, enabled = free)
                    }
                }
                if (info.on && info.username.isNotEmpty()) link("Open in Telegram", "https://t.me/${info.username}")
            }
        }
        part("people") {
            Section("People", footer = if (info.people.isEmpty()) "Nobody is connected yet. The bot ignores strangers." else "Everyone here can use the same tools as you, also to move a duck whose controls are kept on. The Thinker writes to the first person.") {
                for (person in info.people) row(person.name, sign = "person.crop.circle.fill", trailing = {
                    TextButton({ leaving = person }, Modifier.semantics { contentDescription = "Remove ${person.name}" }, enabled = free) { Text("Remove", color = MaterialTheme.colorScheme.error) }
                })
                action("Add a person", "person.badge.plus", enabled = free && info.state == "on") {
                    agents.act {
                        val answer = api.telegramLink()
                        val url = answer["url"].string ?: throw QuackError.Refused("The dashboard sent no link.")
                        invite = Invite(url, Instant.now().plusMillis(((answer["seconds"].double ?: 600.0) * 1000).toLong()), info.people.size)
                        null
                    }
                }
            }
        }
        part("remove") { Section { action("Remove bot", "trash", danger = true, enabled = free) { removing = true } } }
    }
    invite?.let { InviteSheet(it) { invite = null } }
    leaving?.let { person -> Question("Remove ${person.name}?", "They cannot write to your ducks any more.", "Remove", { leaving = null }, danger = true) { agents.act { api.remove(telegramPerson = person.id) } } }
    if (removing) Question("Remove the bot?", "This disconnects the bot and everyone who uses it.", "Remove bot", { removing = false }, danger = true) { agents.act { api.set(telegram = false, token = "") } }
}

@Composable
private fun Step(number: Int, text: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Surface(shape = CircleShape, color = Theme.mint, contentColor = Theme.green) { Text("$number", Modifier.padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.titleSmall) }
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
    }
}
/** For a key or a token: never shown, and never offered to the keyboard's memory. */
@Composable
internal fun SecretField(state: TextFieldState, prompt: String) = SecureTextField(state, Modifier.fillMaxWidth().semantics { contentDescription = prompt }, placeholder = { Text(prompt, color = Theme.sub) }, colors = clear())

/** A link that lets one person in: to scan from this screen, or to send. */
@Composable
private fun InviteSheet(invite: Invite, onDismiss: () -> Unit) = Sheet(onDismiss, "Add a person") { _ ->
    val context = LocalContext.current
    val open = LocalUriHandler.current
    Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
        Code(invite.url, "Code that opens the bot in Telegram", Modifier.size(240.dp))
        Text("Scan it with the other phone, or send the link.", textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
        Text("It lets one person in, once. Ends ${ago(invite.until)}.", color = Theme.sub, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
        Button({ context.share(invite.url) }, Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Icon(symbol("square.and.arrow.up"), null); Text("Send the link", Modifier.padding(start = 10.dp), style = MaterialTheme.typography.titleMedium) }
        TextButton({ open.openUri(invite.url) }) { Text("Open in Telegram on this device") }
    }
}
