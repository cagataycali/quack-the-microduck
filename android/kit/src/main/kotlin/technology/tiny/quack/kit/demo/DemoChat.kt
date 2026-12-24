package technology.tiny.quack.kit

import kotlin.math.hypot
import technology.tiny.quack.kit.DemoMind.Wish

/** The demo's agent: it understands simple requests, does them with the same tools as the real one, and answers in its own words. */
internal suspend fun DemoWorld.chat(request: DemoRequest, tell: (JSON) -> Unit) {
    open()
    val text = request.body["message"].string ?: ""
    if (text.isBlank()) throw DemoRefused("Invalid request", 422)
    store.add("operator", "user", text)
    take(chip = text)
    val turn = DemoTurn("chat", preferences.model, text, random.key("group"))
    val talk = DemoTalk("chat", peers[request.body["peer"].string ?: ""], turn) { tell(DemoStore.json(it)) }
    agents.chatting += 1
    var row: Int? = null
    /** Also what was said before the person took the question back. */
    fun kept(): Int? {
        if (row == null && talk.parts.isNotEmpty()) { row = store.add("agent", "reply", talk.text.ifEmpty { "Stopped" }, parts = talk.parts).id; answered(turn, talk.text) }
        return row
    }
    try {
        if (request.body["picture"].bool == true) eyes(talk, targets(talk, null)).duck?.let { talk.show(Part.Pictures(listOf(keep(it)))) }
        clock.sleep(0.45)
        answer(talk, text)
        suggest(talk, text)
        tell(json("type" to "done", "id" to kept()))
    } finally {
        kept()
        agents.chatting -= 1
    }
}

/** The ducks a message is about: the ones it names, or the ones on the person's screen. */
internal fun DemoWorld.targets(talk: DemoTalk, mind: DemoMind?): List<DemoDuck> {
    if (mind?.everyone == true) return ducks
    val named = ducks.filter { it.name in mind?.ducks.orEmpty() }
    if (named.isNotEmpty()) return named
    if (talk.duck != null) return listOf(talk.duck)
    return ducks.filter { it.id in talk.peer?.selected.orEmpty() }.ifEmpty { ducks }
}
/** The duck to look through, and why it is not the one that was asked. */
private class Eyes(val duck: DemoDuck?, val why: String = "")
private fun DemoWorld.eyes(talk: DemoTalk, asked: List<DemoDuck> = targets(talk, null)): Eyes {
    asked.firstOrNull { it.isReal && it.online }?.let { return Eyes(it) }
    val other = ducks.firstOrNull { it.isReal && it.online } ?: return Eyes(null)
    val one = asked.size == 1
    return Eyes(other, "${DemoMind.list(asked.map { it.name })} ${if (one) "is" else "are"} simulated and ${if (one) "has" else "have"} no camera, so I looked through ${other.name}'s. ")
}
private fun List<DemoDuck>.names() = DemoMind.list(map { it.name })
/** Those with whom it worked. */
private fun List<DemoDone>.good() = filter { it.ok }.map { it.duck }

internal fun DemoWorld.mind(text: String): DemoMind =
    DemoMind(text, ducks.map { it.name }, content.faces, content.json["words"], content.library.mapNotNull { it["label"].string }) { word -> ducks.any { DemoStep.find(word, it.moves) != null } }
