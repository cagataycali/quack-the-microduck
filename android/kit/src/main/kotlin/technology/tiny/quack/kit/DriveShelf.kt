package technology.tiny.quack.kit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.UUID

/** Steps that run one after another, in the dashboard's own words. */
data class DriveCombo(val name: String = "", val steps: List<String> = emptyList(), val times: Int = 1, val id: String = UUID.randomUUID().toString()) : Writes {
    /** Every step in the order it runs. */
    val all: List<String> get() = List(maxOf(1, times)) { steps }.flatten().take(MOST)
    /** How often these steps fit. */
    val mostTimes: Int get() = (MOST / maxOf(1, steps.size)).coerceIn(1, 10)
    /** With one more step at the end, when there is room. */
    fun add(step: String): DriveCombo {
        val plain = step.trim()
        if (plain.isEmpty() || steps.size >= MOST) return this
        val more = copy(steps = steps + plain.take(60))
        return more.copy(times = minOf(times, more.mostTimes))
    }
    /** With one step at another place. `to` is where it is afterwards. */
    fun move(from: Int, to: Int): DriveCombo {
        if (from !in steps.indices || to !in steps.indices) return this
        return copy(steps = steps.toMutableList().apply { add(to, removeAt(from)) })
    }
    fun remove(at: Int): DriveCombo = copy(steps = steps.filterIndexed { i, _ -> i != at })
    override val json: JSON get() = json("id" to id, "name" to name, "steps" to steps, "times" to times)

    data class Basics(val title: String, val steps: List<String>)
    companion object : Reads<DriveCombo> {
        const val MOST = 60
        /** The basics every duck understands. Moves, expressions and sounds come from the duck itself. */
        val basics = listOf(
            Basics("Walk", listOf("walk forward 1", "walk back 1", "walk left 1", "walk right 1", "turn left", "turn right")),
            Basics("Look", listOf("look left", "look right", "look up", "look down", "look ahead")),
            Basics("Posture", listOf("sit", "stand", "wait 1")),
        )
        override fun read(json: JSON): DriveCombo? =
            DriveCombo(json["name"].string ?: return null, json["steps"].strings ?: return null, json["times"].int ?: 1, json["id"].string ?: UUID.randomUUID().toString())
    }
}

/** Something the person pinned to the Drive screen. */
data class DrivePin(
    val kind: Kind,
    /** The name on the dashboard, or a combo's own name. */
    val name: String,
    val steps: List<String> = emptyList(),
) : Writes {
    enum class Kind { face, move, sound, combo }
    val id: String get() = "$kind $name"
    override val json: JSON get() = json("kind" to kind, "name" to name, "steps" to steps)
    companion object : Reads<DrivePin> {
        override fun read(json: JSON): DrivePin? = DrivePin(json["kind"].one<Kind>() ?: return null, json["name"].string ?: return null, json["steps"].strings ?: emptyList())
    }
}

/** The person's pins and combos, kept on this phone. */
class DriveShelf(private val store: Defaults = Vault.defaults) {
    /** Null until the person changes them: then the screen offers some of what the duck can do. */
    var pins by mutableStateOf(store.json(PINS).list(DrivePin)); private set
    var combos by mutableStateOf(store.json(COMBOS).list(DriveCombo) ?: emptyList()); private set

    private fun keep(all: List<DrivePin>) { pins = all; store[PINS] = JSON.of(all).line }
    private fun put(all: List<DriveCombo>) { combos = all; store[COMBOS] = JSON.of(all).line }

    fun isPinned(pin: DrivePin, among: List<DrivePin>): Boolean = (pins ?: among).any { it.id == pin.id }
    /** `among` is what the row offers now, so that the first change starts from it. */
    fun toggle(pin: DrivePin, among: List<DrivePin>) {
        val all = pins ?: among
        keep(if (all.any { it.id == pin.id }) all.filter { it.id != pin.id } else all + pin)
    }
    /** The same pins in another order. One that this duck does not know is not among `shown` and keeps its place. */
    fun arrange(shown: List<DrivePin>) {
        val ids = shown.map { it.id }.toSet()
        val next = shown.iterator()
        keep((pins ?: shown).map { if (it.id in ids && next.hasNext()) next.next() else it })
    }
    /** Saves under its name; the same name again replaces it. */
    fun save(combo: DriveCombo) = put(combos.filter { it.id != combo.id && !it.name.equals(combo.name, ignoreCase = true) } + combo)
    fun remove(combo: DriveCombo) {
        put(combos.filter { it.id != combo.id })
        val all = pins ?: return
        val left = all.filter { it.kind != DrivePin.Kind.combo || it.name != combo.name }
        if (left.size != all.size) keep(left)
    }

    companion object {
        private const val PINS = "drivePins"
        private const val COMBOS = "driveCombos"
        /** A few things to start with, one kind after the other, from what the duck itself offers. */
        fun usual(faces: List<String>, moves: List<String>, sounds: List<String>): List<DrivePin> =
            faces.take(3).map { DrivePin(DrivePin.Kind.face, it) } + sounds.take(2).map { DrivePin(DrivePin.Kind.sound, it) } + moves.take(2).map { DrivePin(DrivePin.Kind.move, it) }
    }
}
