package technology.tiny.quack.kit

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.hypot
import kotlin.math.max

/** A person's screen, or an agent, that may move ducks. */
internal class DemoPeer(val id: String, val line: DemoLine?) {
    var selected = listOf<String>()
    var views = listOf<String>()
    val lastWrite = mutableMapOf<String, Double>()
    var shownFlock: JSON? = null
    var shownMap = ""
    var shownChips: JSON? = null
}
/** A sound that the screen of whoever asked for it plays, because a simulated duck has no speaker. */
internal class DemoCue(val peer: String, val n: Int, val path: String)
/** A drive button that somebody holds, from its first packet until they let go. `over` says why it counts no more. */
internal class DemoPress(var at: Double) { var over = ""; var told = false }
internal class DemoControlState {
    /** How often somebody pressed Stop. What was asked for before the last one moves nothing any more. */
    var epoch = 0
    /** The one switch for everybody. A real duck starts with it off. */
    var off = false
    /** Whether it could move when the dashboard last looked. */
    var fit = false
    var driver: DemoPeer? = null
    val presses = mutableMapOf<DemoPeer, DemoPress>()
    var deadline = 0.0
    var effect: String? = null
    var until = 0.0
    var show: DemoShow? = null
    var stance = Stance()
    var cue: DemoCue? = null
    var explored = listOf<DemoSpot>()
}

// Who may do what and when: the rules of the dashboard's `control.py`, in its words.

private val small = setOf("head", "aim", "pose", "mouth", "express", "sound", "light", "volume")
private val alongside = setOf("head", "aim", "mouth", "sound", "light", "volume")
private val besideGames = setOf("sound", "light", "volume", "play", "drive")
/** What takes the duck's whole body. A person's press ends the one before. */
private val body = setOf("combo", "move", "seat", "express", "photo", "play", "pose")
internal const val MOTION_OFF = "Motion is switched off. The owner can switch it on under Drive."
private const val NEWER = "Something newer came first."
/** A drive button counts as let go when nothing came from it for this long. */
private const val LET_GO = 1.5
private val pacing = mapOf("head" to 0.05, "pose" to 0.05, "mouth" to 0.05, "light" to 0.05, "volume" to 0.05, "aim" to 0.15, "wheee" to 0.1)
private val gameNames = mapOf(GameName.ball to "Ball game", GameName.laser to "Laser chase", GameName.solo to "Wander", GameName.theremin to "Theremin", GameName.follow to "Follow me")

internal fun blocked(d: DemoDuck): String? = when {
    !d.online -> "Check the robot, LAN and setup code"
    !d.isReal -> null
    !d.allowMotion -> "Monitoring only. Motion is off for this duck."
    d.fallen -> "It has fallen over"
    d.pickedUp -> "Picked up"
    d.limp -> "Limp"
    !d.started -> "The duck has not started. Press Start."
    else -> null
}
internal fun DemoWorld.note(actor: String, kind: String, text: String, d: DemoDuck, channel: String = "chat") { store.add(actor, kind, text, channel, d.name) }

internal fun DemoWorld.release(d: DemoDuck, peer: DemoPeer?) {
    if (peer == null || d.control.driver !== peer) return
    d.control.driver = null
    d.twist = DemoTwist()
    event(d, "release", "step" to d.control.show?.at)
    note("operator", "drive", "Released drive", d)
}
/** Ends everything at once: driving, the combo and games. */
internal fun DemoWorld.halt(d: DemoDuck, why: String) {
    d.control.show?.let { it.over = it.over.ifEmpty { why } }
    for (press in d.control.presses.values) press.over = "The duck was stopped. Let go and press again."
    release(d, d.control.driver)
    level(d)
    endGames(d)
    if (!d.isReal) d.control.effect = null
    note("system", "control", why, d)
    endRun(d, if (d.online) "disarmed" else "offline")
}
private fun endGames(d: DemoDuck) { if (d.games.isNotEmpty()) { d.games = emptyMap(); d.gaze = DemoPose(); d.target = null } }
internal fun level(d: DemoDuck) { d.height = 0.0; d.roll = 0.0; d.pitch = 0.0; d.beak = 0.0; d.control.stance = Stance() }
/** Ends what goes on, for something newer. */
private fun DemoWorld.giveWay(d: DemoDuck) {
    for (press in d.control.presses.values) press.over = press.over.ifEmpty { NEWER }
    d.control.show?.let { it.over = it.over.ifEmpty { NEWER } }
    release(d, d.control.driver)
}
/** A packet from somebody who holds a drive button. The newest press has the duck, whoever makes it. */
private fun DemoWorld.steer(d: DemoDuck, peer: DemoPeer) {
    val old = d.control.presses[peer]
    val brokeOff = old != null && real - old.at > LET_GO
    val press = if (old == null || brokeOff && old.told) { giveWay(d); DemoPress(real).also { d.control.presses[peer] = it } } else old
    // Nobody let go, so this is no new press: the connection hung, and meanwhile somebody else may have the duck.
    if (press === old && brokeOff) press.over = press.over.ifEmpty { "The connection was gone for a moment. Let go and press again." }
    press.at = real
    if (press.over.isNotEmpty()) { press.told = true; throw DemoRefused(press.over) }
}
/** What the dashboard checks all the time. */
internal fun DemoWorld.supervise(d: DemoDuck) {
    val problem = blocked(d)
    if (problem != null && d.control.fit) halt(d, problem)
    d.control.fit = problem == null
    // Nothing came from the button for a moment: it stands still until the next packet of the same hold.
    val driver = d.control.driver
    if (driver != null && (now >= d.control.deadline || !d.standing)) release(d, driver)
    if (now >= d.control.until) d.control.effect = null
}
internal fun DemoWorld.leave(peer: DemoPeer) {
    peers.remove(peer.id)
    // A call ends with the screen that began it.
    agents.phone?.takeIf { it.peer === peer }?.line?.let { hangUp(it, RECONNECTED); it.end(1000) }
    for ((id, call) in agents.lines.toList()) if (call.peer === peer) endDeviceCall(id)
    // What they hold, asked for or walk ends. A game goes on while anybody is here.
    for (d in ducks) {
        d.control.presses.remove(peer)
        d.control.show?.takeIf { it.peer === peer }?.let { it.over = it.over.ifEmpty { "Whoever asked for it left." } }
        release(d, peer)
        if (peers.values.none { it.line != null }) { level(d); endGames(d) }
    }
}

