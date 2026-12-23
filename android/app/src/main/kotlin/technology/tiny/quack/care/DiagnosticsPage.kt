package technology.tiny.quack.care

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlin.math.roundToInt
import technology.tiny.quack.app.Section
import technology.tiny.quack.app.SectionScope
import technology.tiny.quack.kit.CareFact
import technology.tiny.quack.kit.CareTopic
import technology.tiny.quack.kit.CareWords
import technology.tiny.quack.kit.JSON
import technology.tiny.quack.kit.Sense
import technology.tiny.quack.kit.json

/** What the sensors say now, for people who look closely. */
@Composable
fun DiagnosticsPage(care: Care) {
    var head by rememberSaveable { mutableStateOf(false) }
    Watching(care, "care diagnostics", Sense.diagnostics)
    Watching(care, "care head", if (head) Sense.imu else null)
    CarePage(care, CareTopic.diagnostics) {
        LiveValues(care)
        Head(care, head) { head = it }
        JobNote(care, CareTopic.diagnostics)
        VideoSending(care)
        Reading(care, "hello") { json -> Section("Connection") { facts(CareFact.all(json)) } }
    }
}

@Composable
private fun Head(care: Care, on: Boolean, change: (Boolean) -> Unit) {
    val imu by remember(care) { derivedStateOf { care.duck.live.imu } }
    Section(footer = "Opens a second connection to the robot. The values use the sensor's own tilted axes, and some boards have it switched off.") {
        switch("Read the head's motion sensor", on, change = change)
        if (on) {
            imu?.info?.let { facts(CareFact.all(it)) }
            imu?.seen?.let { facts(CareFact.all(it)) } ?: note(imu?.trouble ?: "Waiting for the head…")
        }
    }
}

private val groups = listOf(
    "imu" to "Balance sensor", "odom" to "Steps since it started", "frames" to "Where its sensors sit", "camera" to "Camera", "detectors" to "Recognition timing",
    "soccer" to "Ball", "laser" to "Laser dot", "follow" to "Following", "theremin" to "Theremin", "chorale" to "Choir",
)
@Composable
private fun LiveValues(care: Care) {
    val now by remember(care) { derivedStateOf { care.duck.live.diagnostics } }
    val d = now
    if (d == null) { Section { note(care.apart?.title ?: if (care.calm.live.online) "Waiting for the sensors…" else "Its sensors cannot be read while it is offline.") }; return }
    val hears = d["hearing"].fields != null
    Section("Now", footer = if (hears) "Voices can include the duck's own sounds." else "") {
        d["sample_time_ms"].double?.let { fact("Robot clock", CareWords.day(it / 1000)) }
        fact("Picture age", d["frame_age_ms"].double?.let { CareWords.number(it, "ms") })
        if (hears) { fact("Sharp sounds", CareWords.plain(d["hearing"]["noises"])); fact("Voices", CareWords.plain(d["hearing"]["voices"])) }
        for ((key, title) in groups) if (!d[key].fields.isNullOrEmpty()) live(title) { CareFact.all(d[key]) }
        d["impact_guard"].array?.let { live("Joint protection") { guarded(it, d["model"]["joint_names"]) } }
        if (d["skeleton"].array != null || d["model"]["trunk_height_m"].double != null) live("Measured pose") { pose(d) }
    }
}
/** The values change many times a second, so they are put into words only while they are seen. */
private fun SectionScope.live(title: String, facts: () -> List<CareFact>) = fold(title) { for (fact in facts()) FactRow(fact.label, fact.value) }

private fun guarded(states: List<JSON>, names: JSON): List<CareFact> = states.mapIndexed { i, state ->
    CareFact(CareWords.spoken(names[i].string ?: "Joint ${i + 1}"), listOf("Armed", "Braking", "Holding softly").getOrNull(state.int ?: -1) ?: "—")
}
private fun pose(d: JSON): List<CareFact> {
    val links = d["model"]["skeleton"].array.orEmpty()
    return CareFact.list(listOf(
        "Trunk height" to d["model"]["trunk_height_m"].double?.let { CareWords.number(it, "m") },
        "Depth field of view" to d["model"]["tof_fov_deg"].orNull?.let { "${CareWords.plain(it)}°" },
    )) + d["skeleton"].array.orEmpty().mapIndexed { i, p ->
        val link = links.getOrNull(i) ?: JSON.Null; val parent = link["parent"].int?.let(links::getOrNull)?.get("name")?.string
        CareFact((link["name"].string?.let(CareWords::spoken) ?: "Part ${i + 1}") + (parent?.let { " from ${CareWords.spoken(it).lowercase()}" } ?: ""), CareWords.plain(p))
    }
}

/** Sends camera frames to a computer the owner named on the dashboard. It goes on until somebody stops it. */
@Composable
private fun VideoSending(care: Care) {
    var jpeg by rememberSaveable { mutableStateOf(false) }
    var fps by rememberSaveable { mutableFloatStateOf(5f) }
    var longest by rememberSaveable { mutableFloatStateOf(640f) }
    var quality by rememberSaveable { mutableFloatStateOf(70f) }
    val sure = rememberSure()
    val able = !care.isBusy(CareTopic.diagnostics)
    Reading(care, "media.stream", every = 5) { json ->
        val receiver = care.links?.receiver.orEmpty()
        Section("Sending video") {
            if (json["streaming"].bool == true) {
                note("It sends its camera now", "dot.radiowaves.left.and.right", Tone.soon)
                more("Details", CareFact.all(json))
                action("Stop sending", "stop.fill", danger = true, enabled = able) {
                    care.run("Stopping", on = CareTopic.diagnostics) { care.ask("media.stream", json("action" to "stop")); care.look("media.stream"); "It sends no video" }
                }
            } else if (receiver.isEmpty()) note("No receiver is set up on the dashboard's computer.")
            else {
                fact("To", receiver)
                choice("Encoding", jpeg, listOf(false, true), { if (it) "JPEG" else "H.264" }, enabled = able) { jpeg = it }
                fold("Picture") {
                    Dial("${fps.roundToInt()} frames per second", fps, 1f..30f, 1) { fps = it }
                    Dial("Longest side ${longest.roundToInt()} px", longest, 64f..1920f, 64) { longest = it }
                    Dial("Quality ${quality.roundToInt()}", quality, 5f..100f, 5) { quality = it }
                }
                action("Send video…", "video.fill", enabled = able) {
                    sure.value = Sure(
                        "Send live video?", "$receiver gets what the duck sees until you stop it here, also when Quack is closed. The robot may also send its Hugging Face access token. Go on only if you trust this receiver.", "Send video", "video.fill",
                    ) {
                        care.run("Starting", on = CareTopic.diagnostics) {
                            care.ask("media.stream", json("action" to "start", "encoding" to if (jpeg) "jpeg" else "h264", "fps" to fps.roundToInt(), "quality" to quality.roundToInt(), "longest" to longest.roundToInt()))
                            care.look("media.stream")
                            "It sends its camera"
                        }
                    }
                }
            }
        }
    }
    SureSheet(sure)
}
@Composable
private fun Dial(text: String, value: Float, range: ClosedFloatingPointRange<Float>, step: Int, change: (Float) -> Unit) = Column {
    Text(text, style = MaterialTheme.typography.bodyLarge)
    val steps = ((range.endInclusive - range.start) / step).roundToInt()
    // The dots of so many steps would be a grey line. The value still snaps to them.
    Slider(value, { change(range.start + ((it - range.start) / step).roundToInt() * step) }, Modifier.semantics { contentDescription = text }, valueRange = range, steps = if (steps <= 20) steps - 1 else 0)
}
