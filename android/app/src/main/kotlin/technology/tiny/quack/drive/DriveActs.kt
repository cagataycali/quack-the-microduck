package technology.tiny.quack.drive

import technology.tiny.quack.kit.DriveGame
import technology.tiny.quack.kit.DrivePin
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.GameName
import technology.tiny.quack.kit.Move
import technology.tiny.quack.kit.Steps
import technology.tiny.quack.kit.listed
import technology.tiny.quack.kit.question
import technology.tiny.quack.kit.titled

/** Something to ask before the duck does it. */
class DriveQuestion(val title: String, val message: String, val yes: String, val job: () -> Unit)

// What the trays and the pinned favourites do. The rules are the dashboard's own.

private val DriveDeck.targets: List<Duck> get() = flock.calm.targets
internal fun canShow(face: String): (Duck) -> Boolean = { it.free && face in it.expressions && !it.control.driving }
internal fun canDo(move: String): (Duck) -> Boolean = { d -> d.ready && GameName.solo !in d.live.games && d.moves.any { it.name == move } && !d.control.driving }
internal val canRun: (Duck) -> Boolean = { it.free && !it.control.driving }

fun DriveDeck.express(face: String) {
    val go = { model.send("express", mapOf("name" to face), quiet = true, to = canShow(face)) }
    if (model.settings?.withPosture?.contains(face) != true) return go()
    question = DriveQuestion("${face.titled} also sits the duck down", "Check the space around ${names(targets.filter(canShow(face)))} first.", "Play it", go)
}
fun DriveDeck.perform(move: Move) = ask(listOf(move.name)) { model.send("move", mapOf("name" to move.name), to = canDo(move.name)) }
fun DriveDeck.sound(name: String) = model.send("sound", mapOf("name" to name), quiet = true)
fun DriveDeck.run(steps: List<String>) {
    if (steps.isNotEmpty()) ask(steps) { model.send("combo", mapOf("steps" to steps), quiet = true, to = canRun) }
}
fun DriveDeck.play(pin: DrivePin) {
    when (pin.kind) {
        DrivePin.Kind.face -> express(pin.name)
        DrivePin.Kind.sound -> sound(pin.name)
        DrivePin.Kind.move -> targets.firstNotNullOfOrNull { d -> d.moves.firstOrNull { it.name == pin.name } }?.let(::perform)
        DrivePin.Kind.combo -> run(pin.steps)
    }
}
fun DriveDeck.canPlay(pin: DrivePin): Boolean = targets.any(
    when (pin.kind) {
        DrivePin.Kind.face -> canShow(pin.name)
        DrivePin.Kind.sound -> Duck::ready
        DrivePin.Kind.move -> canDo(pin.name)
        DrivePin.Kind.combo -> canRun
    },
)
/** A real duck asks before a move that fell over in its rehearsal, and before it goes somewhere by itself. */
private fun DriveDeck.ask(steps: List<String>, go: () -> Unit) {
    val doubts = targets.filter { it.ready }.mapNotNull { Steps.question(steps, it) }
    if (doubts.isEmpty()) return go()
    question = DriveQuestion(doubts[0].title, doubts.joinToString(" ") { it.text }, "Go on", go)
}
fun DriveDeck.start(game: DriveGame) {
    val real = targets.filter { game.canStart(it) && it.isReal }
    val go = { model.send("play", mapOf("name" to game.name, "on" to true, "alone" to game.alone), to = game::canStart) }
    if (!game.walks || real.isEmpty()) return go()
    question = DriveQuestion("${game.label}: is the floor clear?", "${names(real)} will walk without you until you end the game or press Stop. There must be no stairs or edges.", "Start", go)
}
fun DriveDeck.endGames() = model.send("play", mapOf("on" to false)) { it.live.online && it.live.games.isNotEmpty() }
private fun names(ducks: List<Duck>): String = ducks.map { it.name }.listed()
