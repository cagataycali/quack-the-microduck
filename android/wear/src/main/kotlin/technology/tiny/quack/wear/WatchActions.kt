package technology.tiny.quack.wear

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnItemScope
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.Text
import kotlinx.coroutines.launch
import technology.tiny.quack.kit.WristAction
import technology.tiny.quack.kit.WristAction.Group
import technology.tiny.quack.kit.WristModel.Route
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.monospacedDigit
import technology.tiny.quack.look.symbol

/** What this duck can do, from the dashboard's own lists. */
@Composable
fun WatchActions(open: (Group) -> Unit) {
    val model = LocalWatch.current
    LaunchedEffect(Unit) { model.loadActions() }
    WatchPage {
        item("title") { WatchTitle("Actions") }
        if (model.obstacle != null) item("obstacle") { WatchObstacle() }
        val again = model.favourites
        if (again.isNotEmpty()) {
            item("again") { Text("Again", Modifier.fillMaxWidth(), Theme.sub, textAlign = TextAlign.Center, style = WatchFont.label) }
            items(again.chunked(2), key = { "again " + it[0].id }) { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    pair.forEach { WatchAgain(it) }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        for (group in Group.entries) {
            val all = model.actions.filter { it.group == group }
            if (all.size == 1) item(group.name) { WatchActionRow(all[0]) }
            else if (all.isNotEmpty()) item(group.name) {
                WatchRow(group.title, { open(group) }, symbol = group.symbol) { Text("${all.size}", style = WatchFont.label.monospacedDigit(), color = Theme.sub) }
            }
        }
        if (model.actions.isEmpty() && model.route == Route.phone) item("busy") { WatchBusy(Modifier.padding(16.dp).size(24.dp)) }
    }
}
@Composable
fun WatchActionList(group: Group) {
    val model = LocalWatch.current
    WatchPage {
        item("title") { WatchTitle(group.title) }
        items(model.actions.filter { it.group == group }, key = { it.id }) { WatchActionRow(it) }
        if (group == Group.game) item("note") {
            Text("A game lasts while Quack is open, here or on your phone.", Modifier.fillMaxWidth().padding(horizontal = 8.dp), Theme.sub, textAlign = TextAlign.Center, style = WatchFont.small)
        }
    }
}

@Composable
private fun TransformingLazyColumnItemScope.WatchActionRow(action: WristAction) = WatchAsked(action) { go ->
    val model = LocalWatch.current
    WatchRow(action.label, go, symbol = action.group.symbol, enabled = model.can(action), busy = action.id in model.busy)
}
/** The small card of an action used before. */
@Composable
private fun RowScope.WatchAgain(action: WristAction) = WatchAsked(action) { go ->
    val model = LocalWatch.current
    Button(
        go, Modifier.weight(1f).heightIn(min = 48.dp), enabled = model.can(action), shape = RoundedCornerShape(20.dp), contentPadding = PaddingValues(horizontal = 9.dp, vertical = 4.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Theme.base, contentColor = Theme.ink, disabledContainerColor = Theme.paper, disabledContentColor = Theme.sub.copy(alpha = 0.6f)),
    ) {
        if (action.id in model.busy) WatchBusy(Modifier.size(16.dp)) else Icon(symbol(action.group.symbol), null, Modifier.size(16.dp), tint = if (model.can(action)) Theme.green else Theme.sub.copy(alpha = 0.6f))
        Spacer(Modifier.width(6.dp))
        Text(action.label, Modifier.weight(1f), style = WatchFont.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
@Composable
private fun WatchAsked(action: WristAction, button: @Composable (() -> Unit) -> Unit) {
    val model = LocalWatch.current
    var asking by remember { mutableStateOf(false) }
    fun go() { model.scope.launch { model.run(action) } }
    button { if (action.question == null) go() else asking = true }
    action.question?.let { WatchQuestion(asking, it, action.label, { asking = false }, ::go) }
}
private val Group.symbol: String
    get() = when (this) {
        Group.face -> "face.smiling.inverse"
        Group.move -> "sparkles"
        Group.sound -> "speaker.wave.2.fill"
        Group.body -> "chair.fill"
        Group.light -> "lightbulb.fill"
        Group.game -> "soccerball"
    }
