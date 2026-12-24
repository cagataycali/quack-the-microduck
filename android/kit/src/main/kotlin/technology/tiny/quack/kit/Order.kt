package technology.tiny.quack.kit

/**
 * One command from outside the app's screens: from a widget, a tile, a shortcut, a notification or another app. It holds
 * all it needs, so it can be kept in a shortcut and carried out when the app was not running.
 *
 *     Order(Order.Kind.walk, what = "forward", amount = 1.0).run()       "Pip walked forward."
 */
data class Order(
    val kind: Kind,
    /** An id or a name. Without one it is the duck last shown in the app, but Stop is for every duck then. */
    val duck: String? = null,
    /** The direction, place, action, steps, words, game or screen. */
    val what: String = "",
    /** Metres of a walk, degrees of a turn or a look, percent of the light. */
    val amount: Double? = null,
    val seconds: Double? = null,
    /** On or off. Null turns the Thinker over. */
    val on: Boolean? = null,
) : Writes {
    enum class Kind {
        stop, make, walk, turn, look, seat, send, light, combo, tell, see, check, thinker, endGame, wake,
        /** These need the app's window: a game ends when the app leaves, and a call needs the microphone. */
        play, talk, open;
        val opens: Boolean get() = this == play || this == talk || this == open
    }
    override val json: JSON get() = sparse("kind" to kind, "duck" to duck, "what" to what.ifEmpty { null }, "amount" to amount, "seconds" to seconds, "on" to on)

    /** May run while the phone is locked: Stop, and what moves nothing but the head and shows nobody's home. */
    val isFree: Boolean
        get() = when (kind) {
            Kind.stop, Kind.look, Kind.light, Kind.check, Kind.endGame -> true
            Kind.make -> ActionEntity(what).isCalm
            else -> false
        }
    /** The whole duck may move, now or later. Another app needs an extra permission for that when the duck is real. */
    val stirs: Boolean
        get() = when (kind) {
            Kind.stop, Kind.look, Kind.light, Kind.check, Kind.endGame, Kind.see, Kind.talk, Kind.open -> false
            Kind.make -> !ActionEntity(what).isCalm
            Kind.thinker -> on != false
            else -> true
        }
    /** Seconds it may take. A trip or a long combination needs its time; the rest is over soon. */
    val patience: Double get() = if (kind == Kind.send || kind == Kind.combo) 300.0 else 24.0

    /** The one duck it is for. Null when this phone does not know it, and for a Stop that names none: that one is for all. */
    fun meant(catalog: Catalog = Catalog.saved()): Catalog.Entry? {
        if (!duck.isNullOrEmpty()) return catalog.ducks.firstOrNull { it.id == duck || it.name.equals(duck, ignoreCase = true) }
        if (kind == Kind.stop) return null
        val action = ActionEntity(what)
        return when {
            kind == Kind.make && action.kind == ActionEntity.Kind.move -> catalog.duck(null) { can -> can.moves.any { it.name == action.step } }
            kind == Kind.make && action.kind == ActionEntity.Kind.express -> catalog.duck(null) { action.step in it.expressions }
            kind == Kind.send -> catalog.duck(null) { can -> can.places.any { it.name.equals(what, ignoreCase = true) } }
            else -> catalog.duck(null)
        }
    }
    /** What a person has to agree to first, from what this phone knows. [run] looks at the live duck too. */
    fun question(catalog: Catalog = Catalog.saved()): Steps.Question? {
        val entry = meant(catalog)
        val name = entry?.name ?: "The duck"
        // One this phone does not know may be a real one.
        val real = entry?.isReal != false
        val action = ActionEntity(what)
        return when (kind) {
            // A place that nobody knows is no trip. `run` says so.
            Kind.send -> if (real && spot(entry) != null) Steps.Question(floor, "$name will walk to $what by itself.") else null
            Kind.play -> if (real && game?.walks == true) Steps.Question(floor, "$name will walk without you until you end the game or leave Quack.") else null
            Kind.wake -> if (!real) null
                else if (on != false) Steps.Question("Start $name?", "It stands up and every joint moves. Clear the floor around it and keep your hands away.")
                else Steps.Question("Let $name rest?", "It sits down and its joints go soft.")
            Kind.make -> if (real && action.kind == ActionEntity.Kind.express && action.step in catalog.withPosture) Steps.Question("Go on?", "${action.step.titled} also sits $name down.")
                else entry?.let { Steps.question(listOf(action.step), it) }
            Kind.combo -> entry?.let { Steps.question(Steps.split(what), it) }
            else -> null
        }
    }
    internal fun spot(on: Catalog.Entry?): Place? = on?.places?.firstOrNull { it.name.equals(what, ignoreCase = true) }
    internal val game: DriveGame? get() = DriveGame.all.firstOrNull { it.name.name == what }

    /** A few words for a button or a shortcut. */
    fun label(catalog: Catalog = Catalog.saved()): String = when (kind) {
        Kind.stop -> "Stop"
        Kind.make -> ActionEntity(what).label(catalog)
        Kind.walk -> "Walk $what"
        Kind.turn -> "Turn $what"
        Kind.look -> "Look $what"
        Kind.seat -> if (what == "sit") "Sit down" else "Stand up"
        Kind.send -> "Go to $what"
        Kind.light -> if (on == false) "Light off" else if (what.isEmpty()) "Light on" else "Light ${what.lowercase()}"
        Kind.combo -> Steps.split(what).joinToString(", ").titled
        Kind.tell -> what.titled
        Kind.see -> "What do you see?"
        Kind.check -> "How is it?"
        Kind.thinker -> when (on) { true -> "Thinker on"; false -> "Thinker off"; null -> "Thinker" }
        Kind.endGame -> "End the game"
        Kind.wake -> if (on == false) "Rest" else "Wake up"
        Kind.play -> game?.label ?: "Play"
        Kind.talk -> "Talk"
        Kind.open -> what.titled
    }
    /** As in `symbol(…)`. */
    val symbol: String
        get() = when (kind) {
            Kind.stop -> "stop.fill"
            Kind.make -> ActionEntity(what).symbol
            Kind.walk -> "figure.walk"
            Kind.turn -> when (what) { "right" -> "arrow.turn.up.right"; "around" -> "arrow.uturn.left"; else -> "arrow.turn.up.left" }
            Kind.look, Kind.see -> "eye"
            Kind.seat -> if (what == "sit") "arrow.down.to.line" else "arrow.up.to.line"
            Kind.send -> "mappin.and.ellipse"
            Kind.light -> "lightbulb.fill"
            Kind.combo -> "list.number"
            Kind.tell -> "text.bubble.fill"
            Kind.check -> "battery.75percent"
            Kind.thinker -> "brain"
            Kind.endGame, Kind.play -> "gamecontroller"
            Kind.wake -> if (on == false) "moon.fill" else "power"
            Kind.talk -> "mic.fill"
            Kind.open -> "bird.fill"
        }

    companion object : Reads<Order> {
        internal const val floor = "Is the floor clear, with no stairs or edges?"
        const val see = "What do you see? Answer in one or two short sentences."
        override fun read(json: JSON): Order? = Order(json["kind"].one() ?: return null, json["duck"].string, json["what"].string ?: "", json["amount"].double, json["seconds"].double, json["on"].bool)
        fun make(action: ActionEntity, duck: String? = null) = Order(Kind.make, duck, action.id)
        fun read(text: String?): Order? = text?.let(JSON::parse)?.let(::read)
    }
}

