package technology.tiny.quack.kit

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** A combo under way. */
internal class DemoShow(val peer: DemoPeer, val steps: List<DemoStep>, val epoch: Int, val actor: String, val turn: DemoTurn?) {
    var at = 0
    /** Set when a person wants something else: the combo ends and says this. */
    var over = ""
    /** The duck does it by itself. */
    var own = false
    var said = listOf<String>()
    var problem = ""
    var done = false
    var route = listOf<DemoSpot>()
}

// Combos and trips: steps one after another, each with the same rules as a person's own command.

internal fun DemoWorld.startCombo(d: DemoDuck, peer: DemoPeer, texts: List<String>, actor: String): String {
    val show = DemoShow(peer, plan(d, texts, actor), d.control.epoch, actor, asking)
    d.control.show = show
    val title = show.steps.joinToString { it.label }
    note(actor, "combo", title, d)
    record(d, DemoCommand("combo", steps = show.steps.map { it.label }), title, show)
    if (!rushed) scope.launch { run(show, d) }
    return "Combo started · $title"
}
/** Runs steps for an agent and says how they went once they are done. */
internal suspend fun DemoWorld.combo(d: DemoDuck, peer: DemoPeer, texts: List<String>, actor: String, own: Boolean = false, turn: DemoTurn? = null): String {
    // Something a duck does by itself makes room for what a person asks.
    val running = d.control.show
    if (running != null && running.own && !own) {
        running.over = "A person asked for something else, which comes first."
        for (n in 0..<30) { if (d.control.show !== running) break; nextBeat() }
    }
    asked(turn) { perform(d, peer, DemoCommand("combo", steps = texts, epoch = d.control.epoch, stamp = real), actor) }
    val show = d.control.show ?: return "Finished"
    show.own = own
    while (!show.done) {
        // The person took the question back.
        if (!currentCoroutineContext().isActive) show.over = "The conversation was stopped"
        if (!nextBeat()) break
    }
    if (show.problem.isNotEmpty()) throw DemoRefused(show.problem)
    return (listOf("Finished " + show.steps.joinToString { it.label }) + show.said).joinToString(". ")
}

internal fun DemoWorld.plan(d: DemoDuck, texts: List<String>, actor: String): List<DemoStep> {
    if (texts.isEmpty()) throw DemoRefused("Give at least one step")
    var sitting = d.sitting
    val plan = mutableListOf<DemoStep>()
    fun seat(down: Boolean) {
        val word = if (down) "sit" else "stand"
        plan += DemoStep(DemoStep.Kind.seat, word, name = word, seconds = seatSeconds(d))
        sitting = down
    }
    for (text in texts) {
        var step = if (d.moves.any { it.move.name == text }) DemoStep(DemoStep.Kind.move, text, name = text) else DemoStep.read(text, content.faces)
        var seated: Boolean? = null
        when (step.kind) {
            DemoStep.Kind.seat -> { if ((step.name == "sit") != sitting) seat(!sitting); continue }
            DemoStep.Kind.move -> {
                val known = DemoStep.find(step.name, d.moves)
                if (known == null) {
                    val has = if (d.moves.isEmpty()) "It has not learned any moves yet." else "Its moves are ${d.moves.joinToString { it.move.name }}."
                    throw DemoRefused("${d.name} has no step called “${step.label}”. $has Find more under Find moves. Other steps look like ${DemoStep.EXAMPLES}.")
                }
                if (actor != "operator" && d.isReal && !known.move.trusted) throw DemoRefused("${known.move.label} has not passed a rehearsal. Only a person can run it.")
                step = step.copy(name = known.move.name, label = known.move.label.lowercase(), seconds = known.move.seconds)
                seated = known.seated
            }
            DemoStep.Kind.drive, DemoStep.Kind.pose, DemoStep.Kind.go, DemoStep.Kind.explore, DemoStep.Kind.survey -> seated = false
            else -> Unit
        }
        if (step.kind == DemoStep.Kind.go && step.name.isNotEmpty()) step = place(d, step)
        if (seated != null && seated != sitting) seat(seated)
        plan += step
        if (step.kind == DemoStep.Kind.express && content.faces[step.name]?.seats == true) sitting = true
    }
    if (plan.isEmpty()) throw DemoRefused("${d.name} is already ${if (sitting) "sitting" else "standing"}")
    if (actor != "operator" && !preferences.moves && plan.any { it.isTrip || it.kind == DemoStep.Kind.move || it.kind == DemoStep.Kind.seat || it.kind == DemoStep.Kind.drive }) {
        throw DemoRefused("Agent walking and moves are off. Turn them on in Settings.")
    }
    return plan
}
/** A trip to a named place, or to something it has seen. */
private fun place(d: DemoDuck, step: DemoStep): DemoStep {
    val wanted = step.name.lowercase()
    (d.places.firstOrNull { it.name.lowercase() == wanted } ?: d.places.firstOrNull { wanted in it.name.lowercase() || it.name.lowercase() in wanted })
        ?.let { return step.copy(label = "go to ${it.name}", name = it.name, x = it.x, y = it.y) }
    d.sightings.firstOrNull { it.label in wanted }?.let {
        // It keeps a polite distance from people and animals.
        return step.copy(label = "go to the ${it.label}", name = "the ${it.label}", x = it.x, y = it.y, level = if (it.label in setOf("person", "cat", "dog")) 0.6 else 0.3)
    }
    val places = if (d.places.isEmpty()) "Name places on the map first." else "Its places are ${d.places.joinToString { it.name }}."
    throw DemoRefused("${d.name} has no place called “${step.name}” on its map. $places")
}

