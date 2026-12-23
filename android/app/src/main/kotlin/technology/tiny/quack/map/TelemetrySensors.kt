package technology.tiny.quack.map

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.JSON
import technology.tiny.quack.kit.Lean
import technology.tiny.quack.kit.MapLength
import technology.tiny.quack.kit.Sense
import technology.tiny.quack.kit.lean
import technology.tiny.quack.kit.near
import technology.tiny.quack.kit.rounded
import technology.tiny.quack.kit.titled
import technology.tiny.quack.look.Theme

/** Asks the dashboard for a sensor while this is shown. */
@Composable
private fun Watch(place: String, sense: Sense?) {
    val flock = LocalFlock.current
    DisposableEffect(flock, sense) { flock.watch(place, sense); onDispose { flock.watch(place, null) } }
}
@Composable
private fun Facts(values: Map<String, JSON>?, before: String = "") {
    for ((key, value) in values.orEmpty().toSortedMap()) Fact(if (before.isEmpty()) Diagnostic.name(key) else before + Diagnostic.name(key).lowercase(), Diagnostic.words(value))
}

internal fun balanceSummary(duck: Duck): String {
    val lean = duck.live.safety?.lean ?: return "Not reported"
    return if (max(abs(lean.side), abs(lean.front)) < 3) "Upright" else words(lean)
}
private fun words(lean: Lean): String = listOfNotNull(
    if (abs(lean.front) >= 1) "${near(abs(lean.front))}° ${if (lean.front > 0) "forward" else "back"}" else null,
    if (abs(lean.side) >= 1) "${near(abs(lean.side))}° to the ${if (lean.side > 0) "right" else "left"}" else null,
).joinToString(", ")

/** Which way the body leans, as a ball in a dish. */
@Composable
fun BalanceRows(duck: Duck) {
    var head by rememberSaveable { mutableStateOf(false) }
    val lean = duck.live.safety?.lean
    val c = Theme.colors
    Watch("telemetry balance", if (duck.isReal) Sense.diagnostics else null)
    Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(108.dp).clearAndSetSemantics {}) {
            val r = size.width / 2; val line = 1.dp.toPx()
            drawCircle(c.base, r)
            for (part in 1..2) drawCircle(c.line, r * part / 3, style = Stroke(line))
            drawLine(c.line, Offset(0f, r), Offset(size.width, r), line); drawLine(c.line, Offset(r, 0f), Offset(r, size.height), line)
            if (lean == null) return@Canvas
            // The rim is 45°: past that the duck has fallen anyway.
            val far = min(1.0, hypot(lean.side, lean.front) / 45); val way = atan2(-lean.front, lean.side); val room = r - 9.dp.toPx()
            val ball = Offset(r + (cos(way) * far * room).toFloat(), r + (sin(way) * far * room).toFloat())
            drawCircle(c.paper, 9.dp.toPx(), ball); drawCircle(if (far > 0.67) c.amber else c.green, 7.dp.toPx(), ball)
        }
        Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
            Text(balanceSummary(duck), style = MaterialTheme.typography.titleLarge)
            Small("Up is forward. The rings are 15° and 30°.")
        }
    }
    Facts(duck.live.diagnostics?.get("imu")?.fields)
    if (!duck.isReal) return
    Line()
    Row(Modifier.fillMaxWidth().toggleable(head, role = Role.Switch) { head = it }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Text("Read the head’s motion sensor", style = MaterialTheme.typography.bodyMedium)
            Small("Opens a second session with the robot. Some boards have it switched off.")
        }
        Switch(head, null)
    }
    if (!head) return
    Watch("telemetry head", Sense.imu)
    val seen = duck.live.imu?.seen?.fields
    if (seen != null) Facts(seen) else Text(duck.live.imu?.trouble ?: "Waiting for the head sensor", style = MaterialTheme.typography.bodyMedium, color = Theme.sub)
}

