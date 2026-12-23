package technology.tiny.quack.shortcuts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.AnimatedContent
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Question
import technology.tiny.quack.kit.Order
import technology.tiny.quack.kit.Shell
import technology.tiny.quack.kit.Steps
import technology.tiny.quack.kit.run
import technology.tiny.quack.look.PixelDuck
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.reduceMotion
import technology.tiny.quack.look.symbol
import technology.tiny.quack.system.LauncherShortcuts

/** A command, with a button to try it now and one that puts it on the home screen. */
@Composable
internal fun SayingRow(saying: Saying) {
    val model = AppModel.shared
    val context = LocalContext.current
    var running by remember { mutableStateOf(false) }
    var question by remember { mutableStateOf<Steps.Question?>(null) }
    fun run(sure: Boolean) {
        running = true
        model.attempt { try { saying.order.run(sure).text } catch (e: Steps.Question) { question = e; "" } finally { running = false } }
    }
    val big = LocalDensity.current.fontScale > 1.5f
    val words: @Composable (Modifier) -> Unit = { modifier ->
        Row(modifier, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            val ink = if (saying.order.kind == Order.Kind.stop) Theme.stop else Theme.green
            Box(Modifier.size(38.dp).background(ink.copy(alpha = 0.12f), CircleShape), Alignment.Center) { Icon(symbol(saying.order.symbol), null, Modifier.size(20.dp), tint = ink) }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(saying.title, style = MaterialTheme.typography.bodyLarge)
                Text(saying.about, style = MaterialTheme.typography.bodyMedium, color = Theme.sub)
            }
        }
    }
    val buttons: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (saying.tries) FilledTonalButton({
                // Even a few steps need room, so a real duck asks here although a button on the home screen would not.
                val moves = saying.order.stirs && model.flock?.targets.orEmpty().any { it.isReal }
                question = saying.order.question() ?: if (moves) Steps.Question("Is there room around it?", "A real duck will move.") else null
                if (question == null) run(sure = false)
            }, Modifier.semantics { contentDescription = "Try ${saying.title} now" }, enabled = !running) {
                if (running) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("Try")
            }
            if (LauncherShortcuts.canPin(context)) IconButton({ LauncherShortcuts.pin(context, saying.order, saying.title) }) { Icon(symbol("app.badge.plus"), "Put ${saying.title} on the home screen", tint = Theme.sub) }
        }
    }
    val room = Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)
    if (big) Column(room) { words(Modifier.fillMaxWidth()); Box(Modifier.align(Alignment.End)) { buttons() } }
    else Row(room, verticalAlignment = Alignment.CenterVertically) { words(Modifier.weight(1f)); buttons() }
    question?.let { asks -> Question(asks.title, asks.text, "Go", onDismiss = { question = null }) { question = null; run(sure = true) } }
}

/** The duck listens to one command after another. */
@Composable
internal fun ShortcutsHero(titles: List<String>) {
    var at by remember { mutableIntStateOf(0) }
    var quacks by remember { mutableIntStateOf(0) }
    val still = reduceMotion()
    LaunchedEffect(titles, still) { while (!still && titles.isNotEmpty()) { delay(3_200); at = (at + 1) % titles.size; quacks += 1 } }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Theme.radius + 6.dp)).background(Brush.linearGradient(listOf(Theme.mint, Theme.cream))).padding(top = 18.dp)
            .clearAndSetSemantics { contentDescription = "Commands for your duck without opening Quack" },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.heightIn(min = 64.dp), Alignment.BottomCenter) {
            AnimatedContent(titles.getOrElse(at) { "Stop" }, label = "command") { title ->
                Text(title, Modifier.widthIn(max = 320.dp).background(Theme.paper, RoundedCornerShape(22.dp)).padding(horizontal = 18.dp, vertical = 14.dp), style = MaterialTheme.typography.titleLarge, color = Theme.ink, textAlign = TextAlign.Center)
            }
        }
        Icon(symbol("play.fill"), null, Modifier.size(28.dp).offset(y = (-11).dp).rotate(90f), tint = Theme.paper)
        PixelDuck(Modifier.heightIn(max = 116.dp), AppModel.shared.flock?.focus?.color ?: Shell.cream, animated = true, quacks = quacks, bust = true)
    }
}
