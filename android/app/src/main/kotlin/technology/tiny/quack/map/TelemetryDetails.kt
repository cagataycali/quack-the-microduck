package technology.tiny.quack.map

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.kit.About
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.LiveJoint
import technology.tiny.quack.kit.Reach
import technology.tiny.quack.kit.limbs
import technology.tiny.quack.kit.name
import technology.tiny.quack.kit.near
import technology.tiny.quack.kit.nearness
import technology.tiny.quack.kit.titled
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.monospacedDigit

private fun yes(v: Boolean?, yes: String, no: String): String = if (v == null) "—" else if (v) yes else no
/** With a real minus sign. */
private fun number(form: String, v: Double): String = String.format(Locale.ROOT, form, v).replace("-", "−")
@Composable
internal fun Line() = HorizontalDivider(color = Theme.line)
@Composable
internal fun Small(text: String) = Text(text, style = MaterialTheme.typography.labelMedium, color = Theme.sub)

internal fun readySummary(duck: Duck): String {
    val live = duck.live
    return when {
        live.safety?.fallen == true -> "Not while it lies on the floor"
        live.safety?.pickedUp == true -> "Not while somebody holds it"
        !live.control.blocked.isNullOrEmpty() -> live.control.blocked!!
        live.readiness.homed == false -> "It has not found its starting position yet"
        live.readiness.enabled == false -> "Its motors are asleep"
        live.seat == true -> "Everything answers. It is sitting."
        else -> "Everything answers"
    }
}
@Composable
fun ReadyRows(duck: Duck) {
    val live = duck.live; val safety = live.safety
    live.health.reason?.takeIf { it.isNotEmpty() }?.let { Trouble(it) }
    Fact("Board", yes(live.health.healthy, "Healthy", "Needs a look"), live.health.healthy == false)
    Fact("Starting position", yes(live.readiness.homed, "Found", "Not yet"), live.readiness.homed == false)
    Fact("Motor control", yes(live.readiness.enabled, "On", "Asleep"), live.readiness.enabled == false)
    Fact("Posture", yes(live.readiness.sitting, "Sitting", "Standing"))
    if (duck.isReal) Fact("Camera", if (live.camera) "Fresh pictures" else "No pictures", !live.camera)
    Line()
    Fact("On its feet", yes(safety?.fallen?.not(), "Yes", "Fallen"), safety?.fallen == true)
    Fact("In somebody’s hands", yes(safety?.pickedUp, "Yes", "No"), safety?.pickedUp == true)
    Fact("Limp", yes(safety?.limp, "Yes", "No"), safety?.limp == true)
    if (live.petted) Fact("Petted", "Now")
}

