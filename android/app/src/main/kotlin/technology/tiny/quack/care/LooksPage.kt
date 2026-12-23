package technology.tiny.quack.care

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.Section
import technology.tiny.quack.app.SectionScope
import technology.tiny.quack.kit.CareTopic
import technology.tiny.quack.kit.CareWords
import technology.tiny.quack.kit.JSON
import technology.tiny.quack.kit.Shell
import technology.tiny.quack.kit.json
import technology.tiny.quack.look.PixelDuck

private val shells = listOf("cream", "graphite", "lavender", "sky")
private val patterns = listOf("none", "banana", "bolts", "flames", "quack", "stars", "wave")

/** The name and looks the robot keeps itself. Its name on this dashboard is on the Flock tab. */
@Composable
fun LooksPage(care: Care) {
    var name by rememberSaveable { mutableStateOf<String?>(null) }
    CarePage(care, CareTopic.looks) {
        Reading(care, "system.info") { info ->
            val old = info["name"].string ?: ""; val new = (name ?: old).trim()
            val shell = info["looks"]["colour"].string ?: "cream"; val pattern = info["looks"]["pattern"].string ?: "none"
            val busy = care.isBusy(CareTopic.looks)
            fun rename() {
                if (new.isEmpty() || new == old || busy) return
                care.run("Renaming", on = CareTopic.looks) {
                    care.ask("system.setName", json("name" to new))
                    care.keep(info.with(mapOf("name" to JSON.Text(new))), "system.info"); name = null
                    "The robot is called $new now"
                }
            }
            fun dress(key: String, value: String) = care.run("Saving", on = CareTopic.looks) {
                val looks = json("colour" to shell, "pattern" to pattern).with(mapOf(key to JSON.Text(value)))
                care.ask("system.setLooks", looks)
                care.keep(info.with(mapOf("looks" to looks)), "system.info")
                "The robot will remember its looks"
            }
            fun SectionScope.look(title: String, key: String, now: String, known: List<String>) =
                choice(title, now, if (now in known) known else listOf(now) + known, { if (it == "none") "No stickers" else CareWords.spoken(it) }, enabled = !busy) { if (it != now) dress(key, it) }

            Section("Name", footer = "The name the robot carries on Bluetooth and the network. It can differ from its name in Quack.") {
                item {
                    Field(
                        name ?: old, { name = it.take(64) }, "Name on the robot", Modifier.padding(rowRoom), single = true,
                        keys = KeyboardOptions(KeyboardCapitalization.Words, imeAction = ImeAction.Done), done = KeyboardActions { rename(); defaultKeyboardAction(ImeAction.Done) },
                    )
                }
                if (new.isNotEmpty() && new != old) action("Rename to $new", enabled = !busy) { rename() }
            }
            Section("Looks", footer = "Say here how its shell is painted, so that it knows. Nothing on the robot changes colour.") {
                item { Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) { PixelDuck(Modifier.size(96.dp), Shell.entries.firstOrNull { it.name == shell } ?: Shell.cream, animated = true) } }
                look("Shell", "colour", shell, shells)
                look("Stickers", "pattern", pattern, patterns)
            }
            JobNote(care, CareTopic.looks)
            Section("The robot") {
                fact("Serial number", info["serial"].string)
                fact("Running for", info["uptime_seconds"].double?.let(CareWords::span))
            }
        }
    }
}
