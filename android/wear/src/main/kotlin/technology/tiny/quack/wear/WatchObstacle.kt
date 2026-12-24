package technology.tiny.quack.wear

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.Dialog
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.SwitchButtonDefaults
import androidx.wear.compose.material3.Text
import kotlinx.coroutines.launch
import technology.tiny.quack.kit.WristDuck.Way
import technology.tiny.quack.kit.WristModel.Route
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

/** Why something does not work now, and the way out of it. */
@Composable
fun WatchObstacle(modifier: Modifier = Modifier) {
    val model = LocalWatch.current
    val why = model.obstacle ?: return
    val way = model.way
    var enabling by remember { mutableStateOf(false) }
    var rising by remember { mutableStateOf(false) }
    fun enable(keep: Boolean?) { model.scope.launch { model.enable(keep) } }
    fun go(way: Way) {
        val real = model.duck?.bird?.isReal == true
        when (way) {
            Way.resume -> enable(false)
            // A person looks at a real duck before it may move.
            Way.enable, Way.takeBack -> if (real) enabling = true else enable(false)
            Way.takeOver -> if (real) enabling = true else enable(null)
            Way.getUp, Way.start -> rising = true
            Way.endGame -> model.scope.launch { model.endGame() }
            Way.care -> {}
        }
    }
    WatchCard(modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
            val sign = if (model.route == Route.phone) "exclamationmark.circle.fill" else if (model.route == Route.alone) "iphone.slash" else "wifi.exclamationmark"
            Icon(symbol(sign), null, Modifier.size(18.dp), tint = Theme.amber)
            Text(why, Modifier.weight(1f, fill = false), Theme.ink, style = if (tight) WatchFont.small else WatchFont.label)
        }
        if (way == Way.care) Text("Open Care on your phone.", style = WatchFont.small, color = Theme.sub, textAlign = TextAlign.Center)
        else if (way != null) WatchGo(title(way), { go(way) }, busy = model.busy.isNotEmpty())
    }
    WatchEnable(enabling) { enabling = false }
    WatchQuestion(rising, "Is there room around ${model.duck?.name ?: "the duck"}? It stands up by itself.", title(way ?: Way.getUp), { rising = false }) { model.scope.launch { model.getUp() } }
}
private fun title(way: Way): String = when (way) {
    Way.enable, Way.resume -> "Switch motion on"
    Way.takeBack -> "Take back"
    Way.takeOver -> "Take over"
    Way.getUp -> "Get up"
    Way.start -> "Start"
    Way.endGame -> "End game"
    Way.care -> "Open Care"
}

/** Before a real duck may move from the wrist. */
@Composable
fun WatchEnable(visible: Boolean, close: () -> Unit) {
    val model = LocalWatch.current
    Dialog(visible, close) {
        var keep by remember { mutableStateOf(true) }
        WatchPage(titled = false) {
            item {
                Text(
                    "Check that ${model.duck?.name ?: "the duck"} is on a clear, level floor and in sight. Keep people and pets away.",
                    Modifier.fillMaxWidth().padding(horizontal = 6.dp), Theme.ink, textAlign = TextAlign.Center, style = WatchFont.label,
                )
            }
            // With an older dashboard motion ends with the phone's connection, unless the person wants it to stay.
            if (model.duck?.shared == false) item {
                SwitchButton(
                    keep, { keep = it }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
                    colors = SwitchButtonDefaults.switchButtonColors(
                        checkedContainerColor = Theme.paper, uncheckedContainerColor = Theme.paper, checkedTrackColor = Theme.green, checkedThumbColor = Theme.onGreen, checkedContentColor = Theme.ink, uncheckedContentColor = Theme.ink,
                    ),
                ) { Text("Keep motion on", style = WatchFont.label) }
            }
            item { WatchGo("Switch motion on", { close(); val kept = keep; model.scope.launch { model.enable(kept) } }) }
            item {
                Text(
                    if (keep) "For everybody and for agents, until somebody switches it off." else "Stop, a fall or a lost link switches it off again.",
                    Modifier.fillMaxWidth().padding(horizontal = 6.dp), Theme.sub, textAlign = TextAlign.Center, style = WatchFont.small,
                )
            }
        }
    }
}
