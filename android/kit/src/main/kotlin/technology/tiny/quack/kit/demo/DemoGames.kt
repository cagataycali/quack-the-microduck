package technology.tiny.quack.kit

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** Where something is, seen from the duck's feet, in metres. */
internal class DemoWay(val ahead: Double, val left: Double) {
    val far: Double get() = hypot(ahead, left)
    val bearing: Double get() = atan2(left, ahead)
}
internal fun DemoDuck.toward(at: DemoSpot): DemoWay {
    val dx = at.x - x
    val dy = at.y - y
    return DemoWay(cos(yaw) * dx + sin(yaw) * dy, cos(yaw) * dy - sin(yaw) * dx)
}

/** What a duck does in a game: where it wants to walk, and where it looks. After the dashboard's `playroom.py`. */
internal fun DemoDuck.play(now: Double, dt: Double, able: Boolean): DemoTwist? {
    roll(now, dt)
    val ease = min(1.0, dt * 6)
    val ballGame = games[GameName.ball]
    var at: DemoSpot? = null
    val wish = when {
        ballGame != null && ballGame.alone -> chase(now, ballGame).also { at = ball }
        GameName.laser in games -> go(toward(dot), 0.2).also { at = dot }
        GameName.follow in games -> go(toward(friend), 0.7, 0.24).also { at = friend }
        GameName.solo in games -> stroll(now).also {
            gaze.look += (0.5 * sin(now * 0.7) - gaze.look) * ease
            gaze.nod += (0.12 * sin(now * 0.43) - gaze.nod) * ease
        }
        else -> null
    }
    at?.let {
        val way = toward(it)
        val up = if (GameName.follow in games) -0.35 else atan2(0.17, max(0.15, way.far))
        gaze.look += (way.bearing.coerceIn(-1.2, 1.2) - gaze.look) * ease
        gaze.nod += (up - gaze.nod) * ease
    }
    return if (able) wish else null
}
private fun go(way: DemoWay, stop: Double, pace: Double = 0.16): DemoTwist {
    val bearing = way.bearing
    val speed = (1.2 * (way.far - stop)).coerceIn(0.0, pace) * max(0.0, cos(bearing)).pow(3)
    return DemoTwist(speed, 0.0, if (abs(bearing) > 0.04 && (speed > 0 || abs(bearing) > 0.2)) (2.2 * bearing).coerceIn(-0.9, 0.9) else 0.0)
}
private fun DemoDuck.chase(now: Double, game: DemoGame): DemoTwist {
    fun next(game: DemoGame) { games = games + (GameName.ball to game) }
    val way = toward(ball)
    if (now - game.kickAt < 1) { next(game.copy(phase = "kicking")); return DemoTwist() }
    if (way.far < 0.17 && abs(way.bearing) < 0.25) {
        val aim = yaw + random.double(-0.3, 0.3)
        ballSpeed = DemoSpot(0.95 * cos(aim), 0.95 * sin(aim))
        next(game.copy(kickAt = now, kicks = game.kicks + 1, phase = "kicking"))
        return DemoTwist()
    }
    next(game.copy(phase = if (way.far > 0.35) "approaching" else "lining up"))
    return go(way, 0.12)
}
private fun DemoDuck.stroll(now: Double): DemoTwist {
    if (now < restUntil) return DemoTwist()
    if (target?.let { room.clear(x, y, it.x, it.y, DemoDuck.HALF) } != true) target = somewhere()
    val way = toward(target ?: return DemoTwist(turn = 0.6))
    if (way.far < 0.12) { target = null; restUntil = now + random.double(1.5, 4.0) }
    return go(way, 0.0, 0.14)
}
/** A free spot it can walk to in a straight line. */
internal fun DemoDuck.somewhere(): DemoSpot? = near(DemoSpot(x, y), 24, 1.6, 0.13)
private fun DemoDuck.near(at: DemoSpot, tries: Int, far: Double, room: Double): DemoSpot? {
    repeat(tries) {
        val way = random.double(-PI, PI)
        val r = random.double(0.4, far)
        val spot = DemoSpot(at.x + r * cos(way), at.y + r * sin(way))
        if (this.room.clear(at.x, at.y, spot.x, spot.y, room)) return spot
    }
    return null
}

