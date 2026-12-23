package technology.tiny.quack.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CompletableDeferred
import technology.tiny.quack.kit.Sharing
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol
import technology.tiny.quack.onboarding.NextButton
import technology.tiny.quack.onboarding.OtherButton

/**
 * The one question before something first goes to an AI service: what goes to whom, with Allow and Not now.
 * It lies over everything, because it can come up while another sheet is open.
 */
class AskFirst private constructor() {
    /** @param note what else the person should know before a yes, such as the costs of a Thinker */
    class Question(val sharing: Sharing, val note: String)
    internal var question by mutableStateOf<Question?>(null); private set
    private var waiting = CompletableDeferred<Boolean>()

    /** Null when there is no screen to ask on. */
    suspend fun ask(sharing: Sharing, note: String): Boolean? {
        if (question != null && question?.sharing != sharing) answer(false)
        if (question == null) {
            if (!AppModel.shared.visible) return null
            waiting = CompletableDeferred()
            question = Question(sharing, note)
        }
        return waiting.await()
    }
    internal fun answer(yes: Boolean) { question = null; waiting.complete(yes) }

    companion object { val shared = AskFirst() }
}

/** Part of the root view. */
@Composable
internal fun AskFirstView() {
    val asks = AskFirst.shared
    val question = asks.question ?: return
    val sharing = question.sharing
    // A question of its own for each: the next one must not take over the half closed sheet of the one before.
    androidx.compose.runtime.key(question) {
        Sheet({ asks.answer(false) }) { close ->
            val open = LocalUriHandler.current
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp), Arrangement.spacedBy(16.dp)) {
                Text(sharing.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (point in sharing.points) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(symbol("arrow.up.circle.fill"), null, tint = Theme.green)
                        Text(point, Modifier.align(Alignment.CenterVertically), style = MaterialTheme.typography.bodyLarge)
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (text in listOf(sharing.why, question.note, "You can change your answer in Settings, under Privacy.")) {
                        if (text.isNotEmpty()) Text(text, style = MaterialTheme.typography.bodyMedium, color = Theme.sub)
                    }
                }
                Column { for (service in sharing.services) service.page?.let { page -> TextButton({ open.openUri(page) }) { Text("What ${service.name} does with it") } } }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = 12.dp, bottom = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
                NextButton("Allow") { close { asks.answer(true) } }
                OtherButton("Not now") { close { asks.answer(false) } }
                // The question can come up while a duck walks, and it covers the Stop bar.
                if (AppModel.shared.flock.mayMove) StopButton()
            }
        }
    }
}