internal suspend fun DemoWorld.answer(talk: DemoTalk, text: String) {
    val mind = mind(text)
    val who = targets(talk, mind)
    when (val wish = mind.wish) {
        Wish.Stop -> {
            val done = use(talk, "stop", if (mind.ducks.isEmpty()) ducks else who) { stop(it, "agent") }
            say(talk, "Stopped. ${done.map { it.duck }.names()} ${if (done.size == 1) "stands" else "stand"} still now.")
        }
        is Wish.Talk -> small(talk, wish.about, who)
        Wish.Lost -> small(talk, "lost", who)
        is Wish.Status -> {
            val all = if (mind.ducks.isEmpty() && talk.duck == null) ducks else who
            use(talk, "status", all) { statusText(it) }
            say(talk, feeling(all, wish.warm))
        }
        Wish.Lifetime -> lifetime(talk, who.firstOrNull { it.isReal } ?: who[0])
        is Wish.Look -> look(talk, wish.what, who)
        is Wish.Seen -> seen(talk, wish.what, who)
        Wish.Places -> {
            val d = who.singleOrNull() ?: who.firstOrNull { it.isReal } ?: who[0]
            val near = d.places.minByOrNull { hypot(it.x - d.x, it.y - d.y) }
            use(talk, "map", listOf(d)) { "${it.name}: ${it.map.stops.size} stops, ${it.places.size} places" }
            val here = near?.let { if (hypot(it.x - d.x, it.y - d.y) < 0.3) "at the ${it.name}" else "near the ${it.name}" } ?: "in the room"
            say(talk, "${d.name} is $here. Its places are ${DemoMind.list(d.places.map { it.name })}. Say “go to the ${d.places.lastOrNull()?.name ?: "start"}” and it walks there.")
        }
        is Wish.Go -> {
            // Only one of them may know the place.
            fun named(d: DemoDuck) = d.places.any { it.name.lowercase() == wish.place }
            val thing = DemoMind.thing(wish.place)
            val knows = who.filter { d -> named(d) || d.sightings.any { it.label in wish.place || it.label == thing } }
            val all = knows.ifEmpty { listOf(who.singleOrNull() ?: who.firstOrNull { it.isReal } ?: who[0]) }
            val spot = if (knows.isEmpty() || named(knows[0])) wish.place else thing
            if (knows.isNotEmpty()) say(talk, "${all.names()} ${if (all.size == 1) "knows" else "know"} the way.")
            report(talk, perform(talk, listOf("go to $spot"), all, "go_to", mapOf("place" to spot)), listOf("go to $spot"))
        }
        Wish.Explore -> report(talk, perform(talk, listOf("explore"), who, "explore", mapOf("places" to 1)), listOf("explore"))
        is Wish.Steps -> report(talk, perform(talk, wish.steps, who), wish.steps)
        Wish.Trick -> {
            val pick = random.pick(content.json["tricks"].array.orEmpty().mapNotNull { it.strings }) ?: listOf("chirp")
            // Every duck shows what it knows itself.
            val known = pick.filter { step -> DemoStep.read(step, content.faces).kind != DemoStep.Kind.move || who.all { DemoStep.find(step, it.moves)?.move?.trusted == true } }
            say(talk, "Watch this.")
            report(talk, perform(talk, known, who), known)
        }
        is Wish.Play -> play(talk, wish.game, who)
        Wish.Photo -> {
            val d = eyes(talk, who).duck ?: who[0]
            val done = use(talk, "photo", listOf(d)) { command(talk, it, DemoCommand("photo")) }
            outcome(talk, done, "Click. The photo is on ${d.name}. You find it under Care, Photos.")
        }
        is Wish.Volume -> {
            val done = use(talk, "volume", who, mapOf("percent" to wish.percent)) { command(talk, it, DemoCommand("volume", level = wish.percent / 100.0)) }
            outcome(talk, done, "The volume is at ${wish.percent}% now.")
        }
        Wish.Up -> {
            if (who.none { it.isReal && (it.fallen || !it.started || it.limp) }) return report(talk, perform(talk, listOf("stand"), who), listOf("stand"))
            val done = use(talk, "get_up", who) { getUp(it, talk.peer) }
            outcome(talk, done, DemoMind.list(done.filter { it.ok }.map { it.text }) + ".")
        }
        is Wish.Remember -> {
            val fact = wish.note.trim(' ', '.', '!')
            val old = store.notes.any { it.text.lowercase() == fact.lowercase() }
            use(talk, "remember", mapOf("note" to fact)) {
                if (!old) store.remember(fact.replaceFirstChar { it.uppercase() }, talk.channel, (talk.duck ?: who.firstOrNull())?.name ?: "")
                DemoSaid(if (old) "Already remembered" else "Remembered: $fact")
            }
            say(talk, if (old) "I already know that." else "I will remember that. You can read and change my notes under Agents.")
        }
        is Wish.Recall -> {
            val wanted = DemoStep.words(wish.about)
            val found = store.notes.filter { note -> wanted.isEmpty() || DemoStep.words(note.text).any { it in wanted } }
            use(talk, "recall", mapOf("query" to wish.about)) { DemoSaid("${found.size} notes") }
            val intro = if (wish.about.isEmpty()) "This is what I know:\n" else "I remember this:\n"
            say(talk, if (found.isEmpty()) "I have no note about that." else intro + found.takeLast(6).joinToString("\n") { "- ${it.text}" })
        }
        is Wish.ForgetNote -> {
            val wanted = DemoStep.words(wish.about)
            val note = store.notes.firstOrNull { wanted.isNotEmpty() && DemoStep.words(it.text).containsAll(wanted) } ?: return say(talk, "I have no note about that.")
            use(talk, "forget", mapOf("note_id" to note.id)) { store.notes = store.notes.filter { it.id != note.id }; DemoSaid("Forgot note ${note.id}") }
            say(talk, "Forgotten: “${note.text}”")
        }
        is Wish.Find -> {
            val found = findMoves(wish.query).filter { it["problem"].string.isNullOrEmpty() }.take(12)
            use(talk, "find_moves", mapOf("query" to wish.query)) { DemoSaid(if (wish.query.isEmpty()) "${found.size} moves" else "${found.size} for “${wish.query}”") }
            if (found.isEmpty()) return say(talk, "I found no move like “${wish.query}”. Try another word, such as hop or bow.")
            val best = found.take(3).joinToString("\n") { "- **${it["label"].string ?: ""}**: ${it["about"].string ?: ""}" }
            say(talk, "I found ${found.size} move${if (found.size == 1) "" else "s"}:\n$best\n\nSay “learn ${found[0]["label"].string?.lowercase() ?: "it"}” and I teach it.")
        }
        is Wish.Learn -> {
            val move = findMoves(wish.what).firstOrNull { m -> m["problem"].string.isNullOrEmpty() && (wish.what.isNotEmpty() || who[0].moves.none { it.move.name == m["name"].string }) }
                ?: return say(talk, "I found no move called “${wish.what}”. Say “find moves” to see what there is.")
            say(talk, "${move["label"].string ?: ""} looks right. It is rehearsed first.")
            val done = use(talk, "learn_move", who, mapOf("policy" to move["id"])) {
                if (!preferences.moves) throw DemoRefused("Agent walking and moves are off. Turn them on in Settings.")
                clock.sleep(2.4)
                learn(it, move, actor = "agent")
            }
            outcome(talk, done, "${done.good().names()} can do the ${move["label"].string?.lowercase() ?: "move"} now. Ask for it by its name.")
        }
        is Wish.ForgetMove -> {
            val done = use(talk, "forget_move", who, mapOf("move" to wish.what)) { d -> forget(d, DemoStep.find(wish.what, d.moves) ?: throw DemoRefused("${d.name} does not know ${wish.what}"), "agent") }
            outcome(talk, done, "${who.names()} forgot it. It is still in the library.")
        }
    }
}

