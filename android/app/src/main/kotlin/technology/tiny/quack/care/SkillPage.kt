package technology.tiny.quack.care

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Section
import technology.tiny.quack.kit.CareSkill
import technology.tiny.quack.kit.CareTopic
import technology.tiny.quack.kit.CareWords
import technology.tiny.quack.kit.JSON
import technology.tiny.quack.kit.json

/** One value of a skill's settings. A command is three numbers. */
private enum class Setting(val key: String, val title: String, val least: Double = 0.001, val most: Double = 2.0, val three: Boolean = false) {
    duration("duration", "Duration, seconds", most = Double.MAX_VALUE), gain("gain_ratio", "Servo gain ratio"), scale("action_scale", "Action scale"),
    unwindSeconds("unwind_s", "Unwind time, seconds", least = 0.0, most = Double.MAX_VALUE), command("command", "Default command", three = true), unwind("unwind", "Unwind command", three = true);

    fun text(skill: CareSkill): String {
        val one = when (this) { duration -> skill.duration; gain -> skill.gain; scale -> skill.scale; unwindSeconds -> skill.unwindSeconds; else -> null }
        val several = when (this) { command -> skill.command; unwind -> skill.unwind; else -> listOfNotNull(one) }
        return several.joinToString(" ", transform = CareWords::typed)
    }
    /** What was typed, or null when it does not fit. */
    fun read(text: String): JSON? = if (three) CareWords.triple(text)?.let(JSON::of) else text.replace(",", ".").toDoubleOrNull()?.takeIf { it.isFinite() && it in least..most }?.let(JSON::of)
    val refusal: String get() = if (three) "$title needs three numbers with spaces between them." else "$title is not a number that fits."
}

/** How one skill runs. Empty fields stay as they are on the robot. */
@Composable
internal fun SkillPage(care: Care, skill: CareSkill) {
    val sure = rememberSure()
    var typed by retain { mutableStateOf(Setting.entries.associateWith { it.text(skill) }) }
    var seated by retain { mutableStateOf(skill.seated) }
    var chain by retain { mutableStateOf(skill.chain) }
    var command by retain { mutableStateOf("") }
    var trouble by retain { mutableStateOf<String?>(null) }
    val able = !care.isBusy(CareTopic.policies)
    val spoken = CareWords.spoken(skill.id)

    fun ask(title: String, button: String, doing: String, extra: String = "", danger: Boolean = false, work: suspend () -> String) {
        sure.value = Sure(title, "$extra The robot returns to its home pose.".trim(), button, "slider.horizontal.3", "I hold it, or the floor is clear", danger) {
            care.run(doing, on = CareTopic.policies) { try { work() } finally { care.refreshSkills() } }
        }
    }
    fun save() {
        val change = mutableMapOf<String, JSON>("name" to JSON.Text(skill.id), "entry_pose" to JSON.Text(if (seated) "seated" else "standing"))
        for (setting in Setting.entries) {
            val text = typed[setting].orEmpty().trim().ifEmpty { continue }
            change[setting.key] = setting.read(text) ?: run { trouble = setting.refusal; return }
        }
        chain?.let { change["chain"] = JSON.Bool(it) }
        trouble = null
        ask("Save these settings?", "Save", "Saving") { care.ask("robot.setSkill", JSON.Obj(change)); "Saved. Only a person can start it with these settings." }
    }
    fun once() {
        val three = CareWords.triple(command) ?: return AppModel.shared.say("Enter three numbers with spaces between them.", bad = true)
        sure.value = Sure("Run $spoken now?", "${care.name} does it once with $command, right where it stands.", "Run once", "figure.walk", "The floor is clear", danger = false) {
            AppModel.shared.send("move", mapOf("name" to skill.id, "command" to three), to = { it.id == care.id && it.free })
        }
    }

    CarePage(care, CareTopic.policies, spoken, pulls = false) {
        Section {
            fact("File", skill.file.ifEmpty { null })
            if (skill.error.isNotEmpty()) warning(skill.error)
        }
        JobNote(care, CareTopic.policies)
        Section("How it runs", footer = "Commands are three numbers with spaces between them. After a change only a person can start this skill, not an agent.") {
            item {
                Column(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp)) {
                    for (setting in Setting.entries) Field(
                        typed[setting].orEmpty(), { typed = typed + (setting to it) }, setting.title, hint = "As it is", single = true, enabled = able,
                        // A number pad has no space for the three numbers of a command.
                        keys = KeyboardOptions(keyboardType = if (setting.three) KeyboardType.Ascii else KeyboardType.Decimal, autoCorrectEnabled = false, imeAction = ImeAction.Next),
                    )
                }
            }
            choice("It begins", seated, listOf(false, true), { if (it) "Seated" else "Standing" }, enabled = able) { seated = it }
            choice("Asked again while it runs", chain, listOf(null, true, false), { when (it) { null -> "As it is"; true -> "Runs on"; false -> "Ignores it" } }, enabled = able) { chain = it }
            trouble?.let { warning(it) }
            action("Save settings", "checkmark", enabled = able, onClick = ::save)
        }
        if (skill.error.isEmpty()) Section("Run with a command", footer = "The robot checks the numbers. Start its joints first.") {
            item { Field(command, { command = it }, "Three numbers", Modifier.padding(rowRoom), single = true, enabled = able, keys = KeyboardOptions(keyboardType = KeyboardType.Ascii, autoCorrectEnabled = false, imeAction = ImeAction.Done)) }
            action("Run once", "play.fill", enabled = able && command.isNotBlank(), onClick = ::once)
        }
        if (skill.overridden) Section {
            action("Clear these changes", "arrow.uturn.left", danger = true, enabled = able) {
                ask("Clear the changes?", "Clear", "Restoring", "A skill of your own without a built-in version disappears.", danger = true) { care.ask("robot.removeSkill", json("name" to skill.id)); "$spoken is as it came" }
            }
        }
    }
    SureSheet(sure)
}
