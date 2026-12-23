package technology.tiny.quack.kit

/** `/api/ducks`: the ducks as the owner set them up. */
data class DuckBook(
    /** The dashboard's computer can set a new duck up over Bluetooth, so its address may stay empty. */
    val bluetooth: Boolean,
    val ducks: List<DuckRecord>,
) {
    companion object : Reads<DuckBook> {
        override fun read(json: JSON): DuckBook? = DuckBook(json["bluetooth"].bool ?: false, json["ducks"].list(DuckRecord) ?: return null)
    }
}

suspend fun API.duckBook(): DuckBook = get("/api/ducks", DuckBook)
/** Returns the new duck's id. The answer also holds a list, but the server made that before it added the duck. */
suspend fun API.addDuck(form: DuckForm): String = call("POST", "/api/ducks", JSON, form, timeout = 20.0)["id"].string ?: throw QuackError.Unreadable

/** The code on a robot's card: `md1:<robot id>:<64 hex digits>`. Its QR code may carry more in front of it. */
object SetupCode {
    private val code = Regex("md1:[A-Za-z0-9_\\-]{1,128}:[a-fA-F0-9]{64}(?![a-fA-F0-9])")
    fun find(text: String): String? = code.find(text)?.value
}

private val address = Regex("[a-zA-Z0-9][a-zA-Z0-9.\\-]{0,252}")
/** Why it cannot be saved yet, in the dashboard's words. `id` is the duck being changed. */
fun DuckForm.problem(book: DuckBook, id: String? = null): String? {
    val plain = name.split(" ").filter { it.isNotEmpty() }.joinToString(" ")
    if (plain.isEmpty()) return "Give the duck a name"
    if ("," in plain) return "Use letters and numbers in the name"
    if (book.ducks.any { it.id != id && Finder.plain(it.name) == Finder.plain(plain) }) return "Another duck is already called $plain"
    val old = book.ducks.firstOrNull { it.id == id }
    if (mode == Mode.sim || old?.locked == true) return null
    val place = host.trim()
    if (!(book.bluetooth && place.isEmpty()) && (!address.matches(place) || ".." in place)) return "Enter the duck's name or IP address on your network, such as duck-2.local"
    if (SetupCode.find(setup) == null && (setup.isNotBlank() || old?.hasSetup != true)) return "Paste the whole setup code. It starts with md1: and is on the duck's card."
    return null
}
/** A simulated duck that can join right away: a name nobody has and the first free colour. */
fun DuckForm.Companion.suggested(beside: List<DuckRecord>): DuckForm {
    val taken = beside.map { it.name.lowercase() }.toSet()
    val worn = beside.map { it.color }.toSet()
    val names = sequenceOf("Pip", "Sunny", "Waddles", "Olive", "Biscuit", "Pebble", "Maple", "Juno") + generateSequence(2) { it + 1 }.map { "Duck $it" }
    return DuckForm(names.first { it.lowercase() !in taken }, Shell.entries.firstOrNull { it !in worn } ?: Shell.cream)
}

/** Means exactly these ducks from now on: one is shown alone, several are the flock with the others left out. */
fun Flock.mean(ids: Set<String>) {
    if (ids.size == 1) return show(ids.first())
    if (open != null) show(null)
    for (duck in about) if ((duck.id in left) == (duck.id in ids)) toggle(duck.id)
}

/** The robot's software and the dashboard speak different versions of the protocol. */
val Duck.versionsDiffer: Boolean get() = live.online && about.clientVersion != null && about.version["api_version"].int != about.clientVersion
/** It is held by this phone, or kept on for it: Release lets go. */
val Duck.canRelease: Boolean get() = live.control.holding