private suspend fun DemoWorld.lifetime(talk: DemoTalk, d: DemoDuck) {
    val life = if (d.isReal) care(d).answers["robot.vetbook"]?.get("life") ?: JSON.Null else JSON.Null
    val far = (life["distance_m"].double ?: 0.0) + d.walked
    val hours = (life["walking_s"].double ?: 0.0) / 3600
    val km = if (far >= 1000) "${(far / 1000).places(1)} km" else "${far.places(1)} m"
    use(talk, "report", listOf(d), mapOf("topic" to "lifetime")) { "$km walked in ${hours.places(1)} h, started ${life["boots"].int ?: 1} times" }
    say(talk, if (d.isReal) "${d.name} has walked $km so far. That is ${near(hours)} hours on small feet." else "${d.name} has walked $km since the demo was opened. A simulated duck starts young every time.")
}
private suspend fun DemoWorld.play(talk: DemoTalk, game: GameName?, who: List<DemoDuck>) {
    if (game == null) {
        val none = "No game is running"
        val done = use(talk, "play", who, mapOf("game" to "", "on" to false)) { if (it.games.isEmpty()) none else command(talk, it, DemoCommand("play", on = false)) }
        return say(talk, if (done.all { it.text == none }) "$none." else "The game is over. That was fun.")
    }
    val wanders = game == GameName.solo
    val done = use(talk, if (wanders) "wander" else "play", who, if (wanders) mapOf("on" to true) else mapOf("game" to game, "on" to true)) { command(talk, it, DemoCommand("play", name = game.name, on = true, alone = true)) }
    val one = done.good().size == 1
    val does = when (game) {
        GameName.ball -> if (one) "looks for the ball" else "look for the ball"
        GameName.laser -> if (one) "hunts the laser dot" else "hunt the laser dot"
        GameName.solo -> if (one) "wanders around alone" else "wander around alone"
        GameName.theremin -> if (one) "sings higher when your hand comes closer" else "sing higher when your hand comes closer"
        GameName.follow -> if (one) "follows the person it sees" else "follow the person it sees"
    }
    outcome(talk, done, "${done.good().names()} $does now. Say “stop playing” when it is enough.")
}