private val faces = mapOf("BTN_SOUTH" to "A", "BTN_EAST" to "B", "BTN_NORTH" to "X", "BTN_WEST" to "Y", "BTN_TL" to "LB", "BTN_TR" to "RB", "BTN_SELECT" to "Select", "BTN_START" to "Start", "BTN_MODE" to "Home")
/** The gamepad that is paired with the robot itself, live. */
@Composable
fun PadRows(duck: Duck) {
    Watch("telemetry pad", Sense.pad)
    fun called(key: String) = faces[key] ?: key.replace("BTN_", "").titled
    val pad = duck.live.pad; val seen = pad?.seen
    if (pad?.trouble != null) Trouble(pad.trouble!!)
    else if (seen != null) {
        val held = seen["held"].array.orEmpty().mapNotNull { it.string }
        val axes = seen["axes"].fields.orEmpty().toSortedMap()
        seen["name"].string?.takeIf { it.isNotEmpty() }?.let { Fact("Gamepad", it) }
        Fact("Pressed", if (held.isEmpty()) "Nothing" else held.joinToString(" + ", transform = ::called))
        seen["last"].string?.takeIf { it.isNotEmpty() }?.let { Fact("Last button", called(it)) }
        if (axes.isNotEmpty()) Fact("Sticks and triggers", axes.entries.joinToString("  ") { "${it.key.replace("ABS_", "")} ${Diagnostic.words(it.value)}" })
        seen["dropped"].int?.takeIf { it > 0 }?.let { Fact("Lost reports", "$it", warn = true) }
    } else Text("Press a button on the gamepad to see it here.", style = MaterialTheme.typography.bodyMedium, color = Theme.sub)
    Facts(pad?.imu?.seen?.fields, "Motion: ")
}

object Diagnostic {
    val groups = listOf(
        "hearing" to "Hearing", "odom" to "Steps counted", "frames" to "Where the sensors point", "camera" to "Camera", "detectors" to "Recognition",
        "soccer" to "Ball", "laser" to "Laser dot", "follow" to "Following", "theremin" to "Theremin", "chorale" to "Choir",
    )
    val guards = listOf("Armed", "Braking", "Holding softly")
    fun name(key: String): String = when (key) { "gyro" -> "Turning"; "accel" -> "Acceleration"; "quat" -> "Attitude"; "t_ns" -> "Clock"; else -> key.titled }
    fun words(v: JSON): String = when (v) {
        is JSON.Number -> (if (v.value == v.value.rounded() && abs(v.value) < 1e15) v.value.toLong().toString() else String.format(Locale.ROOT, "%.3f", v.value)).replace("-", "−")
        is JSON.Arr -> v.items.joinToString("  ", transform = ::words)
        is JSON.Obj -> v.entries.toSortedMap().entries.joinToString("\n") { "${name(it.key)} ${words(it.value)}" }
        else -> v.text
    }
}
@Composable
fun DiagnosticRows(duck: Duck) {
    Watch("telemetry diagnostics", Sense.diagnostics)
    val data = duck.live.diagnostics
    if (data == null) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.5.dp)
            Text("Asking the robot", style = MaterialTheme.typography.bodyMedium, color = Theme.sub)
        }
        return
    }
    data["frame_age_ms"].int?.let { Fact("Newest camera picture", "$it ms old") }
    data["model"]["trunk_height_m"].double?.let { Fact("Body height", MapLength.words(it)) }
    for ((key, title) in Diagnostic.groups) { val values = data[key].fields; if (!values.isNullOrEmpty()) FoldingPart(title) { Facts(values) } }
    data["impact_guard"].array?.let { guards ->
        val names = data["model"]["joint_names"].array.orEmpty()
        FoldingPart("Protection against knocks") {
            guards.forEachIndexed { i, guard ->
                val state = guard.int
                Fact(names.getOrNull(i)?.let { it.string.orEmpty().titled } ?: "Joint ${i + 1}", state?.let { Diagnostic.guards.getOrNull(it) ?: "$it" } ?: "—", (state ?: 0) > 0)
            }
        }
    }
    Small("The full report with service logs is under Care.")
}