/** The ball, the laser dot and the person to follow move by themselves. */
private fun DemoDuck.roll(now: Double, dt: Double) {
    val dx = ball.x - x
    val dy = ball.y - y
    val gap = max(1e-6, hypot(dx, dy))
    if (gap < 0.105 && isWalking) {
        val push = max(0.12, 1.4 * hypot(pace.x, pace.y))
        ballSpeed = DemoSpot(dx / gap * push, dy / gap * push)
    }
    if (ballSpeed.x != 0.0 || ballSpeed.y != 0.0) {
        val drag = exp(-0.9 * dt)
        var vx = if (abs(ballSpeed.x) > 0.004) ballSpeed.x * drag else 0.0
        var vy = if (abs(ballSpeed.y) > 0.004) ballSpeed.y * drag else 0.0
        if (room.free(ball.x + vx * dt, ball.y, 0.035)) ball = ball.copy(x = ball.x + vx * dt) else vx *= -0.6
        if (room.free(ball.x, ball.y + vy * dt, 0.035)) ball = ball.copy(y = ball.y + vy * dt) else vy *= -0.6
        ballSpeed = DemoSpot(vx, vy)
    }
    if (!isReal || GameName.laser in games) dot = wander(dot, 0.11 * dt)
    if (GameName.follow in games) friend = wander(friend, 0.16 * dt)
}
private fun DemoDuck.wander(at: DemoSpot, step: Double): DemoSpot {
    val away = hypot(dotGoal.x - at.x, dotGoal.y - at.y)
    if (away >= 0.05 && room.clear(at.x, at.y, dotGoal.x, dotGoal.y, 0.06)) return DemoSpot(at.x + (dotGoal.x - at.x) / away * step, at.y + (dotGoal.y - at.y) / away * step)
    near(at, 12, 1.2, 0.12)?.let { dotGoal = it }
    return at
}
internal fun DemoDuck.thereminBeak(t: Double): Double = if (GameName.theremin in games) (0.34 - hand(t)) / 0.26 else 0.0
private fun hand(t: Double) = 0.21 + 0.13 * sin(t * 1.1) * sin(t * 0.37)
private fun DemoDuck.hertz(t: Double) = (2200 * 2.0.pow(2 * thereminBeak(t))).rounded() / 10

/** The same games in the robot's own words, for the telemetry screen. */
internal fun DemoDuck.gamesJSON(t: Double): Map<String, Any?> {
    val told = mutableMapOf<String, Any?>()
    val eye = DemoEye.of(this)
    val camera = if (isReal) "on" else "simulated"
    fun seen(at: DemoSpot, z: Double, size: Double): JSON {
        val spot = eye.spot(at, z, size) ?: return json("seen" to false)
        return json("seen" to true, "px" to readings(spot.x * 640, spot.y * 480), "frame" to listOf(640, 480), "radius_px" to reading(spot.r * 640))
    }
    fun target(at: DemoSpot) = toward(at).let { readings(it.ahead, it.left) }
    games[GameName.ball]?.let {
        told["soccer"] = if (!it.alone) json("autonomous" to false, "phase" to "manual", "camera" to "off", "kicks" to 0)
        else json("autonomous" to true, "phase" to it.phase, "camera" to camera, "ball" to seen(ball, 0.03, 0.03), "target_m" to target(ball), "kicks" to it.kicks)
    }
    if (GameName.laser in games) told["laser"] = json("camera" to camera, "dot" to seen(dot, 0.002, 0.004), "target_m" to target(dot))
    if (GameName.theremin in games) {
        told["theremin"] = json("hand_range_m" to reading(hand(t)), "note_hz" to hertz(t), "mouth" to reading(thereminBeak(t)), "sensor" to if (isReal) "tof" else "simulated hand")
    }
    return told
}
/** What the dashboard says about running games, for the picture and the map. */
internal fun DemoDuck.playJSON(t: Double): JSON {
    val told = mutableMapOf<String, Any?>()
    val camera = if (isReal) "on" else "simulated"
    fun aim(at: DemoSpot) = toward(at).let { listOf((it.ahead * 100).rounded() / 100, (it.left * 100).rounded() / 100) }
    games[GameName.ball]?.let { game ->
        val spot = if (game.alone) DemoEye.of(this).spot(ball, 0.03, 0.03) else null
        told["ball"] = json(
            "alone" to game.alone, "phase" to if (game.alone) game.phase else "manual", "at" to spot?.let { readings(it.x, it.y) }, "r" to spot?.r?.let(::reading),
            "target" to if (game.alone) aim(ball) else null, "kicks" to game.kicks, "camera" to if (game.alone) camera else "off",
        )
    }
    if (GameName.laser in games) told["laser"] = json("at" to DemoEye.of(this).spot(dot, 0.002, 0.004)?.let { readings(it.x, it.y) }, "target" to aim(dot), "camera" to camera)
    if (GameName.theremin in games) told["theremin"] = json("hz" to hertz(t), "hand" to reading(hand(t)), "note" to if (isReal) "head distance sensor" else "simulated hand")
    if (GameName.solo in games) told["solo"] = json()
    if (GameName.follow in games) told["follow"] = json("target" to aim(friend), "what" to "person", "camera" to camera)
    return JSON.of(told)
}
