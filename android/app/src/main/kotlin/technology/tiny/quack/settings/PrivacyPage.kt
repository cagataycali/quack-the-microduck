package technology.tiny.quack.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Page
import technology.tiny.quack.app.RowLine
import technology.tiny.quack.app.Section
import technology.tiny.quack.kit.API
import technology.tiny.quack.kit.SharedKind
import technology.tiny.quack.kit.Sharing
import technology.tiny.quack.kit.sharing
import technology.tiny.quack.kit.words
import technology.tiny.quack.look.Theme
import technology.tiny.quack.talk.MarkdownText
import technology.tiny.quack.talk.copy

/** What goes where, in the app itself: the answers about AI services, which can be changed here, and the whole policy. */
@Composable
fun PrivacyPage() = Page("Privacy") { room -> PrivacyList(room) }

/** The same without a bar of its own, for the sheet on the first screen. */
@Composable
fun PrivacyList(room: PaddingValues, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val policy by produceState<List<String>?>(null) { value = withContext(Dispatchers.IO) { policy(context) } }
    // Markdown shows only addresses of the web as links, because agents write it too. So the contact has its own row.
    val contact = policy?.firstNotNullOfOrNull { Regex("\\(mailto:([^)?\\s]+)").find(it)?.groupValues?.get(1) }
    val api = AppModel.shared.flock?.api
    Groups(room, modifier) {
        if (api != null) item { SharingSection(api) }
        // One part at a time, so a long text opens at once.
        policy?.let { parts ->
            if (parts.isEmpty()) item { Section("Privacy policy") { row("Read it on the web page below.") } }
            parts.forEachIndexed { i, part ->
                item { Section(if (i == 0) "Privacy policy" else "") { item { androidx.compose.material3.ProvideTextStyle(MaterialTheme.typography.bodyMedium) { MarkdownText(part, Modifier.padding(16.dp)) } } } }
            }
        }
        item {
            Section {
                link("This policy on the web", Links.privacy, sign = "safari")
                contact?.let { address ->
                    action("Write to us about privacy", "paperplane.fill", detail = address) {
                        // Not every phone has an app for mail.
                        try { context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", address, null))) }
                        catch (_: ActivityNotFoundException) { context.copy(address) }
                    }
                }
                link("Help and contact", Links.support, sign = "questionmark.circle")
            }
        }
    }
}
/** The text that is also on the web. `assets/privacy-policy.md` is its only copy. Without its title, which the page has already. */
private fun policy(context: Context): List<String> {
    val text = runCatching { context.assets.open("privacy-policy.md").bufferedReader().use { it.readText() } }.getOrDefault("")
    return text.substringAfter("\n").trim().split(Regex("\n(?=## )")).map { it.trim() }.filter { it.isNotEmpty() }
}

/** One switch for each kind of thing that can go to an AI service with this dashboard. */
@Composable
private fun SharingSection(api: API) {
    val model = AppModel.shared
    val scope = rememberCoroutineScope()
    var found by remember(api) { mutableStateOf<List<Sharing>?>(null) }
    var grants by remember(api) { mutableStateOf(api.consent.grants(api.dashboard)) }
    var trouble by remember(api) { mutableStateOf("") }
    LaunchedEffect(api) {
        if (api.dashboard.isDemo) return@LaunchedEffect
        try {
            val all = SharedKind.entries.mapNotNull { api.sharing(it) }
            // A live session needs a model of OpenAI, so without any model there is nothing to ask about.
            found = if (all.any { it.kind == SharedKind.messages }) all else all.filter { it.kind != SharedKind.live }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { trouble = e.words }
    }
    fun look() { grants = api.consent.grants(api.dashboard) }
    fun revoke(kind: SharedKind) {
        api.consent.revoke(kind, api.dashboard)
        when (kind) {
            SharedKind.messages -> model.chat.cancel()
            SharedKind.voice -> model.voice.stop()
            SharedKind.live -> model.session.stop()
            SharedKind.thinker -> {}
        }
        look()
    }
    val some = found
    Section(
        "AI services",
        footer = if (some.isNullOrEmpty()) "" else "What you allow goes from your dashboard to that service, for every way you use Quack on this phone and your watch. A Thinker that runs already goes on until you turn it off under Agents.",
    ) {
        when {
            api.dashboard.isDemo -> row("The demo sends nothing. The AI model it shows is part of the simulation.")
            some != null -> {
                if (some.isEmpty()) row("This dashboard sends nothing to an AI service.")
                for (sharing in some) {
                    val allowed = grants[sharing.kind.name]?.services.orEmpty().containsAll(sharing.services.map { it.id })
                    // The question says what goes out; the switch alone does not.
                    switch(sharing.kind.label, allowed, "To ${sharing.names}") { on -> if (on) scope.launch { model.allows(sharing); look() } else revoke(sharing.kind) }
                }
            }
            trouble.isNotEmpty() -> item { Trouble(trouble) }
            else -> row("Asking the dashboard…")
        }
    }
}
private val SharedKind.label: String
    get() = when (this) {
        SharedKind.messages -> "Messages and notes"
        SharedKind.voice -> "Voice calls"
        SharedKind.live -> "Live sessions"
        SharedKind.thinker -> "The Thinker"
    }