// Words

/** An answer without a tool, from demo.json. */
private suspend fun DemoWorld.small(talk: DemoTalk, about: String, who: List<DemoDuck>) {
    if (about == "hello" && preferences.gestures && talk.channel != "voice") {
        val free = who.filter { !it.control.off && it.control.show == null && it.games.isEmpty() }
        if (free.isNotEmpty()) use(talk, "sound", free, mapOf("sound" to "greet")) { command(talk, it, DemoCommand("sound", name = "greet", on = true)) }
    }
    val words = random.pick(content.json["talk"][about].strings.orEmpty()) ?: "Quack."
    say(talk, words.replace("{ducks}", ducks.names()).replace("{duck}", who.firstOrNull()?.name ?: ""))
}
/** What worked in the agent's words, and what did not in the dashboard's. */
private suspend fun DemoWorld.outcome(talk: DemoTalk, all: List<DemoDone>, good: String) {
    val (off, other) = all.filter { !it.ok }.partition { it.text == MOTION_OFF }
    val said = mutableListOf<String>()
    if (all.any { it.ok }) said += good
    if (off.isNotEmpty()) said += "${off.map { it.duck }.names()} ${if (off.size == 1) "waits" else "wait"}: enable the controls first, then I can move ${if (off.size == 1) "it" else "them"} too."
    said += other.map { (if (it.duck.name in it.text || all.size == 1) it.text else "${it.duck.name}: ${it.text}").removeSuffix(".") + "." }
    say(talk, said.joinToString(" "))
}
private suspend fun DemoWorld.report(talk: DemoTalk, all: List<DemoDone>, steps: List<String>) {
    val done = all.filter { it.ok }
    val words = steps.mapNotNull { text ->
        val move = done.firstOrNull()?.let { DemoStep.find(text, it.duck.moves)?.move }
        DemoMind.done(if (move != null) DemoStep(DemoStep.Kind.move, move.label.lowercase(), name = move.name) else try { DemoStep.read(text, content.faces) } catch (_: DemoRefused) { return@mapNotNull null })
    }
    // A trip has more to tell than that it is over.
    val trip = if (steps.size == 1 && done.size == 1) done[0].text.substringAfter(". ", "") else ""
    val more = if (trip.isEmpty() || trip.length > 90) "" else " ${trip.removeSuffix(".")}."
    outcome(talk, all, "${done.good().names()} ${if (words.isEmpty()) "is done" else DemoMind.list(words)}.$more")
}

