package technology.tiny.quack.care

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.Card
import technology.tiny.quack.kit.CareAdvice
import technology.tiny.quack.kit.CareHealth
import technology.tiny.quack.kit.CareTopic
import technology.tiny.quack.kit.CareWords
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.monospacedDigit
import technology.tiny.quack.look.symbol
import technology.tiny.quack.twin.TwinView

/** The duck, and one sentence about how it is. */
@Composable
internal fun CareHero(care: Care, advice: List<CareAdvice>) {
    val worst = advice.firstOrNull(); val well = worst == null || worst.level == CareAdvice.Level.idea
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(220.dp).clearAndSetSemantics {}) {
            Alone(care)
            // The floor fades out instead of ending at the card and at the sides.
            val fade = listOf(Theme.stage, Theme.stage.copy(alpha = 0f))
            Box(Modifier.fillMaxWidth().height(48.dp).align(Alignment.BottomCenter).background(Brush.verticalGradient(fade.reversed())))
            Box(Modifier.width(72.dp).fillMaxHeight().align(Alignment.CenterStart).background(Brush.horizontalGradient(fade)))
            Box(Modifier.width(72.dp).fillMaxHeight().align(Alignment.CenterEnd).background(Brush.horizontalGradient(fade.reversed())))
        }
        Surface(shape = RoundedCornerShape(28.dp), color = Theme.paper, contentColor = Theme.ink) {
            Column(Modifier.fillMaxWidth().padding(18.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    AnimatedContent(care.apart?.title ?: if (well) "${care.name} is well" else worst.title, transitionSpec = { fadeIn() togetherWith fadeOut() }) {
                        Text(it, Modifier.fillMaxWidth().semantics { heading() }, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                    }
                    val said = care.apart?.text ?: care.trouble ?: if (!well) "Here is what helps." else if (care.isReal) "Nothing needs you now." else "A simulated duck. It never wears out."
                    if (said.isNotEmpty()) Text(said, style = MaterialTheme.typography.bodyMedium, color = Theme.sub, textAlign = TextAlign.Center)
                }
                if (care.calm.live.online) Vitals(care)
            }
        }
    }
}
/** During a game the picture makes room for the ball. Here it is about the body. */
@Composable
private fun Alone(care: Care) {
    val duck = care.duck
    TwinView(duck.copy(live = duck.live.copy(games = emptyList())), Modifier.fillMaxWidth().height(220.dp), interactive = false)
}

