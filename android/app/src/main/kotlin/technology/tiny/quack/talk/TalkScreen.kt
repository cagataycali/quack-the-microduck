package technology.tiny.quack.talk

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Args
import technology.tiny.quack.app.Loading
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.LocalPath
import technology.tiny.quack.app.Page
import technology.tiny.quack.app.Screen
import technology.tiny.quack.app.TabStack
import technology.tiny.quack.app.Unavailable
import technology.tiny.quack.app.low
import technology.tiny.quack.app.windowSize
import technology.tiny.quack.flock.DuckPicker
import technology.tiny.quack.kit.Channel
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.look.PixelDuck
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

/** One conversation with every channel in it, and the ways to talk: writing, voice and live. */
@Composable
fun TalkScreen() = TabStack(Screen.talk) {
    val chat = AppModel.shared.chat
    val flock = LocalFlock.current
    val path = LocalPath.current
    // Held sideways there is room beside the picker, and none to spare below it.
    val low = windowSize().low
    Page("Talk", leading = { DuckPicker() }, actions = { if (low) Ways(Modifier.weight(3f, fill = false)); Filter() }, background = Theme.paper, top = { if (!low) Ways(Modifier.padding(top = 2.dp, bottom = 10.dp)) }, bottom = { AskBar(inTalk = !Args.bool("peek")) }) { room -> Content(room) }
    // The tab is only composed while it is shown, so this also runs when the person comes back to it.
    LaunchedEffect(flock.lastChat, flock.connection == Flock.Connection.open) { chat.refresh() }
    // `peek`: the bar as the Duck tab shows it. `only telegram`: the filter. `log`: the activity.
    LaunchedEffect(Unit) {
        if (Args.bool("log")) path.push("activity") { ActivityScreen() }
        Args.string("only")?.let { name -> chat.only = Channel.entries.firstOrNull { it.name == name } }
    }
}

@Composable
private fun Content(room: PaddingValues) {
    val chat = AppModel.shared.chat
    if (chat.entries.isNotEmpty()) return Timeline(room)
    when (val loading = chat.loading) {
        ChatModel.Loading.Never, ChatModel.Loading.Now -> Loading("Loading the conversation…", Modifier.padding(room))
        is ChatModel.Loading.Failed -> Unavailable("No conversation yet", "wifi.exclamationmark", text = loading.why, room = room) { Button(chat::refresh) { Text("Try again") } }
        ChatModel.Loading.Loaded -> Empty(room)
    }
}
@Composable
private fun Empty(room: PaddingValues) {
    val chat = AppModel.shared.chat
    val flock = LocalFlock.current
    val name by remember(flock) { derivedStateOf { flock.calm.focus?.name } }
    val only = chat.only
    Unavailable(
        if (only == null) "Say something to ${name ?: "your ducks"}" else "Nothing from ${only.title} yet", "bird", room = room,
        text = if (only == null) "Ask how it feels, or for a little show. What you say by voice, on Telegram and what the Thinker does appears here too." else "Everything said there will appear here.",
        picture = { PixelDuck(Modifier.size(88.dp)) },
    ) { if (only != null) FilledTonalButton({ chat.only = null }) { Text("Show everything") } }
}

@Composable
private fun Filter() {
    val chat = AppModel.shared.chat
    val path = LocalPath.current
    var open by remember { mutableStateOf(false) }
    IconButton({ open = true }, Modifier.semantics { stateDescription = chat.only?.title ?: "Everything" }) {
        Icon(symbol("line.3.horizontal.decrease"), "Show", tint = if (chat.only == null) Theme.ink else Theme.green)
        DropdownMenu(open, { open = false }, shape = RoundedCornerShape(16.dp), containerColor = Theme.paper) {
            Choice("Everything", "tray.full", chosen = chat.only == null) { open = false; chat.only = null }
            for (channel in Channel.entries) Choice(channel.title, channel.symbol, chosen = chat.only == channel) { open = false; chat.only = channel }
            HorizontalDivider(color = Theme.line)
            Choice("Activity log", "clock.arrow.circlepath") { open = false; path.push("activity") { ActivityScreen() } }
        }
    }
}

/** The other ways to talk, and what they are doing now. */
@Composable
private fun Ways(modifier: Modifier) {
    val model = AppModel.shared
    val flock = LocalFlock.current
    val calls by remember(flock) { derivedStateOf { flock.calls } }
    Row(modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
        model.chat.only?.let { only ->
            Way("Only ${only.title}", "xmark", color = Theme.cream, ink = Theme.amberText, says = "Showing only ${only.title}. Show everything") { model.chat.only = null }
        }
        val path = LocalPath.current
        Way("Voice", "waveform", if (model.voice.isOn) "In a call" else calls, on = model.voice.isOn || calls.isNotEmpty()) { path.push(Screen.call) }
        Way("Live", "eye.fill", if (model.session.isOn) "Watching" else "", on = model.session.isOn) { path.push(Screen.live) }
        Way("Agents", "sparkles") { path.push(Screen.agents) }
    }
}
@Composable
private fun Way(name: String, sign: String, state: String = "", on: Boolean = false, color: Color = Theme.base, ink: Color = Theme.ink, says: String? = null, onClick: () -> Unit) {
    Surface(
        onClick, if (says == null) Modifier else Modifier.semantics { stateDescription = says }, shape = CircleShape,
        color = if (on) Theme.green else color, contentColor = if (on) Theme.onGreen else ink, border = if (on) null else BorderStroke(1.dp, Theme.line),
    ) {
        Row(Modifier.heightIn(min = 40.dp).padding(start = 14.dp, end = 16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Icon(symbol(sign), null, Modifier.size(18.dp), tint = if (on || color != Theme.base) ink.takeIf { !on } ?: Theme.onGreen else Theme.green)
            Text(name, style = MaterialTheme.typography.labelLarge)
            if (state.isNotEmpty()) Text(state, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
