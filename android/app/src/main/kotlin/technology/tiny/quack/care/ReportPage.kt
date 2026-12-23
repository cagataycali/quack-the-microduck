package technology.tiny.quack.care

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Section
import technology.tiny.quack.kit.CareTopic
import technology.tiny.quack.kit.supportReport

@Composable
fun ReportPage(care: Care) {
    val context = LocalContext.current.applicationContext
    val busy = care.isBusy(CareTopic.report)
    val file = remember(care.id, busy) { context.report(care.id).takeIf { it.exists() } }
    CarePage(care, CareTopic.report, pulls = false) {
        Section {
            note("Collects how the robot is, its versions and the logs of its programs into one file.", "doc.text.fill", Tone.good)
            note("Account names, network names, addresses and diary texts are left out.", "eye.slash.fill", Tone.good)
            note("Logs can still hold something private. Look at the file before you send it.", "hand.raised.fill", Tone.good)
        }
        Section(footer = "This takes a moment: the robot is asked for every log.") {
            fun collect() {
                val id = care.id; val api = care.desk.flock.api
                care.run("Collecting the report", on = CareTopic.report) {
                    val data = api.supportReport(id)
                    withContext(Dispatchers.IO) { context.report(id).run { parentFile?.mkdirs(); writeBytes(data) } }
                    "The report is ready to share"
                }
            }
            if (file != null) {
                main("Share the report", !busy) { AppModel.shared.attempt(quiet = true) { context.shareFile(withContext(Dispatchers.IO) { file.readBytes() }, file.name, "application/json"); "" } }
                action("Collect again", "arrow.clockwise", enabled = !busy) { collect() }
            } else main("Collect a report", !busy) { collect() }
        }
        JobNote(care, CareTopic.report)
    }
}
/** Lies where Android may clear it away. It is a copy: the robot can always make another. */
private fun Context.report(duck: String) = File(cacheDir, "care/${fileName("$duck-report", ".json")}")
