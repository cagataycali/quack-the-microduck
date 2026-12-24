package technology.tiny.quack.care

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.Section
import technology.tiny.quack.kit.CareTag
import technology.tiny.quack.kit.CareTopic
import technology.tiny.quack.kit.MapAge
import technology.tiny.quack.kit.QuackError
import technology.tiny.quack.kit.json
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.reduceMotion
import technology.tiny.quack.look.symbol
import technology.tiny.quack.map.rememberNow

private const val waiting = "Hold the sticker to the duck now"

/** NFC stickers: touch the duck with one and it does what the sticker says. */
@Composable
fun TagsPage(care: Care) {
    var kind by rememberSaveable { mutableStateOf("") }
    var own by rememberSaveable { mutableStateOf("") }
    var seen by retain { mutableStateOf<CareTag?>(null) }
    val tags = care.links?.tags.orEmpty()
    val last = care.calm.live.scanned
    val now = rememberNow()
    val known = tags.entries.sortedBy { it.value }.map { it.key }
    // The list may arrive after the page opened. What somebody chose or wrote stays.
    LaunchedEffect(tags.isEmpty()) { if (kind.isEmpty() && own.isEmpty()) kind = known.firstOrNull() ?: "" }
    val text = kind.ifEmpty { own.trim() }
    val able = care.isNear && !care.isBusy(CareTopic.tags)
    fun hold(on: Boolean, said: String) = care.run("Saving", on = CareTopic.tags) { care.ask("nfc.hold", json("on" to on)); said }

    CarePage(care, CareTopic.tags, pulls = false) {
        Section { note("Touch the duck with an NFC sticker and it does what the sticker says. Any blank NTAG sticker works.") }
        if (care.desk.job(care.id, CareTopic.tags)?.doing == waiting) Section { item { Hold() } } else JobNote(care, CareTopic.tags)
        Section("Make one", footer = care.near) {
            if (known.isNotEmpty()) choice("It says", kind, known + "", { tags[it] ?: "Something else" }, enabled = able) { kind = it }
            if (kind.isEmpty()) item { Field(own, { own = it.take(300) }, "Text on the sticker", Modifier.padding(rowRoom), enabled = able) }
            action("Write a sticker", "pencil", enabled = able && text.isNotEmpty()) {
                care.run(waiting, on = CareTopic.tags) {
                    val answer = care.ask("nfc.write", json("text" to text))
                    if (answer["written"].bool != true) throw QuackError.Refused(answer["reason"].string ?: "No sticker was written.")
                    "The sticker is ready"
                }
            }
        }
        Section("Look at one") {
            if (last != null) fact("Last tag", "${last.words(tags)}, ${MapAge.words(now - last.at)}")
            action("Read a sticker", "wave.3.right", enabled = able) {
                seen = null
                care.run(waiting, on = CareTopic.tags) {
                    val answer = care.ask("nfc.read")
                    if (answer["read"].bool != true) throw QuackError.Refused(answer["reason"].string ?: "No sticker was read.")
                    seen = CareTag.read(answer, known = tags)
                    ""
                }
            }
            seen?.let {
                fact("Sticker", it.id)
                facts(it.facts)
                if (it.facts.isEmpty()) note(it.reason.ifEmpty { "The sticker is empty." })
            }
        }
        Section(footer = "Useful while you stick one on the duck itself.") {
            action("Ignore stickers for a minute", "hand.raised.fill", enabled = able) { hold(true, "Stickers do nothing for one minute") }
            action("Listen again", "ear.fill", enabled = able) { hold(false, "Listening for stickers") }
        }
    }
}

/** The robot waits for the sticker. */
@Composable
private fun Hold() {
    val still = reduceMotion()
    val beat by rememberInfiniteTransition().animateFloat(0.35f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse))
    Column(Modifier.fillMaxWidth().padding(24.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Assertive }, Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        Icon(symbol("wave.3.right"), null, Modifier.size(56.dp).graphicsLayer { alpha = if (still) 1f else beat }, tint = Theme.green)
        Text(waiting, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
    }
}
