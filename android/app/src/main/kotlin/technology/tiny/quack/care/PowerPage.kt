package technology.tiny.quack.care

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.Args
import technology.tiny.quack.app.LimitedText
import technology.tiny.quack.app.Section
import technology.tiny.quack.app.SectionScope
import technology.tiny.quack.kit.CareTopic
import technology.tiny.quack.kit.CareWords
import technology.tiny.quack.kit.json
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.monospacedDigit

private class Deed(val call: String, val sign: String, val title: String, val about: String, val doing: String, val sure: String, val first: String? = null) {
    /** What makes it fall or switches it off waits until somebody says they are there. */
    val danger: Boolean get() = first != null
}
private const val hold = "I hold it with both hands"
private val gentle = listOf(
    Deed("robot.enable", "play.fill", "Start", "Powers the joints, stands up and is ready to walk.", "Starting", "It stands up and every joint moves. Clear the floor around it and keep your hands away."),
    Deed("robot.rest", "moon.fill", "Rest", "Sits down, then switches its joints off.", "Going to rest", "It sits down and its joints go soft."),
    Deed("home", "house.fill", "Return home", "Returns to the home pose with policy control off.", "Returning home", "The joints will move, and it no longer balances by itself afterwards."),
    Deed("robot.init", "figure.stand", "Stand stiff", "Powers the joints and holds the home pose without balancing.", "Standing up", "Every joint moves to the home pose. It does not balance there."),
)
private val off = Deed("robot.relax", "bolt.slash.fill", "Motors off now", "Cuts the power of all joints at once. It collapses.", "Letting go", "It collapses right away, wherever it stands.", hold)

/**
 * Everything about its joints and its switch. What only needs a tap is a row; what makes it fall asks first and waits
 * until somebody says they hold it.
 */
@Composable
fun PowerPage(care: Care) {
    val sure = rememberSure()
    var motors by retain { mutableStateOf(emptySet<Int>()) }
    val choosing = rememberSaveable { mutableStateOf(false) }

    fun go(deed: Deed) = care.run(deed.doing, on = CareTopic.power) {
        val params = if (deed.call == "home") json("on" to false) else if (deed.call == "robot.rebootMotors") json("ids" to motors.sorted()) else json()
        val answer = care.ask(if (deed.call == "home") "robot.enable" else deed.call, params)
        if (answer["started"].bool == true) CareWords.away else "${care.name} accepted: ${deed.title.lowercase()}"
    }
    fun ask(deed: Deed) { sure.value = Sure("${deed.title}?", deed.sure, deed.title, deed.sign, deed.first, deed.danger) { go(deed) } }

    CarePage(care, CareTopic.power, pulls = false) {
        PowerState(care)
        JobNote(care, CareTopic.power)
        val able = care.about.allowMotion && !care.isBusy(CareTopic.power) && care.calm.live.online
        fun SectionScope.deed(deed: Deed) = action(deed.title, deed.sign, deed.danger, able, deed.about) { ask(deed) }

        Section("Joints") { for (deed in gentle) deed(deed) }
        Section("When a motor fails") {
            deed(off)
            fold(if (motors.isEmpty()) "Which motors: all" else "Which motors: ${motors.sorted().joinToString()}", choosing) {
                for ((base, name) in listOf(20 to "Left leg", 30 to "Head and neck", 10 to "Right leg")) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(name, style = MaterialTheme.typography.bodyMedium, color = Theme.sub)
                    LimitedText { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (id in base until base + 5) Motor(id, id in motors, Modifier.weight(1f)) { motors = if (id in motors) motors - id else motors + id } } }
                }
            }
            deed(Deed(
                "robot.rebootMotors", "arrow.clockwise", if (motors.isEmpty()) "Restart all motors" else if (motors.size == 1) "Restart this motor" else "Restart these ${motors.size} motors",
                "Brings back a motor that switched itself off from heat or strain.", "Restarting the motors", "It goes limp first and collapses.", hold,
            ))
        }
        Section("Computer") {
            deed(Deed(
                "system.reboot", "arrow.triangle.2.circlepath", "Restart the computer", "Takes about a minute.", "Restarting",
                "${care.name} is away for about a minute, and its joints may go soft while the computer restarts.", "It rests, or I hold it",
            ))
            deed(Deed(
                "robot.shutdown", "power", "Shut down", "Sits down and switches off. Only its power button wakes it.", "Shutting down",
                "You cannot switch it on again from here. Somebody has to press the power button on the robot itself.", "Somebody is with the robot",
            ))
        }
    }
    LaunchedEffect(Unit) { if (Args.bool("powerAsk")) sure.value = Sure("${off.title}?", off.sure, off.title, off.sign, off.first) {} }
    SureSheet(sure)
}

@Composable
private fun Motor(id: Int, on: Boolean, modifier: Modifier, change: () -> Unit) {
    Box(
        modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).background(if (on) Theme.green else Theme.base)
            .toggleable(on, role = Role.Checkbox) { change() }.semantics { contentDescription = "Motor $id" },
        Alignment.Center,
    ) { Text("$id", style = MaterialTheme.typography.titleMedium.monospacedDigit(), color = if (on) Theme.onGreen else Theme.ink) }
}

/** What its joints do now. */
@Composable
private fun PowerState(care: Care) {
    val live = care.calm.live
    fun said(value: Boolean?) = value?.let { if (it) "Yes" else "No" }
    Section {
        if (!care.about.allowMotion) note("Movement is off for ${care.name}. Allow it in the duck's settings on the Flock tab first.", "hand.raised.fill", Tone.soon)
        if (!live.online) note(care.apart?.title ?: "${care.name} is away.", "wifi.slash")
        fact("Balancing by itself", said(live.readiness.enabled))
        fact("In its home pose", said(live.readiness.homed))
        fact("Limp", said(live.safety?.limp))
        live.policy?.takeIf { it.isNotEmpty() }?.let { fact("Doing", CareWords.spoken(it)) }
    }
}