internal fun walkSummary(duck: Duck): String {
    val move = duck.live.move?.takeIf { it.applied.size == 3 } ?: return "Nothing reported"
    if (move.limitedBy.isNotEmpty()) return "Held back by " + move.limitedBy.joinToString(", ") { it.titled.lowercase() }
    return if (move.applied.all { abs(it) < 0.01 }) "Standing still" else "On the move"
}
/** What was asked of the legs and what they do: the bar is applied, the line is requested. */
@Composable
fun WalkRows(duck: Duck) {
    val move = duck.live.move
    val top = (AppModel.shared.settings?.reach ?: Reach.usual).speed
    Fact("Doing", duck.live.policy?.titled ?: "—")
    duck.live.locomotion?.let { Fact("Moves on", if (it == "roller") "Skates" else "Feet") }
    @Composable
    fun axis(title: String, plus: String, minus: String, i: Int, top: Double, unit: String) {
        val applied = move?.applied?.getOrNull(i); val asked = move?.requested?.getOrNull(i)
        fun words(v: Double?) = if (v == null) "—" else if (abs(v) < 0.005) "0" else number("%.2f", abs(v)) + " $unit " + if (v > 0) plus else minus
        Bar(title, words(applied), (applied ?: 0.0) / top, asked?.let { it / top }, "Applied ${words(applied)}, requested ${words(asked)}")
    }
    axis("Forward and back", "forward", "back", 0, top, "m/s")
    axis("Sideways", "left", "right", 1, top, "m/s")
    axis("Turning", "left", "right", 2, 1.0, "rad/s")
    Row(Modifier.clearAndSetSemantics {}, Arrangement.spacedBy(16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { Spacer(Modifier.size(16.dp, 8.dp).background(Theme.green, CircleShape)); Small("Applied") }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { Spacer(Modifier.size(3.dp, 14.dp).background(Theme.ink, CircleShape)); Small("Requested") }
    }
    Line()
    Fact("Held back by", move?.limitedBy?.let { if (it.isEmpty()) "Nothing" else it.joinToString(", ") { why -> why.titled } } ?: "—", move?.limitedBy?.isNotEmpty() == true)
    move?.source?.let { Fact("Last driven by", it.titled) }
}

/** A name, its value and a bar. For TalkBack one thing. */
@Composable
private fun Bar(title: String, value: String, part: Double, mark: Double?, spoken: String) =
    Column(Modifier.clearAndSetSemantics { contentDescription = title; stateDescription = spoken }, Arrangement.spacedBy(5.dp)) {
        FittingPair(
            first = { Text(title, style = MaterialTheme.typography.bodyMedium, color = Theme.sub) },
            second = { Text(value, style = MaterialTheme.typography.bodyMedium.monospacedDigit(), fontWeight = FontWeight.Medium) },
        )
        CentredBar(part, mark)
    }
/** A value from −1 to 1 growing from the middle, right for more, with a line for what was wanted. */
@Composable
fun CentredBar(value: Double, mark: Double?, modifier: Modifier = Modifier) {
    val calm = spring<Float>(stiffness = Spring.StiffnessMediumLow)
    val part by animateFloatAsState(value.toFloat().coerceIn(-1f, 1f), calm, label = "bar")
    val wish by animateFloatAsState((mark ?: 0.0).toFloat().coerceIn(-1f, 1f), calm, label = "mark")
    val c = Theme.colors
    Canvas(modifier.fillMaxWidth().height(14.dp)) {
        val half = size.width / 2; val thick = 8.dp.toPx(); val top = (size.height - thick) / 2; val round = CornerRadius(thick / 2)
        drawRoundRect(c.base, Offset(0f, top), Size(size.width, thick), round)
        drawRect(c.line, Offset(half - 0.5.dp.toPx(), 0f), Size(1.dp.toPx(), size.height))
        if (abs(part) > 0.001f) { val wide = max(abs(part) * half, 3.dp.toPx()); drawRoundRect(c.green, Offset(if (part < 0) half - wide else half, top), Size(wide, thick), round) }
        if (mark != null && (abs(mark) > 0.005 || abs(value) > 0.005)) { val wide = 3.dp.toPx(); drawRoundRect(c.ink, Offset((half + wish * half - wide / 2).coerceIn(0f, size.width - wide), 0f), Size(wide, size.height), CornerRadius(wide / 2)) }
    }
}

@Composable
fun JointRows(duck: Duck) {
    var loads by rememberSaveable { mutableStateOf(false) }
    var limb by rememberSaveable { mutableStateOf("Head") }
    val live = duck.live
    val limbs = live.limbs
    val hasLoads = live.velocities != null || live.currents != null
    Segments(limbs.map { it.name }, limb, { it }, Modifier.fillMaxWidth()) { limb = it }
    if (hasLoads) Segments(listOf(false, true), loads, { if (it) "Speed and current" else "Angles" }, Modifier.fillMaxWidth()) { loads = it }
    fun degrees(v: Double?) = if (v == null) "—" else number("%.1f°", v).replace("−0.0°", "0.0°")
    for (joint in limbs.firstOrNull { it.name == limb }?.joints ?: emptyList()) {
        if (loads && hasLoads) Fact(joint.name, load(joint)) else {
            val far = if (joint.id == 7) 180.0 else 90.0
            Bar(joint.name, degrees(joint.measured), (joint.measured ?: 0.0) / far, joint.target?.let { it / far }, "Measured ${degrees(joint.measured)}, target ${degrees(joint.target)}")
        }
    }
    Small(if (loads && hasLoads) "Current shows how hard a motor works." else "The bar is measured, the line is the target. Ends are ±180° for turning the head and ±90° elsewhere.")
}
private fun load(joint: LiveJoint): String = listOfNotNull(joint.velocity?.let { number("%.2f rad/s", it) }, joint.current?.let { "${near(it)} mA".replace("-", "−") }).joinToString("  ·  ")

internal fun nearbySummary(duck: Duck, flock: List<About>): String = duck.live.nearby.joinToString(", ") { "${it.name(flock, duck.id)} ${it.nearness}" }
@Composable
fun NearbyRows(duck: Duck, flock: List<About>) {
    for (heard in duck.live.nearby) Fact(heard.name(flock, duck.id) + if (heard.singing) ", singing" else "", heard.nearness.titled + (heard.rssi?.let { " · −${abs(near(it))} dBm" } ?: ""))
    Small("Heard over Bluetooth. Walls and bodies weaken it, so this is a guess.")
}