/** What came of an order, in one or two sentences. */
class Answer(val text: String, val duck: String = "", val picture: ByteArray? = null, /** False when time ran out. */ val finished: Boolean = true)

/** The dashboard's own words when it had any; else what was done. */
fun Errand.said(done: String): String = if (text.isEmpty()) done else if (text.endsWith(".")) text else "$text."

/**
 * Carries it out and says how it went. Unless the person is `sure`, it throws [Steps.Question] when they have to agree
 * first; ask them, and run it again with `sure`. What needs the app's window is not for here.
 */
suspend fun Order.run(sure: Boolean = false, within: Double = patience, progress: ((Int, Int) -> Unit)? = null): Answer {
    val catalog = Catalog.saved()
    val entry = meant(catalog)
    val id = entry?.id ?: duck?.ifEmpty { null }
    if (!sure) question(catalog)?.let { throw it }
    suspend fun steps(steps: List<String>, said: (Errand) -> String): Answer {
        val done = Remote.run(steps, id, sure, within, progress)
        return Answer(said(done), done.duck, finished = done.finished)
    }
    suspend fun act(action: String, params: Map<String, Any?>) = Remote.act(action, params, id)
    return when (kind) {
        Order.Kind.stop -> Answer(Remote.stop(id))
        Order.Kind.make -> ActionEntity(what).let { action -> steps(listOf(action.step)) { it.said("${it.duck}: ${action.label(catalog).lowercase()}.") } }
        Order.Kind.walk -> {
            val most = Steps.reach(what, catalog.speed)
            steps(listOf(Steps.walk(what, seconds, amount, catalog.speed))) {
                val said = it.said("${it.duck} walked $what.")
                if (amount != null && amount > most && it.finished) "$said It walks at most ${JSON.Number(near(most * 10) / 10.0).text} metres at a time." else said
            }
        }
        Order.Kind.turn -> steps(listOf(if (what == "around") Steps.turn("left", 180.0) else Steps.turn(what, amount))) { it.said("${it.duck} turned $what.") }
        Order.Kind.look -> steps(listOf(Steps.look(what, amount))) { it.said("${it.duck} looks $what.") }
        Order.Kind.seat -> steps(listOf(what)) { it.said("${it.duck} ${if (what == "sit") "sits" else "stands"}.") }
        Order.Kind.send -> {
            val spot = spot(entry) ?: throw QuackError.Refused("${(entry ?: catalog.duck(duck))?.name ?: "The duck"} has no place called $what. Name places on the map in Quack.")
            steps(listOf(Steps.go(spot))) { it.said("${it.duck} went to ${spot.name}.") }
        }
        Order.Kind.light -> {
            val lit = on != false
            // "Light · red accepted" is for a screen, not for a sentence.
            act("light", buildMap { put("on", lit); if (lit) { put("level", (amount ?: 100.0).coerceIn(1.0, 100.0) / 100); if (what.isNotEmpty()) put("name", what) } })
            Answer(if (!lit) "The light is off." else if (what.isEmpty()) "The light is on." else "The light is $what.", entry?.name.orEmpty())
        }
        Order.Kind.combo -> {
            val list = Steps.split(what)
            if (list.isEmpty()) throw QuackError.Refused("Name at least one step, such as walk forward 2.")
            steps(list) { it.said("${it.duck}: ${list.joinToString(", ")}.") }
        }
        Order.Kind.tell -> {
            if (what.isBlank()) throw QuackError.Refused("What should I tell the duck?")
            Answer(Remote.ask(what.trim(), id, moving = true).ifEmpty { "Done." }, entry?.name.orEmpty())
        }
        Order.Kind.see -> Remote.see(what.ifBlank { Order.see }, id).let { Answer(it.text, it.name, it.picture) }
        Order.Kind.check -> {
            val glance = Glance.load(Remote.api())
            glance.save()
            val birds = glance.birds.filter { id == null || it.id == id }
            Answer(if (birds.isEmpty()) "This dashboard has no ducks yet." else birds.joinToString(" ") { it.sentence })
        }
        Order.Kind.thinker -> {
            val now = Remote.thinker(on, id)
            Glance.saved()?.let { old -> old.copy(birds = old.birds.map { if (it.name == now.duck) it.copy(thinker = now.on) else it }).save() }
            Answer("${now.duck}'s Thinker is ${if (now.on) "on" else "off"}.", now.duck)
        }
        Order.Kind.endGame -> Answer(Remote.with { flock ->
            val playing = flock.ducks.filter { it.live.online && it.live.games.isNotEmpty() && (id == null || it.id == id) }.map { it.id }
            if (playing.isEmpty()) "No duck is playing a game." else flock.send("play", mapOf("on" to false), to = { true }, ids = playing)
        })
        Order.Kind.wake -> wake(id, up = on != false, sure, within)
        Order.Kind.play, Order.Kind.talk, Order.Kind.open -> throw QuackError.Refused("Do this in Quack.")
    }
}
/** A real duck powers its joints and stands up, or sits down and lets go. A simulated one just stands or sits. */
private suspend fun Order.wake(id: String?, up: Boolean, sure: Boolean, within: Double): Answer = Remote.with { flock ->
    val one = Remote.pick(id, flock)
    Remote.mustBeOnline(one)
    if (!one.isReal) {
        val done = Remote.run(listOf(if (up) "stand" else "sit"), one.id, sure, within)
        return@with Answer(done.said("${one.name} ${if (up) "stands" else "sits"}."), one.name, finished = done.finished)
    }
    if (!sure) throw question(Catalog(listOf(Catalog.Entry(one)))) ?: QuackError.Refused("Do this in Quack.")
    if (!one.allowMotion) throw QuackError.Refused("Movement is off for ${one.name}. Allow it in the duck's settings on the Flock tab first.")
    flock.api.patiently(one.id, if (up) "robot.enable" else "robot.rest", peer = flock.peer)
    Answer(if (up) "${one.name} is awake." else "${one.name} rests.", one.name)
}