internal fun DemoWorld.stop(d: DemoDuck, actor: String, source: String = "", release: Boolean = false): String {
    val playing = d.games.isNotEmpty()
    event(d, "stop")
    endRun(d, "stopped")
    d.control.epoch += 1
    if (release) d.control.off = true
    halt(d, "$actor ${if (release) "switched motion off" else "pressed Stop"}" + if (source.isEmpty()) "" else " · $source")
    d.falls = false
    d.finish()
    d.pace = DemoTwist()
    d.control.effect = null
    note(actor, "stop", "Zero velocity acknowledged", d)
    return (if (playing) "Drive and games stopped." else "Drive stopped.") + if (d.control.off) " Motion is off." else ""
}

/** Does it and says what happened, or throws `DemoRefused`. */
internal fun DemoWorld.perform(d: DemoDuck, peer: DemoPeer?, cmd: DemoCommand, actor: String = "operator", show: DemoShow? = null): String {
    if (cmd.action == "stop") return stop(d, actor)
    if (peer == null || peer.id !in peers) throw DemoRefused("Open the dashboard to control this duck")
    if (cmd.action == "release") { d.control.presses.remove(peer); if (d.control.show == null) release(d, peer); return "Released" }
    if (cmd.action == "play" && !cmd.on) { endGames(d); event(d, "end_game"); note(actor, "play", "Ended the game", d); return "Game ended" }
    supervise(d)
    if (cmd.epoch != d.control.epoch) throw DemoRefused("Controls changed. Try again.")
    if (real - cmd.stamp !in -0.2..if (cmd.action == "drive") 0.45 else 1.5) throw DemoRefused("Control packet expired")
    if (cmd.action == "arm") return arm(d, actor)
    if (d.control.off) throw DemoRefused(MOTION_OFF)
    blocked(d)?.let { throw DemoRefused(it) }
    if (show != null && show.over.isNotEmpty()) throw DemoRefused(show.over)
    if (show == null && actor == "operator") {
        if (cmd.action == "drive") { steer(d, peer); if (d.control.show != null) return "Waiting" }
        else if (cmd.action in body) {
            // The combo that ends here finds out at its next step. It lets the duck go at once.
            if (d.control.show != null || d.control.driver != null) { giveWay(d); d.control.show = null }
            if (inTheWay(d, cmd)) endGames(d)
        }
    }
    check(d, peer, cmd, actor, show)
    val busy = d.control.effect != null
    if (cmd.action == "drive") return drive(d, peer, cmd, actor, show, busy)

    if (d.control.driver != null && cmd.action !in alongside || busy || !d.isReal && d.playing != null) throw DemoRefused("Wait for the current action to finish")
    val riding = cmd.action == "sound" && cmd.name == "wheee"
    val silent = riding && !cmd.on
    val pace = if (riding) "wheee" else cmd.action
    if (!silent && real - (peer.lastWrite[d.id + pace] ?: Double.NEGATIVE_INFINITY) < (pacing[pace] ?: 0.35)) throw DemoRefused("Wait a moment between commands")
    if (cmd.action == "combo") return startCombo(d, peer, cmd.steps, actor)
    val did = act(d, cmd, actor, show)
    peer.lastWrite[d.id + pace] = real
    if (cmd.action !in setOf("aim", "pose", "mouth") && !riding) note(actor, cmd.action, did.title, d)
    if (did.seconds > 0) { d.control.effect = cmd.name.ifEmpty { cmd.action }; d.control.until = now + did.seconds }
    if (!d.isReal && (cmd.action == "sound" || cmd.action == "express") && !silent) {
        val old = d.control.cue
        val goesOn = riding && old != null && "wheee" in old.path && now - d.soundAt < 0.6
        if (!goesOn) d.control.cue = DemoCue(peer.id, (old?.n ?: 0) + 1, if (cmd.action == "express") "/api/emotions/${cmd.name}/audio" else "/api/sounds/${cmd.name}/${random.below(2)}")
    }
    if (cmd.action == "sound" && !silent) d.soundAt = now
    record(d, cmd, did.title, show)
    return did.said ?: "${did.title} accepted"
}
private fun DemoWorld.arm(d: DemoDuck, actor: String): String {
    if (actor != "operator") throw DemoRefused("Only a person can switch motion on")
    if (d.isReal && !d.allowMotion) throw DemoRefused(blocked(d) ?: "")
    if (d.control.off) { d.control.off = false; note(actor, "control", "Motion is on", d) }
    return "Motion is on"
}
/** Whether a game that runs does not go together with this. */
private fun inTheWay(d: DemoDuck, cmd: DemoCommand): Boolean =
    d.games.isNotEmpty() && cmd.action !in besideGames && !(cmd.action == "move" && GameName.solo !in d.games)
