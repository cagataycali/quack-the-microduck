package technology.tiny.quack.agents

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.LocalPath
import technology.tiny.quack.app.Question
import technology.tiny.quack.app.Screen
import technology.tiny.quack.app.Section
import technology.tiny.quack.kit.AgentsInfo
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.ThinkerInfo
import technology.tiny.quack.kit.ThinkerRules
import technology.tiny.quack.kit.ThinkerSettings
import technology.tiny.quack.kit.instant
import technology.tiny.quack.kit.turnsInWords
import technology.tiny.quack.kit.unasked
import technology.tiny.quack.kit.words
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.reduceMotion
import technology.tiny.quack.look.symbol
import technology.tiny.quack.talk.MarkdownText
import technology.tiny.quack.talk.ago

/** What the person sees of a duck here. The live one changes 15 times a second, and none of that matters on this screen. */
private data class Seen(val duck: Duck, val key: List<Any?>) {
    constructor(duck: Duck) : this(duck, listOf(duck.id, duck.name, duck.isReal, duck.live.online, duck.live.control?.keep, duck.live.camera))
    override fun equals(other: Any?) = other is Seen && other.key == key
    override fun hashCode() = key.hashCode()
}
/** What stays while the page is open, also below another one. */
private class ThinkerChoice {
    var duck by mutableStateOf<String?>(null)
    /** A change that waits for a yes. It names its duck, because another one may be chosen in the meantime. */
    class Asked(val duck: Duck, val text: String, val new: ThinkerSettings)
    var asked by mutableStateOf<Asked?>(null)
    var askingMotion by mutableStateOf<Duck?>(null)
    /** What was just switched, so the switch does not jump back while the dashboard answers. */
    var sent by mutableStateOf<ThinkerSettings?>(null)
}

