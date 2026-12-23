package technology.tiny.quack.wear

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.SwitchButtonDefaults
import androidx.wear.compose.material3.Text
import kotlinx.coroutines.flow.drop
import technology.tiny.quack.kit.MarkdownBlock
import technology.tiny.quack.kit.Vault
import technology.tiny.quack.kit.WristModel
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

private val ideas = listOf("What do you see?", "How are you?", "Look around")

/** Tells the agent something and shows its answer as it comes. */
@Composable
fun WatchTalk() {
    val model = LocalWatch.current
    val context = LocalContext.current
    val list = rememberTransformingLazyColumnState()
    var aloud by remember { mutableStateOf(Vault.defaults["readAloud"] == "true") }
    val speaker = remember { WatchSpeaker(context) }
    val dictate = rememberDictation("What should I tell the duck?", model::tell) { model.say("This watch has no input for words.", bad = true) }
    DisposableEffect(Unit) { onDispose { speaker.close() } }
    LaunchedEffect(aloud) {
        // Ready before the first answer, because the voice takes a moment to load.
        if (aloud) speaker.open() else speaker.stop()
        snapshotFlow { model.asking }.drop(1).collect { asking -> if (asking) speaker.stop() else if (aloud) model.talk.lastOrNull()?.text?.let(speaker::say) }
    }
    val talk = model.talk
    val last = talk.lastOrNull()
    LaunchedEffect(talk.size, last?.parts, last?.done) {
        // The newest words stay in sight: the last exchange, or what comes below it.
        if (last != null) list.animateScrollToItem(talk.size + 1)
    }
    WatchPage(list) {
        item("title") { WatchTitle("Talk") }
        items(talk, key = { "said ${it.id}" }) { WatchExchange(it) }
        if (model.asking) item("cancel") { WatchRow("Cancel", model::cancelTelling) }
        else item("dictate") { WatchGo("Say something", dictate, symbol = "mic.fill") }
        if (!model.asking && model.route == WristModel.Route.alone && !model.near) item("hint") {
            Text("Without your phone the duck can answer and stop, but not move.", Modifier.fillMaxWidth().padding(horizontal = 8.dp), Theme.sub, textAlign = TextAlign.Center, style = WatchFont.small)
        }
        if (talk.isEmpty()) items(ideas, key = { it }) { idea -> WatchRow(idea, { model.tell(idea) }) }
        item("aloud") {
            SwitchButton(
                aloud, { aloud = it; Vault.defaults["readAloud"] = it.toString() }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
                icon = { Icon(symbol(if (aloud) "speaker.wave.2.fill" else "speaker.slash.fill"), null, Modifier.size(20.dp), tint = if (aloud) Theme.green else Theme.sub) },
                colors = SwitchButtonDefaults.switchButtonColors(
                    checkedContainerColor = Theme.paper, uncheckedContainerColor = Theme.paper, checkedTrackColor = Theme.green, checkedThumbColor = Theme.onGreen, checkedContentColor = Theme.ink, uncheckedContentColor = Theme.ink,
                ),
            ) { Text("Read aloud", style = WatchFont.label) }
        }
    }
}

@Composable
private fun WatchExchange(exchange: WristModel.Exchange) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
    Text(
        exchange.question,
        Modifier.align(Alignment.End).padding(start = 18.dp).background(Theme.mint, RoundedCornerShape(18.dp)).padding(horizontal = 12.dp, vertical = 7.dp)
            .semantics { contentDescription = "You said: ${exchange.question}" },
        Theme.ink, style = WatchFont.body,
    )
    if (exchange.text.isNotEmpty()) Text(remember(exchange.text) { styled(exchange.text) }, Modifier.padding(horizontal = 6.dp), Theme.ink, style = WatchFont.body)
    val working = exchange.working
    if (working != null) WatchDoing(working) else if (!exchange.done && exchange.text.isEmpty()) WatchDoing("Thinking")
    exchange.trouble?.let {
        Row(Modifier.padding(horizontal = 6.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            Icon(symbol("exclamationmark.triangle.fill"), null, Modifier.size(16.dp), tint = Theme.amberText)
            Text(it, color = Theme.amberText, style = WatchFont.label)
        }
    }
}
@Composable
private fun WatchDoing(text: String) = Row(Modifier.padding(horizontal = 6.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
    Box(Modifier.size(16.dp)) { WatchBusy(Modifier.size(16.dp)) }
    Text(text, color = Theme.sub, style = WatchFont.label)
}
private fun styled(text: String): AnnotatedString = buildAnnotatedString {
    for (run in MarkdownBlock.line(text).runs) withStyle(
        SpanStyle(
            fontWeight = if (run.bold) FontWeight.Bold else null, fontStyle = if (run.italic) FontStyle.Italic else null,
            fontFamily = if (run.code) FontFamily.Monospace else null, textDecoration = if (run.struck) TextDecoration.LineThrough else null,
        ),
    ) { append(run.text) }
}
