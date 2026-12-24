package technology.tiny.quack.drive

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.Screen
import technology.tiny.quack.flock.EnableSheet
import technology.tiny.quack.flock.enable
import technology.tiny.quack.kit.DriveNotice
import technology.tiny.quack.kit.DriveNotice.Way
import technology.tiny.quack.kit.listed

/**
 * Why the chosen ducks cannot move, and the one button that helps: switch motion on, take over, get up, end the game or
 * open Care. Otherwise it is empty.
 *
 * @param skipsMotion leaves out that motion is off, where another button on the screen switches it on
 */
@Composable
fun ControlsNotice(modifier: Modifier = Modifier, skipsMotion: Boolean = false) {
    val model = AppModel.shared
    val flock = LocalFlock.current
    val targets = flock.calm.targets
    var asking by remember { mutableStateOf<List<String>?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun run(job: suspend () -> String) {
        busy = true
        model.attempt { try { job() } finally { busy = false } }
    }
    fun help(notice: DriveNotice, way: Way) {
        val ids = notice.helps.map { it.id }
        when (way) {
            Way.enable, Way.takeBack, Way.takeOver -> if (notice.asksFirst) { model.drive?.release(); asking = ids } else model.enable(ids)
            Way.endGame -> run { flock.send("play", mapOf("on" to false), ids = ids) { it.live.online && it.live.games.isNotEmpty() } }
            Way.getUp, Way.start -> run { ids.map { flock.api.getUp(it, flock.peer) }.joinToString(". ") }
            Way.openCare -> { model.show(ids[0]); model.go(Screen.care) }
        }
    }
    Column(modifier.animateContentSize(), Arrangement.spacedBy(8.dp)) {
        if (targets.isEmpty()) DriveHint(if (flock.about.isEmpty()) "Waiting for the dashboard" else "Choose a duck first", "bird")
        for (notice in DriveNotice.all(targets)) if (!skipsMotion || notice.way != Way.enable) DriveHint(notice.reason, sign(notice.way), detail = detail(notice, targets.size)) {
            notice.way?.let { way -> Button({ help(notice, way) }, enabled = !busy) { Text(name(way), maxLines = 1) } }
        }
    }
    asking?.let { ids -> EnableSheet(ids) { asking = null } }
}
private fun detail(notice: DriveNotice, among: Int): String = listOf(if (among > 1) notice.ducks.map { it.name }.listed() else "", notice.detail).filter { it.isNotEmpty() }.joinToString(" · ")
private fun sign(way: Way?): String = when (way) {
    Way.enable -> "lock.fill"
    Way.takeBack, Way.takeOver -> "person.2.fill"
    Way.endGame -> "gamecontroller.fill"
    Way.getUp -> "figure.fall"
    Way.start -> "power"
    Way.openCare -> "stethoscope"
    null -> "exclamationmark.triangle.fill"
}
private fun name(way: Way): String = when (way) {
    Way.enable -> "Switch motion on"
    Way.takeBack -> "Take back"
    Way.takeOver -> "Take over"
    Way.endGame -> "End game"
    Way.getUp -> "Get up"
    Way.start -> "Start"
    Way.openCare -> "Open Care"
}
