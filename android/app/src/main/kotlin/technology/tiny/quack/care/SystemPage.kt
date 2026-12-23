package technology.tiny.quack.care

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.Section
import technology.tiny.quack.kit.CareSystem
import technology.tiny.quack.kit.CareTopic
import technology.tiny.quack.kit.CareWords
import technology.tiny.quack.kit.JSON
import technology.tiny.quack.kit.json
import technology.tiny.quack.look.Theme

private val rings = mapOf("none" to "With everyone else", "beta-tester" to "Early, as a beta tester", "alpha-tester" to "First, with Pollen's own robots")
private const val held = "It rests, or I hold it"
private val Care.restarts: String get() = "$name restarts for this, is away for a few minutes and may go limp."

/** The operating system. It comes in two copies, so a bad update never leaves the robot without one that starts. */
@Composable
fun SystemPage(care: Care) {
    val sure = rememberSure()
    val others = rememberSaveable { mutableStateOf(false) }
    CarePage(care, CareTopic.system) {
        JobNote(care, CareTopic.system)
        Reading(care, "os.status", every = 6) { json ->
            val os = CareSystem.read(json); val busy = care.isBusy(CareTopic.system) || os.isBusy
            Section("Version", footer = if (os.last.isEmpty()) "" else "Last update: ${os.last}") {
                fact("In use", (os.installed ?: "As it came") + if (os.copy.isEmpty()) "" else " · copy ${os.copy}")
                fact("Newest", os.newest?.let { "${it.version} · ${it.id}" } ?: "Not checked yet")
                if (os.isBusy) item { ProgressLine(CareWords.spoken(os.phase), os.progress.takeIf { it > 0 }, modifier = Modifier.padding(rowRoom)) }
                if (os.message.isNotEmpty()) note(os.message)
                val new = os.ready
                if (new != null && !os.isBusy) main("Update to ${new.version}" + if (new.bytes > 0) " · ${CareWords.size(new.bytes)}" else "", !busy) { sure.value = care.installing(new) }
                action("Check for updates", "arrow.clockwise", enabled = !busy) {
                    care.run("Checking", on = CareTopic.system) {
                        care.merge(care.ask("os.check"), json)
                        if (CareSystem.read(care.last("os.status") ?: json).ready == null) "The operating system is the newest" else ""
                    }
                }
            }
            os.other?.let { other ->
                Section(footer = "The system comes in two copies. An update goes into the one that is not in use.") {
                    fact("Other copy", (other.build ?: "As it came") + if (other.good) "" else " · did not start last time")
                    action("Use the other copy", "arrow.left.arrow.right", enabled = !busy) {
                        sure.value = Sure("Use the other copy?", care.restarts + if (other.good) "" else " That copy did not start last time.", "Switch and restart", "arrow.left.arrow.right", held) {
                            care.run("Switching", on = CareTopic.system) { care.ask("os.switch"); CareWords.away }
                        }
                    }
                }
            }
            if (os.auto != null || os.ring != null) Section("New versions") {
                fun set(change: JSON) = care.run("Saving", on = CareTopic.system) { care.merge(care.ask("os.set", change), json); "" }
                os.auto?.let { auto -> switch("Install by itself", auto, enabled = !busy) { set(json("auto_updates" to it)) } }
                os.ring?.let { ring ->
                    val all = rings.keys.toList() + if (ring in rings) emptyList() else listOf(ring)
                    choice("When it gets them", ring, all, { rings[it] ?: CareWords.spoken(it) }, enabled = !busy) { if (it != ring) set(json("ring" to it)) }
                }
            }
            if (os.others.isNotEmpty()) Section {
                fold("Other published builds", others) {
                    for (build in os.others) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                            Text(build.version, style = MaterialTheme.typography.bodyLarge)
                            Text("${build.id} · ${build.channel}", style = MaterialTheme.typography.bodyMedium, color = Theme.sub)
                        }
                        RowButton("Install", !busy) { sure.value = care.installing(build) }
                    }
                }
            }
        }
    }
    SureSheet(sure)
}

private fun Care.merge(new: JSON, old: JSON) = keep(old.with(new.fields.orEmpty()), "os.status")
private fun Care.installing(build: CareSystem.Build) = Sure(
    "Install ${build.version}?", "It downloads ${if (build.bytes > 0) CareWords.size(build.bytes) else "the build"} and then restarts by itself. $restarts Leave it switched on.", "Install",
    "cpu.fill", held, danger = false,
) {
    run("Starting the update", on = CareTopic.system) {
        val answer = ask("os.apply", json("build" to build.id))
        look("os.status")
        if (answer["started"].bool == true) CareWords.away else "The update goes on by itself. You can leave this page."
    }
}
/** The same answer with some fields changed. */
internal fun JSON.with(changes: Map<String, JSON>): JSON = JSON.Obj(fields.orEmpty() + changes)