internal suspend fun DemoWorld.run(show: DemoShow, d: DemoDuck) {
    try {
        show.steps.forEachIndexed { at, step -> show.at = at; take(step, show, d) }
    } catch (no: DemoRefused) {
        event(d, "combo_failed", "step" to show.at)
        show.problem = "Stopped at ${show.steps[show.at].label}. ${no.text}"
        note("system", "warning", show.problem, d)
    }
    // Somebody else may have the duck by now.
    if (d.control.show === show) {
        if (show.steps.any { it.kind == DemoStep.Kind.pose || it.kind == DemoStep.Kind.mouth }) level(d)
        d.control.show = null
    }
    show.done = true
}
/** Its walk ends, unless somebody else walks the duck by now. */
private fun DemoWorld.letGo(show: DemoShow, d: DemoDuck) { if (d.control.show === show) release(d, show.peer) }
private fun check(show: DemoShow, d: DemoDuck) {
    if (show.over.isNotEmpty()) throw DemoRefused(show.over)
    if (d.control.epoch != show.epoch) throw DemoRefused("Controls changed")
}
private suspend fun DemoWorld.rest(show: DemoShow, d: DemoDuck, seconds: Double) {
    val until = now + seconds
    while (now < until) { if (!nextBeat()) throw DemoRefused("The dashboard was closed"); check(show, d) }
}
private fun DemoWorld.send(command: DemoCommand, show: DemoShow, d: DemoDuck) { perform(d, show.peer, command.copy(epoch = show.epoch, stamp = real), show.actor, show) }
private suspend fun DemoWorld.drive(show: DemoShow, d: DemoDuck, x: Double, y: Double, turn: Double, pace: Double = 1.0) {
    send(DemoCommand("drive", x = x, y = y, turn = turn.coerceIn(-1.0, 1.0), speed = max(0.03, DemoStep.TOP * pace)), show, d)
    rest(show, d, 0.06)
}

private suspend fun DemoWorld.take(step: DemoStep, show: DemoShow, d: DemoDuck) {
    check(show, d)
    when {
        step.kind == DemoStep.Kind.wait -> rest(show, d, step.seconds)
        step.isTrip -> {
            try {
                val said = when (step.kind) {
                    DemoStep.Kind.go -> go(show, d, DemoSpot(step.x, step.y), step.name, if (step.name.isEmpty() || step.level == 1.0) 0.0 else step.level)
                    DemoStep.Kind.explore -> explore(show, d)
                    else -> survey(show, d)
                }
                note(show.actor, "drive", said, d)
                show.said += said
            } finally { show.route = emptyList(); letGo(show, d) }
            rest(show, d, 0.3)
        }
        step.kind == DemoStep.Kind.drive -> {
            try {
                if (step.angle > 0) {
                    turn(show, d, step.angle * step.turn)
                    val angle = near(step.angle * 180 / PI)
                    note(show.actor, "drive", "Turned $angle° of $angle°", d)
                } else {
                    val until = now + step.seconds
                    while (now < until) drive(show, d, step.x, step.y, step.turn)
                }
            } finally { letGo(show, d) }
            rest(show, d, 0.3)
        }
        step.kind == DemoStep.Kind.sound && step.name == "wheee" -> {
            val until = now + step.seconds
            while (now < until) { send(DemoCommand("sound", name = step.name, on = true), show, d); rest(show, d, 0.15) }
        }
        else -> {
            send(DemoCommand(step.kind.name, name = step.name, yaw = step.yaw, pitch = step.pitch, roll = step.roll, height = step.height, level = step.level, on = step.on), show, d)
            rest(show, d, step.seconds + 0.1)
            while (d.playing != null || d.control.effect != null) rest(show, d, 0.05)
            if (d.fallen) throw DemoRefused("It has fallen over")
        }
    }
}