@Composable
private fun Vitals(care: Care) {
    // Three numbers that change now and then, out of a state that changes all the time.
    val health by remember(care) { derivedStateOf { care.last("robot.health")?.let(CareHealth::read) } }
    val battery by remember(care) { derivedStateOf { health?.percent ?: care.duck.live.health.battery?.percent } }
    val motor by remember(care) { derivedStateOf { (health?.hottestC ?: care.duck.live.health.motors?.maxC)?.let { Math.rint(it) } } }
    val board by remember(care) { derivedStateOf { (health?.boardC ?: care.duck.live.health.cpuTempC)?.let { Math.rint(it) } } }
    val level = battery?.let { (Math.round(it / 25) * 25).coerceIn(0, 100) } ?: 0
    val tint = (battery ?: 100.0).let { if (it < 15) Theme.stop else if (it < 30) Theme.amber else Theme.green }
    val tiles: List<@Composable (Modifier) -> Unit> = listOf(
        { Vital("battery.${level}percent", "Battery", battery?.let { "${it.roundedInt()}%" }, it, tint) },
        { Vital("gearshape.fill", "Warmest motor", motor?.let { CareWords.number(it, "°C") }, it) },
        { Vital("cpu.fill", "Board", board?.let { CareWords.number(it, "°C") }, it) },
    )
    if (LocalDensity.current.fontScale > 1.4f) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { for (tile in tiles) tile(Modifier.fillMaxWidth()) }
    else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (tile in tiles) tile(Modifier.weight(1f)) }
}
/** One number of the duck's body. */
@Composable
fun Vital(sign: String, name: String, value: String?, modifier: Modifier = Modifier, tint: Color = Theme.green) {
    Column(
        modifier.background(Theme.base, RoundedCornerShape(14.dp)).padding(horizontal = 6.dp, vertical = 10.dp).semantics(mergeDescendants = true) {},
        Arrangement.spacedBy(3.dp), Alignment.CenterHorizontally,
    ) {
        Icon(symbol(sign), null, Modifier.size(18.dp), tint = tint)
        Text(value ?: "—", style = MaterialTheme.typography.titleMedium.monospacedDigit())
        Text(name, style = MaterialTheme.typography.labelMedium, color = Theme.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** What goes on now, the one thing to do, and what else to know. */
@Composable
internal fun CareNow(care: Care, advice: List<CareAdvice>, open: (CareTopic) -> Unit, ask: (Sure) -> Unit) {
    val jobs = care.desk.jobs(of = care.id)
    if (jobs.isEmpty() && advice.isEmpty()) return
    fun act(deed: CareAdvice.Deed) {
        when (deed) {
            is CareAdvice.Deed.Open -> open(deed.topic)
            CareAdvice.Deed.Reconnect -> care.refresh()
            CareAdvice.Deed.Nothing -> {}
            CareAdvice.Deed.GetUp -> {
                val up = { care.run("Getting up", on = CareTopic.power) { care.desk.flock.api.getUp(care.id, peer = care.desk.flock.peer) } }
                if (!care.isReal) up() else ask(Sure("Help ${care.name} up?", "It moves every joint to stand up by itself. Clear the floor around it and keep your hands away.", "Get up", sign = "figure.stand", danger = false, act = up))
            }
        }
    }
    Column(Modifier.animateContentSize(), Arrangement.spacedBy(12.dp)) {
        for (job in jobs) key(job.id) {
            Surface({ open(job.topic) }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(Theme.radius), color = Theme.mint, contentColor = Theme.ink) {
                Column(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                        Column(Modifier.weight(1f)) {
                            Text("${job.doing}…", style = MaterialTheme.typography.titleMedium)
                            Text(job.topic.title, style = MaterialTheme.typography.bodyMedium, color = Theme.sub)
                        }
                        Icon(symbol("chevron.right"), null, tint = Theme.sub)
                    }
                    if (job.topic == CareTopic.updates) UpdateBar(care, "daemon")
                }
            }
        }
        advice.forEachIndexed { i, one -> key(one.id) { AdviceCard(one, big = i == 0 && one.level != CareAdvice.Level.idea) { act(one.deed) } } }
    }
}
/** `big` is the one thing to do now. The headline above already says its name. */
@Composable
private fun AdviceCard(advice: CareAdvice, big: Boolean, act: () -> Unit) = Card(Modifier.fillMaxWidth()) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            val tint = when (advice.level) { CareAdvice.Level.urgent -> Theme.stop; CareAdvice.Level.soon -> Theme.amber; CareAdvice.Level.idea -> Theme.green }
            Icon(symbol(if (advice.level == CareAdvice.Level.idea) "lightbulb.fill" else "exclamationmark.triangle.fill"), null, tint = tint)
            Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                if (!big) Text(advice.title, style = MaterialTheme.typography.titleMedium)
                Text(advice.detail, style = if (big) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium, color = if (big) Theme.ink else Theme.sub)
                if (!big && advice.button.isNotEmpty()) FilledTonalButton(act, Modifier.padding(top = 8.dp)) { Text(advice.button) }
            }
        }
        if (big && advice.button.isNotEmpty()) Button(act, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(advice.button, style = MaterialTheme.typography.titleMedium) }
    }
}

/** The sign of a page on its own small tile. */
@Composable
fun TopicSign(topic: CareTopic) = Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(Theme.mint), Alignment.Center) { Icon(symbol(topic.sign), null, Modifier.size(22.dp), tint = Theme.green) }
