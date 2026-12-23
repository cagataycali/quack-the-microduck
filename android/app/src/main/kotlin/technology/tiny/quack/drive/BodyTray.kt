package technology.tiny.quack.drive

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.kit.DriveLook
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.Stance
import technology.tiny.quack.kit.near
import technology.tiny.quack.kit.rounded
import technology.tiny.quack.kit.titled
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.hex
import technology.tiny.quack.look.symbol

// The trays with sliders: the duck's light, its head and its body.

@Composable
private fun TrayColumn(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, bottom = 14.dp), Arrangement.spacedBy(6.dp), content = content)
@Composable
private fun Note(text: String, color: Color = Theme.faint) = Text(text, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = color)

@Composable
internal fun LightTray(deck: DriveDeck) {
    val lead = deck.lead
    val seen = lead?.live?.light
    val enabled = lead?.ready == true && seen != null
    val lamp = deck.light.held ?: seen?.let { DriveLamp(it.on, it.color, it.level) } ?: DriveLamp()
    TrayColumn {
        Column(Modifier.graphicsLayer { alpha = if (enabled) 1f else 0.5f }, Arrangement.spacedBy(12.dp)) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(lamp.on, enabled, Role.Switch) { deck.light.change(lamp.copy(on = it)) },
                Arrangement.SpaceBetween, Alignment.CenterVertically,
            ) { Text("On", style = MaterialTheme.typography.bodyLarge); Switch(lamp.on, null, enabled = enabled) }
            FlowRow(Modifier.fillMaxWidth().selectableGroup(), Arrangement.SpaceBetween, maxItemsInEachRow = 10) {
                for (name in deck.model.settings?.lights.orEmpty()) {
                    val on = lamp.on && lamp.color == name
                    Box(
                        Modifier.size(48.dp).clip(CircleShape).selectable(on, enabled, Role.RadioButton) { deck.light.change(lamp.copy(on = true, color = name)) }.semantics { contentDescription = name.titled }
                            .then(if (on) Modifier.border(3.dp, Theme.green, CircleShape) else Modifier),
                        Alignment.Center,
                    ) { Box(Modifier.size(34.dp).background(paint(name), CircleShape).border(1.dp, Theme.ink.copy(alpha = 0.25f), CircleShape)) }
                }
            }
            DriveSlider("Brightness", lamp.level * 100, 5.0..100.0, 5.0, "sun.min.fill", "sun.max.fill", { "${near(it)}%" }, enabled) { deck.light.change(lamp.copy(on = true, level = it / 100)) }
            if (seen == null) Note("The duck does not report its light now.")
        }
    }
}
/** The names are colours of the web, so an unknown one shows as grey. */
private fun paint(name: String): Color = hex(
    when (name) {
        "white" -> 0xFFFFFF; "red" -> 0xFF3B30; "green" -> 0x34C759; "blue" -> 0x2F6BFF; "yellow" -> 0xFFD60A; "cyan" -> 0x32D7F0
        "magenta" -> 0xE83BE8; "orange" -> 0xFF9500; "purple" -> 0xAF52DE; "pink" -> 0xFF5C8A; else -> 0x9AA09C
    },
)

