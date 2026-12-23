package technology.tiny.quack.care

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import technology.tiny.quack.app.Section
import technology.tiny.quack.kit.CareEdition
import technology.tiny.quack.kit.CareTopic
import technology.tiny.quack.kit.CareWords
import technology.tiny.quack.kit.JSON
import technology.tiny.quack.kit.json

/** Something with published versions: the official policies or a detector. */
@Composable
fun EditionSection(care: Care, topic: CareTopic, title: String, check: String, install: String, params: JSON = json(), warning: String, first: String? = null) {
    var chosen by rememberSaveable(check, title) { mutableStateOf<String?>(null) }
    val sure = rememberSure()
    Reading(care, check, params) { json ->
        val edition = CareEdition.read(json); val wanted = chosen ?: edition.suggested ?: ""; val busy = care.isBusy(topic)
        Section(title) {
            fact("Installed", edition.installed ?: "Nothing")
            fact("Newest", edition.newest ?: "Unknown")
            if (edition.unreachable.isNotEmpty()) warning(edition.unreachable)
            if (edition.versions.size > 1) choice("Version", wanted, edition.versions, { if (it == edition.installed) "$it · installed" else it }, enabled = !busy) { chosen = it }
            if (wanted.isNotEmpty() && wanted != edition.installed) action("Install $wanted", "arrow.down.circle.fill", enabled = !busy) {
                sure.value = Sure("Install $wanted?", warning, "Install", "arrow.down.circle.fill", first, danger = false) {
                    care.run("Installing $wanted", on = topic) {
                        val answer = care.ask(install, params.with(mapOf("version" to JSON.Text(wanted))))
                        care.look(check, params); chosen = null
                        if (answer["started"].bool == true) CareWords.away else "Installed $wanted"
                    }
                }
            }
        }
    }
    SureSheet(sure)
}

@Composable
fun RecognitionPage(care: Care) = CarePage(care, CareTopic.recognition) {
    Section { note("With these the camera recognises other ducks and people.") }
    JobNote(care, CareTopic.recognition)
    for ((id, title) in listOf("duck" to "Ducks", "person" to "People")) EditionSection(
        care, CareTopic.recognition, title, "detector.check", "detector.install", remember(id) { json("detector" to id) }, warning = "The camera link restarts, so the video stops for a moment.",
    )
}