private fun feeling(all: List<DemoDuck>, warm: Boolean): String {
    val here = all.filter { it.online }
    val away = all.filter { !it.online }.map { "${it.name} is offline." }
    if (here.isEmpty()) return away.joinToString(" ")
    val said = mutableListOf<String>()
    val one = here.singleOrNull()
    if (warm) {
        said += here.map { "${it.name}'s warmest motor has ${near(it.heat)}°." }
        said += if (here.all { it.heat < 60 }) "That is comfortable." else "Time for a rest."
    } else if (one != null) {
        said += "${one.name} has ${near(one.battery)}% battery and is ${if (one.sitting) "sitting" else if (one.isWalking) "walking" else if (one.fallen) "lying on the floor" else "standing"}."
    } else said += DemoMind.list(here.mapIndexed { n, d -> if (n == 0) "${d.name} has ${near(d.battery)}% battery" else "${d.name} ${near(d.battery)}%" }) + "."
    val low = here.filter { it.battery < 20 }
    val trouble = here.mapNotNull { d -> blocked(d)?.let { "${d.name}: ${it.removeSuffix(".")}." } }
    if (low.isNotEmpty()) said += "${low.names()} should charge soon." else if (!warm && trouble.isEmpty()) said += if (one != null) "It feels fine." else "They all feel fine."
    return (said + trouble + away).joinToString(" ")
}

// Seeing

private suspend fun DemoWorld.look(talk: DemoTalk, what: String, who: List<DemoDuck>) {
    val eyes = eyes(talk, who)
    var found = listOf<Seen>()
    val said = use(talk, "camera", mapOf("name" to (eyes.duck ?: who[0]).name)) {
        if (!preferences.camera) throw DemoRefused("Agent camera access is off. Turn it on in Settings.")
        val d = eyes.duck ?: throw DemoRefused(if (who.none { it.isReal }) "A simulated duck has no camera" else "No fresh camera frame")
        found = shot(d).things(now - began).map { it.seen }
        DemoSaid("One picture from ${d.name}", listOf(keep(d)))
    }
    val d = eyes.duck
    if (!said.ok || d == null) return say(talk, said.text.removeSuffix(".") + ".")
    fun fits(label: String) = label == what || label in what
    val one = found.firstOrNull { fits(it.label) }
    val last = d.sightings.filter { fits(it.label) }.maxByOrNull { it.last }
    say(
        talk,
        eyes.why + when {
            what.isEmpty() -> view(found)
            one != null -> "Yes. I see ${a(one.label)} ${side(one)}."
            last != null -> "No, not from here. ${d.name} last saw ${a(last.label)} ${near(last.x, last.y, d)}, ${ago(last.last)}."
            else -> "No, not from here. ${view(found)}"
        },
    )
}
private suspend fun DemoWorld.seen(talk: DemoTalk, what: String, who: List<DemoDuck>) {
    val d = eyes(talk, who).duck ?: ducks.firstOrNull { it.isReal } ?: who[0]
    val last = d.sightings.filter { it.label == what }.maxByOrNull { it.last }
    use(talk, "sightings", listOf(d), mapOf("what" to what)) {
        if (last == null) "${d.name} has not seen $what yet." else "${d.name} saw: ${last.label} at (${last.x.places(2)}, ${last.y.places(2)}), ${ago(last.last)}"
    }
    say(talk, if (last == null) "${d.name} has not seen ${a(what)} yet." else "${d.name} saw ${a(what)} ${near(last.x, last.y, d)}, ${ago(last.last)}. Say “go to the $what” and it walks there.")
}
private fun near(x: Double, y: Double, d: DemoDuck) = d.places.minByOrNull { hypot(it.x - x, it.y - y) }?.let { "near the ${it.name}" } ?: "in the room"
private fun a(word: String) = (if (word.first() in "aeiou") "an " else "a ") + word
private fun side(one: Seen): String {
    val middle = (one.box[0] + one.box[2]) / 2
    return if (middle < 0.36) "on the left" else if (middle > 0.64) "on the right" else "in the middle"
}
/** What is in a picture, from left to right. */
internal fun view(found: List<Seen>): String {
    if (found.isEmpty()) return "I see the room, but nothing that I know by name."
    val said = listOf("on the left", "in the middle", "on the right").mapNotNull { side ->
        val here = found.filter { side(it) == side }.groupBy { it.label }.toSortedMap().map { (label, all) -> if (all.size == 1) a(label) else "${all.size} ${if (label == "person") "people" else "${label}s"}" }
        if (here.isEmpty()) null else "${DemoMind.list(here)} $side"
    }
    return "I see ${DemoMind.list(said)}."
}
