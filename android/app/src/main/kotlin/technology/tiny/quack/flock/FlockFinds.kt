package technology.tiny.quack.flock

import java.text.DecimalFormat
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Screen
import technology.tiny.quack.kit.Finder
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.Shell
import technology.tiny.quack.kit.listed
import technology.tiny.quack.kit.titled

/** One thing the search can find, and what happens when it is chosen. */
class Found(
    val kind: Kind, val title: String, val sign: String, val detail: String = "", val keywords: String = "", val shell: Shell? = null,
    /** Asks before it runs, because it makes a duck do something. */
    val question: String? = null,
    val run: () -> Unit,
) {
    enum class Kind(val title: String) { ducks("Ducks"), places("Places"), play("Play"), screens("Open"), controls("Controls") }
    val id: String get() = kind.title + title + detail
}

/** Everything the app can do, and every duck, move, sound, expression and place. */
class FlockFinds(private val model: AppModel, private val flock: Flock, private val edit: (String) -> Unit, private val add: () -> Unit) {
    /** The groups for these words, the one with the best match first. Without words: the ducks and the screens. */
    fun of(query: String): List<Pair<Found.Kind, List<Found>>> {
        if (query.isBlank()) return listOf(Found.Kind.ducks to ducks(), Found.Kind.screens to screens())
        val all = ducks() + places() + plays() + screens() + controls()
        return Found.Kind.entries.mapNotNull { kind ->
            val fits = all.filter { it.kind == kind }.mapNotNull { row -> Finder.score(query, row.title, listOf(kind.title, row.detail, row.keywords).joinToString(" "))?.let { it to row } }
            if (fits.isEmpty()) null else fits.minOf { it.first } to (kind to fits.sortedWith(compareBy({ it.first }, { it.second.title })).map { it.second })
        }.sortedBy { it.first }.map { it.second } // Equal ones keep their order.
    }

    private fun ducks(): List<Found> {
        val facts = flock.facts
        return listOfNotNull(
            if (facts.size > 1) Found(Found.Kind.ducks, "All ducks", "square.grid.2x2.fill", keywords = "flock everyone") { model.show(null); model.go(Screen.duck) } else null,
        ) + facts.map { duck ->
            Found(Found.Kind.ducks, duck.name, "bird", duck.status, if (duck.isReal) "real robot" else "simulated twin", duck.color) { model.go(Screen.duck, duck.id) }
        } + flock.about.map { duck ->
            Found(Found.Kind.ducks, "${duck.name} settings", "slider.horizontal.3", keywords = "rename colour color address network remove") { edit(duck.id) }
        } + Found(Found.Kind.ducks, "Add a duck", "plus", keywords = "pair connect new simulated real setup code", run = add)
    }
    private fun places(): List<Found> {
        val duck = flock.focus ?: return emptyList()
        return duck.live.map?.places.orEmpty().map { Found(Found.Kind.places, it.name, "mappin", "On ${duck.name}'s map", "place room go") { model.go(Screen.map) } }
    }
    private fun plays(): List<Found> {
        val targets = flock.calm.targets
        if (targets.isEmpty()) return emptyList()
        val names = targets.map { it.name }.listed()
        return targets.flatMap { it.about.moves }.distinctBy { it.name }.map { move ->
            Found(
                Found.Kind.play, move.label, "figure.dance", "Move · ${DecimalFormat("0.#").format(move.seconds)} s", move.about,
                question = "$names will do this now." + if (move.trusted) "" else " It fell over in its rehearsal.",
            ) { model.send("move", mapOf("name" to move.name)) { duck -> duck.ready && duck.about.moves.any { it.name == move.name } } }
        } + targets.flatMap { it.about.expressions }.distinct().map { name ->
            Found(
                Found.Kind.play, name.titled, "face.smiling", "Expression", "face emotion",
                question = "$names will play this expression now." + if (model.settings?.withPosture?.contains(name) == true) " It ends sitting down." else "",
            ) { model.send("express", mapOf("name" to name)) { it.free && name in it.about.expressions } }
        } + model.settings?.sounds.orEmpty().map { name ->
            Found(Found.Kind.play, name.titled, "speaker.wave.2.fill", "Sound", "noise audio", question = "$names will make this sound now.") { model.send("sound", mapOf("name" to name)) }
        }
    }
    private fun screens(): List<Found> {
        fun to(screen: Screen, title: String, sign: String, detail: String, words: String = "") = Found(Found.Kind.screens, title, sign, detail, words) { model.go(screen) }
        return listOf(
            to(Screen.care, "Care", "heart.fill", "Health, Wi-Fi, photos, updates", "bluetooth firmware network tags volume battery temperature motors robot settings reboot"),
            to(Screen.moves, "Find moves", "figure.dance", "Search, simulate and teach moves", "library policies videos hugging face gallery learn"),
            to(Screen.runs, "Runs", "record.circle", "What your ducks did, for training data", "dataset history replay review export recordings"),
            to(Screen.friends, "Friends", "person.2.fill", "Invite someone to your ducks", "guest share link visit"),
            to(Screen.agents, "Agents", "brain", "Voice, Thinker, Telegram and memory", "notes microphone telegram thinker remember"),
            to(Screen.call, "Voice call", "phone.fill", "Talk with the agent", "speak microphone"),
            to(Screen.live, "Live session", "eye.fill", "The Thinker watches and answers", "camera thinker"),
            to(Screen.talk, "Chat", "bubble.left.fill", "One conversation with every channel", "ask message talk"),
            to(Screen.map, "Map", "map.fill", "Places, routes and what it saw", "wander explore go rooms depth"),
            to(Screen.telemetry, "Telemetry", "waveform.path.ecg", "Signals and measurements", "battery temperature speed joints recording sensors nearby"),
            to(Screen.pair, "Scan a dashboard's code", "qrcode.viewfinder", "Pair this phone again or with another dashboard", "qr pair pairing phone connect camera"),
            to(Screen.shortcuts, "Assistant and shortcuts", "mic.fill", "What you can say, widgets and Quick Settings", "google gemini assistant shortcuts voice say widget quick settings tile lock screen"),
            to(Screen.settings, "Settings", "gearshape.fill", "Dashboard, agent model and this app", "model provider key openai anthropic gemini reasoning effort personality appearance dark light haptics sounds demo licences about address phone forget"),
        )
    }
    private fun controls(): List<Found> = listOf(
        Triple("Walk and turn", "gamecontroller.fill", "movement pad drive speed joystick gamepad keyboard"), Triple("Head", "arrow.up.and.down.and.arrow.left.and.right", "look yaw pitch tilt neck"),
        Triple("Body", "figure.stand", "beak height lean posture sit stand"), Triple("Expressions", "face.smiling", "faces emotions"), Triple("Combo", "list.number", "sequence steps"),
        Triple("Games", "soccerball", "play ball laser theremin solo follow"), Triple("Sounds", "speaker.wave.2.fill", "audio volume mute"), Triple("Light", "lightbulb.fill", "brightness led colour color flashlight"),
    ).map { (title, sign, words) -> Found(Found.Kind.controls, title, sign, "In Drive", words) { model.go(Screen.drive) } }
}
