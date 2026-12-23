package technology.tiny.quack.agents

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.retain.retain
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Args
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.LocalPath
import technology.tiny.quack.app.Screen
import technology.tiny.quack.app.Section
import technology.tiny.quack.app.SectionScope
import technology.tiny.quack.app.TabPath
import technology.tiny.quack.kit.AgentsInfo
import technology.tiny.quack.kit.current
import technology.tiny.quack.kit.words
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.hex
import technology.tiny.quack.look.symbol

/** One page each, pushed above this screen. */
internal enum class AgentPage { voice, thinker, telegram, memory }
internal fun TabPath.open(page: AgentPage, agents: AgentsModel) = push("agent ${page.name}") {
    val flock = LocalFlock.current
    // Only the page on top runs, so each of them keeps the settings fresh by itself.
    LaunchedEffect(flock) { agents.watch(flock.api) }
    when (page) {
        AgentPage.voice -> VoiceAgentScreen(agents)
        AgentPage.thinker -> ThinkerScreen(agents)
        AgentPage.telegram -> TelegramScreen(agents)
        AgentPage.memory -> MemoryScreen(agents)
    }
}

/** The agents behind the conversation: voice, the Thinker of each duck, Telegram, and the notes they share. */
@Composable
fun AgentsScreen() {
    val model = AppModel.shared
    val flock = LocalFlock.current
    val path = LocalPath.current
    val agents = retain { AgentsModel() }
    LaunchedEffect(flock) { agents.watch(flock.api) }
    LaunchedEffect(flock) { if (model.settings == null) model.loadSettings() }
    // `agent thinker` opens one of them.
    LaunchedEffect(Unit) { if (!agents.opened) { agents.opened = true; AgentPage.entries.firstOrNull { it.name == Args.string("agent") }?.let { path.open(it, agents) } } }

    AgentsPage("Agents", agents, large = true) { info ->
        val off = info.locked
        if (off) part("locked") { Locked() }
        part("agents") {
            Section(footer = "They share one memory, the same tools and one conversation.") {
                agent("Voice", "Talk with your voice, here or through a duck.", "waveform", Signs.voice, info.voice.words, info.voice.error.isNotEmpty(), off) { path.open(AgentPage.voice, agents) }
                agent("Thinker", "Lets a duck look around and act by itself.", "lightbulb.fill", Signs.thinker, thinkers(info), info.thinkers.values.any { it.error.isNotEmpty() }, off) { path.open(AgentPage.thinker, agents) }
                agent("Telegram", "Write to the ducks from anywhere.", "paperplane.fill", Signs.telegram, info.telegram.words, info.telegram.on && info.telegram.error.isNotEmpty(), off) { path.open(AgentPage.telegram, agents) }
                agent("Memory", "Notes that all of them share.", "brain.head.profile", Signs.memory, if (info.notes.size == 1) "1 note" else "${info.notes.size} notes", warn = false, off = false) { path.open(AgentPage.memory, agents) }
            }
        }
        part("model") {
            val now = model.settings?.agent?.current
            Section("Model") {
                row(now?.label ?: if (info.model) "Chosen in Settings" else "None", if (info.model) now?.model.orEmpty() else "Local commands answer simple requests. Choose a provider for more.", onClick = { path.push(Screen.settings) })
            }
        }
    }
}

/** The signs' own colours, the same in light and dark: white stands on all of them. */
private object Signs { val voice = hex(0x008249); val thinker = hex(0xB26A00); val telegram = hex(0x2378B5); val memory = hex(0x8A63C9) }

@Composable
private fun Locked() {
    Surface(Modifier.fillMaxWidth(), RoundedCornerShape(Theme.radius), Theme.cream, Theme.ink) {
        Row(Modifier.padding(16.dp), Arrangement.spacedBy(14.dp)) {
            Icon(symbol("lock.fill"), null, tint = Theme.amberText)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("This is a local preview", style = MaterialTheme.typography.titleMedium)
                Text("Voice, Telegram and the Thinker run on a dashboard that is set up for good. Here you have the chat and its memory.", color = Theme.sub, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
private fun SectionScope.agent(name: String, about: String, sign: String, color: Color, state: String, warn: Boolean, off: Boolean, open: () -> Unit) = item(open, enabled = !off) {
    Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).background(if (off) Theme.sub.copy(alpha = 0.5f) else color, RoundedCornerShape(14.dp)), Alignment.Center) { Icon(symbol(sign), null, tint = Color.White) }
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Text(name, style = MaterialTheme.typography.titleMedium)
            Text(about, color = Theme.sub, style = MaterialTheme.typography.bodyMedium)
            Text(if (off) "Not in a preview" else state, color = if (warn) Theme.amberText else if (off) Theme.sub else Theme.green, style = MaterialTheme.typography.labelLarge)
        }
        Icon(symbol(if (off) "lock.fill" else "chevron.right"), null, tint = Theme.sub)
    }
}
private fun thinkers(info: AgentsInfo): String {
    val all = info.thinkers.values
    if (all.any { it.error.isNotEmpty() }) return "Check setup"
    all.singleOrNull()?.let { return it.words }
    val on = all.count { it.on || it.live.isNotEmpty() }
    return if (on == 0) "Off" else "$on of ${all.size} on"
}
