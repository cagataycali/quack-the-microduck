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
/** Somebody else who has the controls, for the scenes that show it. */
internal class DemoStranger(val name: String, val guest: Boolean)
/** A sound that the screen of whoever asked for it plays, because a simulated duck has no speaker. */
internal class DemoCue(val peer: String, val n: Int, val path: String)
internal class DemoControlState {
    /** Rises whenever the controls change hands, so that a command for an earlier state is refused. */
    var epoch = 0
    var paused = false
    var reason = ""
    var keep = false
    var owner: DemoPeer? = null
    var driver: DemoPeer? = null
    var deadline = 0.0
    var effect: String? = null
    var until = 0.0
    var show: DemoShow? = null
    var stance = Stance()
    var cue: DemoCue? = null
    var stranger: DemoStranger? = null
    var explored = listOf<DemoSpot>()
}

// Who may do what and when: the rules of the dashboard's `control.py`, in its words.

private val small = setOf("head", "aim", "pose", "mouth", "express", "sound", "light", "volume")
private val alongside = setOf("head", "aim", "mouth", "sound", "light", "volume")
private val besideGames = setOf("sound", "light", "volume", "play", "drive")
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
internal fun armed(d: DemoDuck, peer: DemoPeer?): Boolean =
    d.control.stranger == null && (!d.isReal && !d.control.paused || peer != null && d.control.owner === peer)
internal fun DemoWorld.note(actor: String, kind: String, text: String, d: DemoDuck, channel: String = "chat") { store.add(actor, kind, text, channel, d.name) }

internal fun DemoWorld.release(d: DemoDuck, peer: DemoPeer?) {
    if (peer == null || d.control.driver !== peer) return
    d.control.driver = null
    d.twist = DemoTwist()
    event(d, "release", "step" to d.control.show?.at)
    note("operator", "drive", "Released drive", d)
}
internal fun DemoWorld.disarm(d: DemoDuck, why: String) {
    release(d, d.control.driver)
    level(d)
    endGames(d)
    d.control.owner = null
    d.control.epoch += 1
    d.control.paused = !d.control.keep
    d.control.reason = why
    if (!d.isReal) d.control.effect = null
    note("system", "control", why, d)
    endRun(d, if (d.online) "disarmed" else "offline")
    adopt(d)
}
private fun endGames(d: DemoDuck) { if (d.games.isNotEmpty()) { d.games = emptyMap(); d.gaze = DemoPose(); d.target = null } }
internal fun level(d: DemoDuck) { d.height = 0.0; d.roll = 0.0; d.pitch = 0.0; d.beak = 0.0; d.control.stance = Stance() }
/** Kept controls come back by themselves to whoever is there. */
private fun DemoWorld.adopt(d: DemoDuck) {
    if (!d.isReal || !d.control.keep || d.control.owner != null || d.control.stranger != null || blocked(d) != null) return
    d.control.owner = peers.values.filter { it.line != null }.maxByOrNull { it.id } ?: return
    d.control.epoch += 1
    d.control.paused = false
    d.control.reason = ""
    note("system", "control", "Controls back on", d)
}
/** What the dashboard checks all the time. */
internal fun DemoWorld.supervise(d: DemoDuck) {
    if (d.control.owner != null) blocked(d)?.let { disarm(d, it) }
    val driver = d.control.driver
    if (driver != null && (now >= d.control.deadline || !d.standing)) { release(d, driver); d.control.epoch += 1 }
    if (now >= d.control.until) d.control.effect = null
    adopt(d)
}
internal fun DemoWorld.leave(peer: DemoPeer) {
    peers.remove(peer.id)
    // A call ends with the screen that began it.
    agents.phone?.takeIf { it.peer === peer }?.line?.let { hangUp(it, RECONNECTED); it.end(1000) }
    for ((id, call) in agents.lines.toList()) if (call.peer === peer) endDeviceCall(id)
    for (d in ducks) {
        if (d.control.owner === peer) disarm(d, "Controller disconnected") else if (d.control.show?.peer === peer) d.control.epoch += 1
        release(d, peer)
    }
}

internal fun DemoWorld.stop(d: DemoDuck, actor: String, source: String = "", release: Boolean = false): String {
    val playing = d.games.isNotEmpty()
    event(d, "stop")
    endRun(d, "stopped")
    d.control.stranger = null
    if (release) d.control.keep = false
    disarm(d, "$actor pressed ${if (release) "Release" else "Stop"}" + if (source.isEmpty()) "" else " · $source")
    d.falls = false
    d.finish()
    d.pace = DemoTwist()
    d.control.effect = null
    note(actor, "stop", "Zero velocity acknowledged", d)
    return "${if (playing) "Drive and games stopped." else "Drive stopped."} ${if (d.control.keep) "Controls stay on." else "Controls paused."}"
}

/** Does it and says what happened, or throws `DemoRefused`. */
internal fun DemoWorld.perform(d: DemoDuck, peer: DemoPeer?, cmd: DemoCommand, actor: String = "operator", show: DemoShow? = null): String {
    if (cmd.action == "stop") return stop(d, actor)
    if (peer == null || peer.id !in peers) throw DemoRefused("Open the dashboard to control this duck")
    if (cmd.action == "release") { if (d.control.show == null) release(d, peer); return "Released" }
    if (cmd.action == "play" && !cmd.on) { endGames(d); event(d, "end_game"); note(actor, "play", "Ended the game", d); return "Game ended" }
    supervise(d)
    if (cmd.epoch != d.control.epoch) throw DemoRefused("Controls changed. Try again.")
    if (real - cmd.stamp !in -0.2..if (cmd.action == "drive") 0.45 else 1.5) throw DemoRefused("Control packet expired")
    blocked(d)?.let { throw DemoRefused(it) }
    if (cmd.action == "arm") return arm(d, peer, cmd, actor)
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
private fun DemoWorld.arm(d: DemoDuck, peer: DemoPeer, cmd: DemoCommand, actor: String): String {
    if (actor != "operator") throw DemoRefused("Only a person can enable the controls")
    if (d.control.stranger?.guest == true) d.control.stranger = null
    if (d.control.stranger != null || d.control.owner.let { it != null && it !== peer }) throw DemoRefused("Another controller has this duck")
    if (d.isReal) { d.control.owner = peer; d.control.keep = cmd.keep }
    d.control.epoch += 1
    d.control.paused = false
    d.control.reason = ""
    note(actor, "control", "Controls enabled", d)
    return "Controls enabled"
}
/** Whether this one may do this now. */
private fun DemoWorld.check(d: DemoDuck, peer: DemoPeer, cmd: DemoCommand, actor: String, show: DemoShow?) {
    if (!armed(d, peer)) throw DemoRefused("Enable controls first")
    if (d.control.show.let { it != null && it !== show }) throw DemoRefused("A combo is running. Press Stop to end it.")
    if (show != null && show.over.isNotEmpty()) throw DemoRefused(show.over)
    if (d.control.driver.let { it != null && it !== peer }) throw DemoRefused("Another tab is driving")
    val allowed = actor == "operator" || cmd.action in small || cmd.action == "combo" || preferences.moves && (show != null || cmd.action == "play" || cmd.action == "photo")
    if (!allowed) throw DemoRefused("This control is manual")
    val game = d.games.keys.firstOrNull() ?: return
    if (cmd.action !in besideGames && !(cmd.action == "move" && game != GameName.solo)) throw DemoRefused("${gameNames[game]} is running. End it first.")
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
