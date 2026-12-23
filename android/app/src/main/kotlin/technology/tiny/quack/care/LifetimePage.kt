package technology.tiny.quack.care

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.max
import technology.tiny.quack.app.Section
import technology.tiny.quack.app.SectionScope
import technology.tiny.quack.kit.CareLife
import technology.tiny.quack.kit.CareTopic
import technology.tiny.quack.kit.CareWords
import technology.tiny.quack.kit.json
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.monospacedDigit

/** The robot's vet book: what it did, how its motors wear, and its diary. */
@Composable
fun LifetimePage(care: Care) = CarePage(care, CareTopic.lifetime) {
    JobNote(care, CareTopic.lifetime)
    Reading(care, "robot.vetbook") { json -> LifeSections(care, remember(json) { CareLife.read(json) }) }
    if (care.isReal) { DiaryNote(care); ShareCard(care) }
}

@Composable
private fun LifeSections(care: Care, life: CareLife) {
    Section(footer = if (care.isReal) "" else "This is the simulation's own record. It starts again with the dashboard.") {
        item {
            Column(Modifier.fillMaxWidth().padding(16.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(2.dp)) {
                Text(if (life.distance >= 1000) "${CareWords.fixed(life.distance / 1000, 1)} km" else "${life.distance.roundedInt()} m", style = MaterialTheme.typography.displaySmall)
                Text("walked${life.opened?.let { " since ${CareWords.day(it, long = true, time = false)}" } ?: ""}, awake for ${CareWords.span(life.awake)}", style = MaterialTheme.typography.bodyLarge, color = Theme.sub)
            }
        }
    }
    if (life.time.isNotEmpty()) Section("How it spends its time") {
        item {
            val most = life.time.maxOf { it.seconds }
            Column(Modifier.padding(16.dp), Arrangement.spacedBy(14.dp)) {
                for (row in life.time) Column(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(6.dp)) { FactRow(row.name, CareWords.span(row.seconds)); Bar(row.seconds, most) }
            }
        }
    }
    if (life.facts.isNotEmpty()) Section("So far") { facts(life.facts) }
    if (life.records.isNotEmpty()) Section("Records") { facts(life.records) }
    if (life.motors.isNotEmpty()) Section("Motors", footer = "Turns so far. Open one for its history.") { for (motor in life.motors) motor(motor, life.motors.maxOf { it.turns }) }
    if (care.isReal && life.activity.isNotEmpty()) Section { more("Activity and maintenance", life.activity) }
    if (life.diary.isNotEmpty()) Diary(life.diary)
}

/** A bar as long as its share of the longest one. All of them begin at the same line; the number stands above it. */
@Composable
private fun Bar(value: Double, most: Double) {
    val color = Theme.green
    val share = if (most > 0) (value / most).coerceIn(0.0, 1.0).toFloat() else 0f
    Canvas(Modifier.fillMaxWidth().height(8.dp).clearAndSetSemantics {}) {
        val end = CornerRadius(4.dp.toPx())
        // Never so short that it is not there.
        val length = max(2.dp.toPx(), size.width * share)
        drawPath(Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, Size(length, size.height)), topRight = end, bottomRight = end)) }, color)
    }
}

private fun SectionScope.motor(motor: CareLife.Motor, most: Double) = item {
    val open = rememberSaveable(motor.id) { mutableStateOf(false) }
    Fold(open, label = {
        Column(
            Modifier.clearAndSetSemantics {
                contentDescription = "${motor.joint}, motor ${motor.id}. ${motor.turns.roundedInt()} turns, hottest ${motor.hottestC.roundedInt()} degrees" + if (motor.cutouts > 0) ", cut out ${motor.cutouts} times" else ""
            },
            Arrangement.spacedBy(6.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(motor.joint, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Text("${CareWords.number(motor.turns.rounded())} · ${motor.hottestC.roundedInt()}°", style = MaterialTheme.typography.bodyMedium.monospacedDigit(), color = Theme.sub)
            }
            Bar(motor.turns, most)
            val worn = listOfNotNull(if (motor.cutouts > 0) "Cut out ${motor.cutouts}×" else null, if (motor.retired.isNotEmpty()) "replaced ${motor.retired.size}×" else null).joinToString()
            if (worn.isNotEmpty()) SmallWarning(worn)
        }
    }) {
        for (fact in motor.facts) FactRow(fact.label, fact.value)
        motor.retired.forEachIndexed { i, facts ->
            Text("The motor before" + if (motor.retired.size > 1) " · ${i + 1}" else "", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall)
            for (fact in facts) FactRow(fact.label, fact.value)
        }
    }
}
private fun Double.rounded(): Double = Math.rint(this)

private const val few = 12
@Composable
private fun Diary(diary: List<CareLife.Entry>) {
    var all by rememberSaveable { mutableStateOf(false) }
    // A long life has hundreds of entries: some with every picture, so that the tap is answered at once.
    var shown by remember { mutableIntStateOf(few) }
    LaunchedEffect(all, diary.size) { if (!all) shown = few else while (shown < diary.size) { withFrameNanos {}; shown += few } }
    Section("Diary") {
        for (entry in diary.take(shown)) item {
            Column(Modifier.fillMaxWidth().padding(rowRoom).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(2.dp)) {
                Text(entry.text.ifEmpty { entry.kind }, style = MaterialTheme.typography.bodyLarge)
                Text("${entry.kind} · ${CareWords.day(entry.date)}", style = MaterialTheme.typography.bodySmall, color = Theme.sub)
            }
        }
        if (diary.size > few) action(if (all) "Show the latest $few" else "Show all ${diary.size} entries") { all = !all }
    }
}

/** A line of one's own in the diary, such as a new foot. */
@Composable
private fun DiaryNote(care: Care) {
    var text by rememberSaveable { mutableStateOf("") }
    val new = text.trim(); val able = care.isNear && !care.isBusy(CareTopic.lifetime)
    Section("New note", footer = care.near) {
        item { Field(text, { text = it.take(400) }, "New diary note", Modifier.padding(rowRoom), hint = "New left foot", enabled = able) }
        action("Write into the diary", "pencil", enabled = able && new.isNotEmpty()) {
            care.run("Writing", on = CareTopic.lifetime) { care.ask("robot.vetbookNote", json("text" to new)); text = ""; care.look("robot.vetbook"); "Written into the diary" }
        }
    }
}

/** Puts its numbers where everybody can see them. */
@Composable
private fun ShareCard(care: Care) {
    var listed by rememberSaveable { mutableStateOf(false) }
    var card by rememberSaveable { mutableStateOf<String?>(null) }
    val sure = rememberSure()
    val context = LocalContext.current
    val able = care.isNear && !care.isBusy(CareTopic.lifetime)
    Section("Show others") {
        switch("Also show it in Pollen's gallery", listed, enabled = able) { listed = it }
        action("Publish a card…", "globe", enabled = able) {
            val gallery = if (listed) ", and into Pollen's public gallery" else ""
            sure.value = Sure(
                "Publish ${care.name}'s card?", "Its numbers, without the diary, go into a public dataset of the Hugging Face account the robot is signed in to$gallery. Everybody can see them.", "Publish", "globe", danger = false,
            ) {
                care.run("Publishing", on = CareTopic.lifetime) {
                    val answer = care.ask("vetbook.share", json("listed" to listed))
                    card = answer["url"].string?.takeIf { it.startsWith("https://") }
                    if (answer["pending"].bool == true) "Sent. Hugging Face still has to save it." else "The card is published"
                }
            }
        }
        card?.let { action("Open the card", "arrow.up.right") { context.browse(it) } }
    }
    SureSheet(sure)
}
