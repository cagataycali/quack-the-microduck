package technology.tiny.quack.care

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.LocalPath
import technology.tiny.quack.app.Section
import technology.tiny.quack.app.SectionScope
import technology.tiny.quack.kit.CarePolicies
import technology.tiny.quack.kit.CareSkill
import technology.tiny.quack.kit.CareTopic
import technology.tiny.quack.kit.CareWords
import technology.tiny.quack.kit.JSON
import technology.tiny.quack.kit.json
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

/** The trained networks in each slot, the skills built from them, and what stands on its feet. */
@Composable
fun PoliciesPage(care: Care) {
    val path = LocalPath.current
    val sure = rememberSure()
    val busy = care.isBusy(CareTopic.policies)
    fun change(doing: String, title: String, call: String, params: JSON, done: String, danger: Boolean = false) {
        sure.value = Sure(
            title, (if (danger) "Every slot gets the network it came with. " else "") + "${care.name} moves to its home pose and then stands up again.", if (danger) "Restore" else "Go on",
            "brain", "There is room around it", danger,
        ) { care.run(doing, on = CareTopic.policies) { care.ask(call, params); care.look("robot.policies"); done } }
    }
    CarePage(care, CareTopic.policies) {
        Section { note("These trained networks are how ${care.name} walks, stands and kicks. Moves that run once are under Moves.") }
        JobNote(care, CareTopic.policies)
        Reading(care, "robot.policies") { json ->
            val policies = CarePolicies.read(json)
            Section("In use") {
                for (s in policies.slots) network(s.name, if (s.isOn) held(s.file, s.overridden) else "Switched off", s.error) { path.push("slot ${s.id}") { SlotPage(care, s) } }
                if (policies.slots.isEmpty()) note("None are listed.")
            }
            Section("Feet or skates", footer = care.near) {
                fact("Now", if (policies.roller) "Roller skates" else "Feet")
                action(if (policies.roller) "Switch to feet" else "Switch to roller skates", if (policies.roller) "shoeprints.fill" else "figure.skating", enabled = care.isNear && !busy) { sure.value = care.feet(policies.roller) }
            }
        }
        EditionSection(care, CareTopic.policies, "Pollen's official set", "policy.check", "policy.install", warning = "${care.name} moves to its home pose and then stands up again.", first = "There is room around it")
        Reading(care, "robot.skills") { json ->
            val own = json["built_in"].array.orEmpty().mapNotNull { it.string }; val skills = CareSkill.list(json)
            Section("Skills", footer = if (own.isEmpty()) "" else "Built in: ${own.joinToString(transform = CareWords::spoken)}") {
                for (s in skills) network(CareWords.spoken(s.id), if (s.error.isEmpty()) held(s.file, s.overridden) else "", s.error) { path.push("skill ${s.id}") { SkillPage(care, s) } }
                if (skills.isEmpty()) note("None are set up.")
            }
        }
        Section("More") {
            action("Search the robot's own catalogue", "magnifyingglass") { path.push("catalogue") { CataloguePage(care) } }
            action("Read all policies again", "arrow.clockwise", enabled = !busy) { change("Reading them again", "Read every policy again?", "robot.reloadPolicies", json(), "Every policy was read again") }
            action("Restore all slots", "arrow.uturn.left", danger = true, enabled = !busy) { change("Restoring", "Restore every slot?", "robot.loadPolicy", json("reset_all" to true), "Every slot is as it came", danger = true) }
        }
    }
    SureSheet(sure)
}

private fun held(file: String, changed: Boolean) = listOf(file, if (changed) "changed" else "").filter { it.isNotEmpty() }.joinToString(" · ")
/** What a slot or skill holds, and what is wrong with it. */
private fun SectionScope.network(name: String, file: String, error: String, open: () -> Unit) = item(open) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge)
            if (file.isNotEmpty()) Text(file, style = MaterialTheme.typography.bodyMedium, color = Theme.sub, maxLines = 2)
            if (error.isNotEmpty()) SmallWarning(error)
        }
        Icon(symbol("chevron.right"), null, Modifier.padding(start = 12.dp), tint = Theme.sub)
    }
}

private fun Care.feet(roller: Boolean) = Sure(
    if (roller) "Back to its feet?" else "On roller skates?", "$name moves to its home pose and then stands up again, with the networks for ${if (roller) "feet" else "skates"}.", "Switch",
    if (roller) "shoeprints.fill" else "figure.skating", if (roller) "The skates are off" else "The skates are on", danger = false,
) {
    run("Changing", on = CareTopic.policies) {
        ask("robot.setMode", json("mode" to if (roller) "walk" else "roller"))
        look("robot.policies")
        if (roller) "It walks on its feet" else "It skates"
    }
}