/** Whether this one may do this now. */
private fun DemoWorld.check(d: DemoDuck, peer: DemoPeer, cmd: DemoCommand, actor: String, show: DemoShow?) {
    if (d.control.show.let { it != null && it !== show } && cmd.action !in alongside) throw DemoRefused("A combo is running. Press Stop to end it.")
    if (cmd.action == "drive" && d.control.driver.let { it != null && it !== peer }) throw DemoRefused("Wait for the duck to be standing and idle")
    val allowed = actor == "operator" || cmd.action in small || cmd.action == "combo" || preferences.moves && (show != null || cmd.action == "play" || cmd.action == "photo")
    if (!allowed) throw DemoRefused("This control is manual")
    if (inTheWay(d, cmd)) throw DemoRefused("${gameNames[d.games.keys.first()]} is running. End it first.")
}

private fun DemoWorld.drive(d: DemoDuck, peer: DemoPeer, cmd: DemoCommand, actor: String, show: DemoShow?, busy: Boolean): String {
    if (busy || !d.standing) throw DemoRefused("Wait for the duck to be standing and idle")
    if (real - (peer.lastWrite[d.id + "drive"] ?: Double.NEGATIVE_INFINITY) < 0.048) return "Throttled"
    if (d.control.driver == null) {
        level(d)
        if (d.isReal) d.gaze = DemoPose()
        note(actor, "drive", if (show == null) "Driving by hand" else "Walking in a combo", d)
    }
    val pace = cmd.speed / max(1.0, hypot(cmd.x, cmd.y))
    d.twist = DemoTwist((cmd.x * pace).coerceIn(-DemoStep.BACK, DemoStep.TOP), (cmd.y * pace).coerceIn(-DemoStep.BACK, DemoStep.BACK), cmd.turn * DemoStep.RATE)
    d.driveAt = now
    d.control.driver = peer
    d.control.deadline = now + 0.32
    peer.lastWrite[d.id + "drive"] = real
    record(d, cmd, "Drive", show)
    return "Sent"
}

/** What was done: its name for the log, how long it takes, and a special answer if there is one. */
private class Did(val title: String, val seconds: Double = 0.0, val said: String? = null)