/** One duck's Thinker: whether it lives by itself, how often it thinks, what it may do, and what it thought. */
@Composable
internal fun ThinkerScreen(agents: AgentsModel) {
    val model = AppModel.shared
    val flock = LocalFlock.current
    val path = LocalPath.current
    val choice = retain { ThinkerChoice() }
    val seen by remember(flock) { derivedStateOf { (choice.duck?.let(flock::duck) ?: flock.focus ?: flock.ducks.firstOrNull())?.let(::Seen) } }
    val names by remember(flock) { derivedStateOf { flock.about.map { it.id to it.name } } }

    fun save(id: String, new: ThinkerSettings) {
        choice.sent = new
        model.scope.launch { agents.change { flock.api.set(thinker = new, duck = id) }; choice.sent = null }
    }
    /** One question at most: about the AI service with the costs in it the first time, later only about the costs. */
    fun want(rules: ThinkerRules, next: ThinkerSettings, old: ThinkerSettings) {
        val costs = rules.question(before = next)
        model.scope.launch {
            val sharing = try { flock.api.unasked(thinker = next, instead = old) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
            when {
                sharing != null -> if (model.allows(sharing, note = costs.orEmpty())) save(rules.duck.id, next)
                costs != null -> choice.asked = ThinkerChoice.Asked(rules.duck, costs, next)
                else -> save(rules.duck.id, next)
            }
        }
    }

    AgentsPage("Thinker", agents) { info ->
        val duck = seen?.duck ?: return@AgentsPage
        val thinker = info.thinkers[duck.id] ?: return@AgentsPage
        val rules = ThinkerRules(info, duck, model.settings)
        val now = choice.sent ?: thinker.settings
        val free = !agents.busy
        fun set(next: ThinkerSettings) = want(rules, next, now)

        if (names.size > 1) part("ducks") { Ducks(info, names, duck.id) { choice.duck = it; choice.sent = null } }
        part("now") { Now(rules, thinker, free) { agents.act { flock.api.thinkNow(duck.id); null } } }
        part("rhythm") {
            val turns = ThinkerSettings.turnsInWords(now.minutes)
            Section(footer = "${if (now.minutes == 0) "Up to" else "About"} $turns turns a day, also while Quack is closed. Your provider bills each one.") {
                rules.think?.let { hint -> item { HintRow(hint) } }
                switch("Think in the background", now.on, enabled = free && (rules.think == null || now.on)) { set(now.copy(on = it, senses = now.senses && it)) }
                choice("How often", now.minutes, ThinkerSettings.paces, ::pace, enabled = free) { if (it != now.minutes) set(now.copy(minutes = it, senses = false)) }
            }
        }
        part("may") {
            Section("${duck.name} may") {
                switch("Gesture and move", now.gestures, enabled = free) { set(now.copy(gestures = it)) }
                rules.gestures?.let { hint -> item { HintRow(hint, if (hint.fix == ThinkerRules.Fix.controls) "Switch motion on" else null) { choice.askingMotion = duck } } }
                switch("Speak out loud", now.speak, enabled = free) { set(now.copy(speak = it)) }
                rules.speak?.let { hint -> item { HintRow(hint, if (hint.fix == ThinkerRules.Fix.voice) "Open Voice" else null) { path.open(AgentPage.voice, agents) } } }
                switch("Message me on Telegram", now.telegram, enabled = free) { set(now.copy(telegram = it)) }
                rules.telegram?.let { hint -> item { HintRow(hint, "Open Telegram") { path.open(AgentPage.telegram, agents) } } }
                if (now.telegram && duck.isReal) switch("Send a photo along", now.photos, enabled = free) { set(now.copy(photos = it)) }
            }
        }
        if (rules.showsSenses) part("senses") {
            Section(
                footer = if (flock.api.dashboard.isDemo) "With your own duck this sends four-second clips with sound to OpenAI all the time. The demo sends nothing."
                else "${duck.name} sends four-second clips with sound to OpenAI all the time, also while Quack is closed. It does what people near it ask, and can walk by itself.",
            ) {
                switch("Use its own camera and microphone", now.senses, enabled = free && rules.senses == null) { set(now.copy(senses = it, on = it, minutes = 0)) }
                rules.senses?.let { hint -> item { HintRow(hint, if (hint.fix == ThinkerRules.Fix.voice) "Open Voice" else null) { path.open(AgentPage.voice, agents) } } }
            }
        }
        part("live") {
            Section(footer = rules.live ?: "Wave or say hello, and ${duck.name} answers with a gesture and a line.") { row("Watch and listen live", sign = "eye.fill", onClick = { path.push(Screen.live) }) }
        }
        val old = thinker.thoughts.filter { it.text != thinker.last }
        if (old.isNotEmpty()) part("past") {
            Section("Earlier thoughts") {
                for (row in old) item {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(6.dp)) {
                        ProvideTextStyle(MaterialTheme.typography.bodyMedium) { MarkdownText(row.text) }
                        Text(ago(row.date), color = Theme.sub, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
    choice.asked?.let { asked -> Question("Are you sure?", asked.text, "Turn on", { choice.asked = null }) { save(asked.duck.id, asked.new) } }
    choice.askingMotion?.let { duck ->
        Question("Switch motion on?", "${duck.name} can then move at any time, also when no phone or browser is connected. Clear the floor and stay near.", "Switch motion on", { choice.askingMotion = null }) {
            // `enable` leaves out ducks whose motion is on already. With an older dashboard it must also stay on.
            model.attempt { flock.send("arm", mapOf("keep" to true), ids = listOf(duck.id)) { it.live.online } }
        }
    }
}
private fun pace(minutes: Int): String = when {
    minutes == 0 -> "All the time"
    minutes == 60 -> "Every hour"
    minutes % 60 == 0 -> "Every ${minutes / 60} hours"
    else -> "Every $minutes minutes"
}

@Composable
private fun Ducks(info: AgentsInfo, ducks: List<Pair<String, String>>, chosen: String, choose: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        for ((id, name) in ducks) {
            val on = id == chosen
            Surface({ choose(id) }, Modifier.semantics { selected = on }, shape = RoundedCornerShape(16.dp), color = if (on) Theme.green else Theme.paper, contentColor = if (on) Theme.onGreen else Theme.ink) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text(name, style = MaterialTheme.typography.titleSmall)
                    Text(info.thinkers[id]?.words ?: "Loading", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

/** What it does now, and the last thing it thought. */
@Composable
private fun Now(rules: ThinkerRules, thinker: ThinkerInfo, free: Boolean, think: () -> Unit) {
    val awake = thinker.on || thinker.live.isNotEmpty()
    Section {
        item {
            Column(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Bulb(awake, (thinker.thinking || thinker.listening) && !reduceMotion())
                    Text(thinker.words, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleMedium)
                    if (thinker.on && !thinker.senses) FilledTonalButton(think, enabled = rules.canThinkNow && free) { Text("Think now") }
                }
                if (thinker.last.isNotEmpty()) {
                    ProvideTextStyle(MaterialTheme.typography.bodyMedium) { MarkdownText(thinker.last) }
                    if (thinker.lastAt > 0) Text(ago(instant(thinker.lastAt)), color = Theme.sub, style = MaterialTheme.typography.labelMedium)
                } else Text("${rules.duck.name} can greet people, look at new things, explore its map and rest when the battery is low, all by itself.", color = Theme.sub, style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (thinker.error.isNotEmpty()) item { Trouble(thinker.error) }
    }
}
@Composable
private fun Bulb(on: Boolean, works: Boolean) {
    val beat = if (works) rememberInfiniteTransition(label = "thinking").animateFloat(1f, 0.35f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "bulb") else null
    Icon(symbol("lightbulb.fill"), null, Modifier.graphicsLayer { alpha = beat?.value ?: 1f }, tint = if (on) Theme.amber else Theme.sub)
}
/** Something is wrong with this one part. */
@Composable
internal fun Trouble(text: String, modifier: Modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
    Row(modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        Icon(symbol("exclamationmark.triangle.fill"), null, tint = Theme.amberText)
        Text(text, Modifier.weight(1f), Theme.amberText, style = MaterialTheme.typography.bodyMedium)
    }
}
