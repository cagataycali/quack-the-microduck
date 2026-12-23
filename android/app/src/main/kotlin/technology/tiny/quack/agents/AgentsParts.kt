package technology.tiny.quack.agents

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Loading
import technology.tiny.quack.app.Page
import technology.tiny.quack.app.Screen
import technology.tiny.quack.app.Unavailable
import technology.tiny.quack.kit.AgentsInfo
import technology.tiny.quack.kit.ThinkerRules
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

/** What the agents' screens have in common: one that has nothing to show yet says why, and a problem is at the top. */
@Composable
internal fun AgentsPage(title: String, agents: AgentsModel, large: Boolean = false, problem: String = agents.problem, content: LazyListScope.(AgentsInfo) -> Unit) = Page(title, large = large) { room ->
    val info = agents.info
    if (info == null) {
        if (agents.problem.isEmpty()) Loading("Loading the agents…", Modifier.padding(room)) else Unavailable("The agents cannot be reached", "wifi.exclamationmark", text = agents.problem, room = room)
        return@Page
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = room, verticalArrangement = Arrangement.spacedBy(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (problem.isNotEmpty()) item("problem") { Problem(problem, Modifier.wide()) }
        content(info)
    }
    // Something is on its way to the dashboard.
    if (agents.busy) LinearProgressIndicator(Modifier.padding(top = room.calculateTopPadding()).fillMaxWidth(), color = Theme.green, trackColor = Theme.mint)
}
/** One group of the page, as wide as it reads well. */
internal fun LazyListScope.part(key: String, content: @Composable () -> Unit) = item(key) { Column(Modifier.wide()) { content() } }
private fun Modifier.wide() = widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 16.dp)

@Composable
private fun Problem(text: String, modifier: Modifier) {
    Surface(modifier, RoundedCornerShape(Theme.radius), Theme.cream, Theme.ink) {
        Row(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp)) {
            Icon(symbol("exclamationmark.triangle.fill"), null, tint = Theme.amberText)
            Text(text, Modifier.weight(1f).align(Alignment.CenterVertically).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** Why something does not work yet, and the button that helps. */
@Composable
internal fun HintRow(hint: ThinkerRules.Hint, action: String? = null, run: () -> Unit = {}) {
    val fix = hint.fix
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = if (fix == null) 12.dp else 4.dp), Arrangement.spacedBy(12.dp)) {
        Icon(symbol(if (fix == null) "info.circle" else "exclamationmark.circle.fill"), null, Modifier.size(20.dp), tint = if (fix == null) Theme.sub else Theme.amberText)
        Column(Modifier.weight(1f)) {
            Text(hint.text, color = if (fix == null) Theme.sub else Theme.ink, style = MaterialTheme.typography.bodyMedium)
            when {
                // Settings belong to another tab, so they open through the model.
                fix == ThinkerRules.Fix.settings -> Way("Open Settings") { AppModel.shared.go(Screen.settings) }
                action != null -> Way(action, run)
            }
        }
    }
}
/** Its words stand under the words above. */
@Composable
private fun Way(title: String, onClick: () -> Unit) = TextButton(onClick, contentPadding = PaddingValues(vertical = 8.dp)) { Text(title, style = MaterialTheme.typography.labelLarge) }
