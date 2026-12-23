package technology.tiny.quack.care

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.Section
import technology.tiny.quack.kit.CareBinding
import technology.tiny.quack.kit.CareFact
import technology.tiny.quack.kit.CarePad
import technology.tiny.quack.kit.CareTopic
import technology.tiny.quack.kit.CareWords
import technology.tiny.quack.kit.Sense
import technology.tiny.quack.kit.json
import technology.tiny.quack.kit.read
import technology.tiny.quack.look.Theme

/** What the list of a button shows for going back to what it did at first. No motion has a space before its name. */
private const val original = " default"

/** A gamepad that talks to the robot itself, without the dashboard or this phone. */
@Composable
fun GamepadPage(care: Care) {
    var found by retain { mutableStateOf<List<CarePad>>(emptyList()) }
    val sure = rememberSure()
    val busy = care.isBusy(CareTopic.gamepad)
    fun pair(mac: String?) = care.run(if (mac == null) "Looking for a gamepad" else "Pairing", on = CareTopic.gamepad) {
        val answer = care.ask("pad.pair", if (mac == null) json() else json("mac" to mac))
        found = CarePad.list(answer["candidates"])
        val pad = answer["pad"].read(CarePad)
        if (pad == null) { if (found.isEmpty()) "None was in pairing mode" else "Choose which one to pair" } else { care.look("pad.status"); "Paired ${pad.name}" }
    }
    Watching(care, "care pad", Sense.pad)
    CarePage(care, CareTopic.gamepad) {
        Section { note("A gamepad here talks to the robot itself, without Quack. Start powers the joints, and A sits or stands.") }
        JobNote(care, CareTopic.gamepad)
        Reading(care, "pad.status") { json ->
            val pads = CarePad.list(json["pads"])
            val footer = listOfNotNull("Put the gamepad in pairing mode first, close to the robot.", care.near.ifEmpty { null }, json["driver"].string?.let { "Driver: $it" }).joinToString("\n")
            Section("Gamepads", footer = footer) {
                if (pads.isEmpty()) note("No gamepad is paired.")
                for (pad in pads) row(pad.name, pad.status, sign = "gamecontroller.fill", trailing = {
                    TextButton({ sure.value = care.forgetting(pad) }, enabled = !busy, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Forget") }
                })
                for (pad in found) action("Pair ${pad.name}", "gamecontroller", enabled = !busy) { pair(pad.id) }
                action("Pair a gamepad", "plus", enabled = care.isNear && !busy) { pair(null) }
            }
            if (pads.any { it.connected }) PadTest(care)
        }
        Reading(care, "pad.bindings") { json ->
            Section("Buttons", footer = "What each button of the robot's gamepad starts.") {
                for (b in CareBinding.list(json)) choice(
                    b.id.uppercase(), b.skill, listOf("") + care.motions(b.skill) + if (b.overridden) listOf(original) else emptyList(),
                    { if (it.isEmpty()) "Nothing" else if (it == original) "Back to the original" else care.about.moves.firstOrNull { m -> m.name == it }?.label ?: CareWords.spoken(it) },
                    detail = b.error, enabled = !busy,
                ) { chosen ->
                    if (chosen != b.skill) care.run("Saving", on = CareTopic.gamepad) {
                        care.ask("pad.bind", if (chosen == original) json("button" to b.id) else json("button" to b.id, "skill" to chosen))
                        care.look("pad.bindings")
                        "${b.id.uppercase()} changed"
                    }
                }
            }
        }
    }
    SureSheet(sure)
}
/** Everything a button can start: what the dashboard says this duck knows. */
private fun Care.motions(now: String): List<String> =
    (listOf(now) + about.moves.map { it.name } + about.expressions + if (calm.live.seat != null) listOf("sit_toggle") else emptyList()).filter { it.isNotEmpty() }.distinct()
private fun Care.forgetting(pad: CarePad) = Sure("Forget ${pad.name}?", "It has to be paired again to come back.", "Forget", "gamecontroller") {
    run("Forgetting", on = CareTopic.gamepad) { ask("pad.forget", json("mac" to pad.id)); look("pad.status"); "Forgot ${pad.name}" }
}

/** What the robot hears from the gamepad while somebody presses its buttons. */
@Composable
private fun PadTest(care: Care) {
    val pad by remember(care) { derivedStateOf { care.duck.live.pad } }
    Section("Try it") {
        val trouble = pad?.trouble.orEmpty(); val seen = pad?.seen?.takeIf { it.fields != null }
        if (trouble.isNotEmpty()) warning(trouble)
        else if (seen == null) note("Press a button on the gamepad to test it.")
        else {
            val held = seen["held"].array.orEmpty().mapNotNull { it.string }.map(CarePad::button)
            item {
                Box(Modifier.fillMaxWidth().heightIn(min = 84.dp).padding(16.dp), Alignment.Center) {
                    Text(if (held.isEmpty()) "Press a button" else held.joinToString(" + "), style = MaterialTheme.typography.headlineMedium, color = if (held.isEmpty()) Theme.sub else Theme.green, textAlign = TextAlign.Center)
                }
            }
            fact("Last button", seen["last"].string?.let(CarePad::button))
            more("Sticks and triggers", seen["axes"].fields.orEmpty().toSortedMap().map { CareFact(it.key.replace("ABS_", ""), CareWords.plain(it.value)) })
            fact("Dropped reports", if (seen["dropped"].isNull) "0" else CareWords.plain(seen["dropped"]))
            pad?.imu?.seen?.let { more("Its motion sensor", CareFact.all(it)) }
        }
    }
}