private const val DEGREE = PI / 180
/** Everything that is not driving. */
private fun DemoWorld.act(d: DemoDuck, cmd: DemoCommand, actor: String, show: DemoShow?): Did {
    fun needFeet(good: Boolean) { if (!good) throw DemoRefused("The duck must be standing first") }
    when (cmd.action) {
        "head" -> {
            fun kept(v: Double, axis: String) = v.coerceIn(DemoStep.head.getValue(axis))
            val yaw = kept(cmd.yaw, "yaw")
            val pitch = kept(cmd.pitch, "pitch")
            val roll = kept(cmd.roll, "roll")
            val neck = kept(cmd.neck, "neck")
            d.gaze.neck = neck * DEGREE
            d.gaze.nod = pitch * DEGREE
            d.gaze.look = yaw * DEGREE
            d.gaze.tilt = roll * DEGREE
            val far = yaw != cmd.yaw || pitch != cmd.pitch || roll != cmd.roll || neck != cmd.neck
            return Did("Gaze yaw ${DemoStep.short(yaw)}°, pitch ${DemoStep.short(pitch)}°, roll ${DemoStep.short(roll)}°" + if (far) ", as far as the head turns" else "")
        }
        "aim" -> {
            val look = d.gaze.look - atan(cmd.x * DemoEye.TANGENT * cmd.aspect)
            val nod = d.gaze.nod + atan(cmd.y * DemoEye.TANGENT)
            d.gaze.look = look.coerceIn(-170 * DEGREE, 170 * DEGREE)
            d.gaze.nod = nod.coerceIn(-90 * DEGREE, 90 * DEGREE)
            return Did("Gaze", said = if (d.gaze.look == look && d.gaze.nod == nod) "Looking there" else "Looking as far that way as the head turns")
        }
        "pose" -> {
            for ((key, v) in listOf("height" to cmd.height, "roll" to cmd.roll, "pitch" to cmd.pitch)) {
                val r = DemoStep.body.getValue(key)
                if (v !in r) throw DemoRefused("The body $key goes from ${r.start.toInt()} to ${r.endInclusive.toInt()} ${if (key == "height") "millimetres" else "degrees"}")
            }
            needFeet(d.standing)
            d.height = cmd.height
            d.roll = cmd.roll * DEGREE
            d.pitch = cmd.pitch * DEGREE
            d.control.stance = d.control.stance.copy(height = cmd.height, roll = cmd.roll, pitch = cmd.pitch)
            return Did("Pose")
        }
        "mouth" -> {
            d.beak = cmd.level
            d.control.stance = d.control.stance.copy(open = cmd.level)
            return Did("Beak")
        }
        "sound" -> {
            if (cmd.name !in DemoStep.sounds) throw DemoRefused("Unknown voice-bank sound")
            return Did("Sound · ${cmd.name}")
        }
        "light" -> {
            if (cmd.name.isNotEmpty() && cmd.name !in DemoStep.lights) throw DemoRefused("The light can be ${DemoStep.lights.joinToString()}")
            if (cmd.on) { d.lightColor = cmd.name.ifEmpty { d.lightColor }; d.lightLevel = cmd.level }
            d.light = cmd.on
            return Did("Light · ${if (cmd.on) d.lightColor else "off"}")
        }
        "volume" -> {
            d.volume = near(cmd.level * 100)
            return Did("Volume · ${d.volume}%", said = "Volume ${d.volume}%")
        }
        "photo" -> {
            needFeet(d.standing)
            if (!d.isReal) throw DemoRefused("A simulated duck has no camera of its own")
            care(d).took(shot(d), "duck-${clock.wall.toLong() % 1_000_000}", clock.wall)
            return Did("Photo", 3.0)
        }
        "play" -> {
            val game = GameName.entries.firstOrNull { it.name == cmd.name } ?: throw DemoRefused("Unknown game")
            needFeet(!d.sitting)
            if (game == GameName.follow && !d.isReal) throw DemoRefused("A simulated duck has no camera to follow you with")
            level(d)
            if (game == GameName.follow) d.friend = d.somewhere() ?: DemoSpot(d.x + 0.5, d.y)
            d.games = mapOf(game to DemoGame(cmd.alone, now))
            return Did(gameNames.getValue(game), said = "${gameNames[game]} started")
        }
        "express" -> {
            val track = content.faces[cmd.name] ?: throw DemoRefused("Expression unavailable on this duck")
            if (actor != "operator" && track.seats && (show == null || !preferences.moves)) throw DemoRefused("That expression changes posture. Use the controls.")
            level(d)
            d.perform(cmd.name, track, now)
            return Did("Expression · ${cmd.name}", track.seconds)
        }
        "move" -> {
            val known = d.moves.firstOrNull { it.move.name == cmd.name } ?: throw DemoRefused("This duck does not have that move")
            if (actor != "operator" && d.isReal && !known.move.trusted) throw DemoRefused("That move has not passed a rehearsal. Only a person can run it.")
            if (known.seated && !d.sitting) throw DemoRefused("Sit the duck down first")
            needFeet(known.seated || d.standing)
            level(d)
            d.perform(cmd.name, known.track, now)
            d.falls = !known.move.trusted && d.isReal
            return Did("Move · ${known.move.label}", known.move.seconds)
        }
        "seat" -> {
            val title = if (d.sitting) "Stand" else "Sit"
            if (cmd.name != title.lowercase()) throw DemoRefused("Posture changed. Check the robot first.")
            level(d)
            d.sitting = !d.sitting
            return Did(title, seatSeconds(d))
        }
        else -> throw DemoRefused("Unsupported action")
    }
}
internal fun seatSeconds(d: DemoDuck): Double = if (d.isReal) 2.4 else 1.2