@Composable
internal fun BodyTray(deck: DriveDeck) {
    val flock = LocalFlock.current
    val targets = flock.calm.targets
    val lead = deck.lead
    val seat = lead?.live?.seat
    val reach = deck.reach
    val free = targets.any { it.free }
    val driving = targets.any { it.control.driving }
    val still = free && seat != true && !driving
    TrayColumn {
        Seat(deck, targets, free && !driving)
        Title("Head") { if (lead?.isReal == true) Response(deck) }
        // Right and up are to the right on every slider, whatever the sign of the joint.
        Turn("Turn", { it.yaw }, reach.head("yaw"), "left", "right", "arrow.left", "arrow.right", free, deck, true) { v -> copy(yaw = v) }
        Turn("Nod", { it.pitch }, reach.head("pitch"), "down", "up", "arrow.down", "arrow.up", free, deck, true) { v -> copy(pitch = v) }
        Turn("Tilt", { it.roll }, reach.head("roll"), "left", "right", "arrow.counterclockwise", "arrow.clockwise", free, deck, false) { v -> copy(roll = v) }
        Turn("Neck", { it.neck }, reach.head("neck"), "down", "up", "arrow.down.to.line", "arrow.up.to.line", free, deck, true) { v -> copy(neck = v) }
        Title("Body")
        Posture(deck, lead?.id, still, free)
        if (seat == true) Note("Sitting, it moves only its head and beak.")
    }
}
/** These follow the duck itself, so they alone are composed again with its readings. */
@Composable
private fun Posture(deck: DriveDeck, id: String?, still: Boolean, free: Boolean) {
    val stance = id?.let { LocalFlock.current.duck(it) }?.live?.stance ?: Stance()
    val pose = deck.pose.held ?: DrivePose(stance.height, stance.roll, stance.pitch)
    val reach = deck.reach
    DriveSlider("Height", pose.height, reach.body("height"), 0.0, "arrow.down.to.line", "arrow.up.to.line", { "${near(it)} mm" }, still) { deck.pose.change(pose.copy(height = it.rounded())) }
    Angle("Side", pose.roll, reach.body("roll"), "left", "right", "arrow.left", "arrow.right", still, false) { deck.pose.change(pose.copy(roll = it)) }
    Angle("Front", pose.pitch, reach.body("pitch"), "back", "forward", "arrow.backward.to.line", "arrow.forward.to.line", still, false) { deck.pose.change(pose.copy(pitch = it)) }
    DriveSlider("Beak", (deck.beak.held ?: stance.open) * 100, 0.0..100.0, 0.0, "mouth", "mouth.fill", { "${near(it)}%" }, free) { deck.beak.change(it / 100) }
}
@Composable
private fun Turn(
    title: String, of: (DriveLook) -> Double, range: ClosedFloatingPointRange<Double>, less: String, more: String, low: String, high: String, enabled: Boolean, deck: DriveDeck, flipped: Boolean,
    edit: DriveLook.(Double) -> DriveLook,
) = Angle(title, of(deck.head.held ?: deck.seenLook), range, less, more, low, high, enabled, flipped) { v -> deck.look { edit(v) } }
@Composable
private fun Angle(title: String, value: Double, range: ClosedFloatingPointRange<Double>, less: String, more: String, low: String, high: String, enabled: Boolean, flipped: Boolean, change: (Double) -> Unit) {
    val sign = if (flipped) -1.0 else 1.0
    DriveSlider(
        title, value * sign, if (flipped) -range.endInclusive..-range.start else range, 0.0, low, high,
        { v -> if (near(v) == 0) "0°" else "${near(abs(v))}° ${if (v < 0) less else more}" }, enabled,
    ) { change((it * sign).rounded()) }
}
@Composable
private fun Title(text: String, more: @Composable () -> Unit = {}) = Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(top = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
    Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.labelLarge, color = Theme.faint)
    more()
}
@Composable
private fun Response(deck: DriveDeck) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton({ open = true }) { Icon(symbol("speedometer"), null, Modifier.padding(end = 6.dp).size(18.dp)); Text("Response") }
        DriveMenu(open, { open = false }) {
            for ((name, value) in listOf("As the robot likes" to null, "Smooth" to 0.1, "Quick" to 0.4, "At once" to 1.0)) DriveMenuItem(name, chosen = deck.response == value) { deck.response = value; open = false }
        }
    }
}
@Composable
private fun Seat(deck: DriveDeck, targets: List<Duck>, free: Boolean) {
    if (targets.none { it.live.seat != null }) return
    val canSit = { duck: Duck -> duck.free && duck.live.seat == false && duck.live.locomotion != "roller" }
    val down = targets.any(canSit) || targets.none { it.live.seat == true }
    FilledTonalButton(
        { deck.model.send("seat", mapOf("name" to if (down) "sit" else "stand")) { if (down) canSit(it) else it.free && it.live.seat == true } },
        Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = free && (!down || targets.any(canSit)),
    ) {
        Icon(symbol(if (down) "chair.fill" else "figure.stand"), null, Modifier.padding(end = 8.dp).size(20.dp))
        Text(if (down) "Sit down" else "Stand up")
    }
    if (targets.any { it.live.locomotion == "roller" }) Note("Switch to walk mode in Care to sit or wander.", Theme.amberText)
}