// Going somewhere

private suspend fun DemoWorld.turn(show: DemoShow, d: DemoDuck, angle: Double) {
    val way = if (angle < 0) -1 else 1
    var done = 0.0
    var last = d.yaw
    while (abs(done) < abs(angle) - 0.05) {
        drive(show, d, 0.0, 0.0, way * ((abs(angle) - abs(done)) / 0.4).coerceIn(0.3, 1.0))
        done += demoWrap(d.yaw - last)
        last = d.yaw
    }
    release(d, show.peer)
}
/** `short` is how close it comes to people and things. */
private suspend fun DemoWorld.go(show: DemoShow, d: DemoDuck, to: DemoSpot, label: String, short: Double): String {
    val name = label.ifEmpty { "(${to.x.places(2)}, ${to.y.places(2)})" }
    var route = DemoPlanner(d.map).route(d.x, d.y, to.x, to.y)
    var points = route.points
    val before = d.walked
    var since = now
    var best = Double.POSITIVE_INFINITY
    var stuck = 0
    val bumps = mutableListOf<DemoSpot>()
    fun missed() = hypot(to.x - d.x, to.y - d.y)
    while (points.isNotEmpty()) {
        show.route = points
        val next = points.first()
        val gap = hypot(next.x - d.x, next.y - d.y)
        val left = hypot(route.end.x - d.x, route.end.y - d.y)
        if (left < 0.08 || short > 0 && missed() <= short) break
        if (points.size > 1 && gap < 0.15) { points = points.drop(1); best = Double.POSITIVE_INFINITY; since = now; continue }
        if (gap < best - 0.03) { best = gap; since = now } else if (now - since > 3) {
            // Something the map does not show stands there: go around it, and remember it for this trip.
            stuck += 1
            bumps += DemoSpot(d.x + 0.16 * (next.x - d.x) / gap, d.y + 0.16 * (next.y - d.y) / gap)
            if (stuck > 3) throw DemoRefused("It stopped getting closer, ${left.places(2)} m from $name")
            repeat(8) { drive(show, d, -1.0, 0.0, if (stuck % 2 == 0) 0.6 else -0.6, 0.4) }
            route = DemoPlanner(d.map, bumps).route(d.x, d.y, to.x, to.y)
            points = route.points
            best = Double.POSITIVE_INFINITY
            since = now
            continue
        }
        val bearing = demoWrap(atan2(next.y - d.y, next.x - d.x) - d.yaw)
        if (abs(bearing) > 0.6) drive(show, d, 0.0, 0.0, (if (bearing < 0) -1 else 1) * (abs(bearing) / 0.4).coerceIn(0.35, 1.0))
        else drive(show, d, 1.0, 0.0, 1.6 * bearing, if (left > 0.4) 0.8 else max(0.25, left / 0.5))
    }
    release(d, show.peer)
    val missed = missed()
    val walked = (d.walked - before).places(1)
    return when {
        short > 0 && missed <= short + 0.1 -> "Came within ${missed.places(2)} m of $name, after $walked m"
        route.exact -> "Arrived at $name, ${near(missed * 100)} cm from it, after $walked m"
        else -> "Stopped ${missed.places(2)} m from $name, as something stands there or right beside it. Walked $walked m"
    }
}
private suspend fun DemoWorld.survey(show: DemoShow, d: DemoDuck): String {
    val before = d.map.stops.size
    for (part in 0..7) {
        rest(show, d, 1.0)
        if (part < 7) turn(show, d, PI / 4)
    }
    return "Looked all around. The map has ${d.map.stops.size} stops, ${d.map.stops.size - before} of them new"
}
private suspend fun DemoWorld.explore(show: DemoShow, d: DemoDuck): String {
    val edge = DemoPlanner(d.map).frontier(d.x, d.y, d.control.explored) ?: return "Nothing left to explore that it can reach: the map has no open edges"
    d.control.explored += edge
    val went = go(show, d, edge, "the edge of the map at (${edge.x.places(2)}, ${edge.y.places(2)})", 0.0)
    return "$went. ${survey(show, d)}"
}
