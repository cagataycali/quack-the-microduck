package technology.tiny.quack.kit

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

internal data class DemoTwist(val x: Double = 0.0, val y: Double = 0.0, val turn: Double = 0.0) {
    val isZero: Boolean get() = x == 0.0 && y == 0.0 && turn == 0.0
}

/**
 * One duck of the demo: its body and what happens to it. It belongs to `DemoWorld`, which is the only one to touch it.
 * The motion follows the dashboard's own simulator (`app/sim.py`).
 */
internal class DemoDuck(val id: String, var name: String, var color: Shell, val mode: Mode, var battery: Double, seed: Long) {
    // Who it is.
    var host = ""
    var robotID = ""
    var hasSetup = false
    var allowMotion = mode == Mode.robot
    val isReal: Boolean get() = mode == Mode.robot
    var moves = listOf<DemoMove>()

    // Where it is and how it moves.
    val room: DemoRoom = if (isReal) DemoRoom.flat else DemoRoom.practice
    val map by lazy(LazyThreadSafetyMode.NONE) { DemoMap(room, room.known) }
    var collecting = false
    var places = room.places
    var x = 0.0
    var y = 0.0
    var yaw = 0.0
    /** What was asked last, when, and how it really moves now. */
    var twist = DemoTwist()
    var driveAt = Double.NEGATIVE_INFINITY
    var pace = DemoTwist()
    /** Neck, nod, look and tilt: what is asked for and where the head is now. */
    var gaze = DemoPose()
    val head = DemoPose()
    var beak = 0.0
    var soundAt = Double.NEGATIVE_INFINITY
    var height = 0.0
    var roll = 0.0
    var pitch = 0.0
    var sitting = false
    var seat = 0.0
    var phase = 0.0
        private set
    var crouch = 0.0
        private set
    var lean = 0.0
        private set
    var sway = 0.0
        private set
    var spin = 0.0
        private set
    var hop = 0.0
        private set
    var playing: Act? = null
        private set
    val joints = STAND.copyOf()
    var targets = STAND
        private set
    val velocities = DoubleArray(15)

    class Act(val name: String, val track: DemoTrack, val began: Double, val x: Double, val y: Double)

    // How it is.
    var online = true
    var fallen = false
    var pickedUp = false
    var limp = false
    var started = true
    /** Lies down after the move it plays now: what an unrehearsed move can do to a real duck. */
    var falls = false
    var cpu = 41.0
        private set
    var heat = 32.0
        private set
    var light = false
    var lightColor = "white"
    var lightLevel = 1.0
    var volume = 70
    var pettedUntil = Double.NEGATIVE_INFINITY
    var games = mapOf<GameName, DemoGame>()
    var ball = room.ball
    var ballSpeed = DemoSpot(0.0, 0.0)
    var dot = room.dot
    var dotGoal = room.dot
    var target: DemoSpot? = null
    var restUntil = 0.0
    var walked = 0.0
        private set
    var sees = listOf<Seen>()
    var look = DemoLook()
    var sightings = listOf<Sighting>()
    /** Where somebody it follows walks around. */
    var friend = DemoSpot(1.0, 0.0)

    /** Who may move it: see DemoControl.kt. */
    val control = DemoControlState()
    val random = DemoRandom(seed)

    val isWalking: Boolean get() = abs(pace.x) + abs(pace.y) > 0.01 || abs(pace.turn) > 0.05
    val standing: Boolean get() = !sitting && playing == null && started && !fallen
    val policy: String
        get() = when {
            fallen -> "fallen"
            playing != null -> playing!!.name
            isReal && sitting && seat < 0.6 -> "sit"
            isReal && !sitting && seat > 0.4 -> "rise"
            else -> if (sitting) "sit" else if (isWalking) "walk" else "stand"
        }

    // Time

    fun tick(now: Double, t: Double, dt: Double) {
        if (!online) return
        var pose = DemoPose()
        playing?.let { run ->
            val at = run.track.pose(now - run.began)
            if (at == null) finish() else { pose = at; if (run.track.seats) sitting = true }
        }
        val still = sitting || playing != null || fallen || !started || pickedUp || limp
        if (now - driveAt > 0.35) twist = DemoTwist()
        val game = play(now, dt, !still)
        walk(if (still) DemoTwist() else if (twist.isZero) game ?: DemoTwist() else twist, dt)
        playing?.let { place(it.x + cos(yaw) * pose.ahead - sin(yaw) * pose.side, it.y + sin(yaw) * pose.ahead + cos(yaw) * pose.side) }
        seat += ((if (sitting) 1.0 else 0.0) - seat) * min(1.0, dt * if (isReal) 2.2 else 5.0)
        hold(pose, t, now, dt)
        wear(dt, t)
        collecting = map.survey(dt, x, y, yaw + head.look, isWalking || playing != null || !twist.isZero)
    }

    private fun walk(wish: DemoTwist, dt: Double) {
        val ease = min(1.0, dt * 7)
        pace = DemoTwist(pace.x + (wish.x - pace.x) * ease, pace.y + (wish.y - pace.y) * ease, pace.turn + (wish.turn - pace.turn) * ease)
        if (wish.isZero && abs(pace.x) + abs(pace.y) < 0.01 && abs(pace.turn) < 0.05) pace = DemoTwist()
        yaw = demoWrap(yaw + pace.turn * dt)
        val dx = dt * (cos(yaw) * pace.x - sin(yaw) * pace.y)
        val dy = dt * (sin(yaw) * pace.x + cos(yaw) * pace.y)
        if (dx == 0.0 && dy == 0.0) return
        val fromX = x
        val fromY = y
        // Slides along what it bumps into. A duck that is stuck in something may always walk out of it.
        if (room.free(x + dx, y + dy, HALF) || !room.free(x, y, HALF)) { x += dx; y += dy }
        else if (room.free(x + dx, y, HALF)) x += dx
        else if (room.free(x, y + dy, HALF)) y += dy
        place(x, y)
        walked += hypot(x - fromX, y - fromY)
    }
    private fun place(px: Double, py: Double) {
        x = px.coerceIn(room.x.start + HALF, room.x.endInclusive - HALF)
        y = py.coerceIn(room.y.start + HALF, room.y.endInclusive - HALF)
    }

    /** Moves every joint toward what walking, sitting, the head and a performance ask for together. */
    private fun hold(pose: DemoPose, t: Double, now: Double, dt: Double) {
        val quick = min(1.0, dt * 14)
        val performing = playing != null
        head.follow(if (performing) pose else gaze, if (performing) 1.0 else min(1.0, dt * 7))
        val level = sitting || isWalking
        fun wish(played: Double, asked: Double) = if (performing) played else if (level) 0.0 else asked
        crouch += (wish(pose.crouch * 0.7, -14 * height / 1000) - crouch) * quick
        lean += (wish(pose.lean, pitch) - lean) * quick
        sway += (wish(pose.sway, roll) - sway) * quick
        spin = pose.spin
        hop = pose.hop

        val effort = max(pose.step, min(1.0, hypot(pace.x, pace.y) * 6 + abs(pace.turn) * 0.55))
        phase += dt * (8 + 5 * effort)
        val stride = sin(phase)
        val wanted = STAND.copyOf()
        for ((side, base) in LEGS) {
            val lift = max(0.0, side * cos(phase)) * effort
            val travel = (pace.x + pace.turn * 0.045 * side) * stride
            wanted[base] += pace.turn * stride * 0.13
            wanted[base + 1] += (pace.y * stride + effort * stride * 0.055 + sway * 0.5) * side
            wanted[base + 2] += travel * 1.5 + side * (0.24 * seat + 0.35 * lift + 0.5 * crouch - if (isReal) lean else 0.0)
            wanted[base + 3] += side * (1.47 * seat + 0.58 * lift + crouch)
            wanted[base + 4] += side * (0.1 * seat + 0.23 * lift + 0.5 * crouch) - travel * 1.5
        }
        val breath = 0.012 * sin(t * 2.4)
        wanted[5] += head.neck + seat * 0.23 + breath
        wanted[6] += head.nod + seat * 0.2 + breath
        wanted[7] = head.look
        wanted[8] = head.tilt
        wanted[9] = maxOf(beak, pose.beak, 1 - (now - soundAt) * 2.5, max(0.0, thereminBeak(t))) * PI / 6
        if (fallen || limp) {
            for (i in 0..4) { wanted[i] *= 0.4; wanted[i + 10] *= 0.4 }
            wanted[5] = 0.5
            wanted[6] = 0.6
        }
        targets = wanted
        val ease = min(1.0, dt * 12)
        for (i in 0..14) {
            val step = (wanted[i] - joints[i]) * ease
            joints[i] += step
            velocities[i] = step / dt
        }
    }
    private fun wear(dt: Double, t: Double) {
        val busy = isWalking || playing != null
        // An hour or so of play from a full battery; slower while it rests.
        battery = max(4.0, battery - dt * if (busy) 0.016 else if (sitting) 0.004 else 0.007)
        cpu = (if (isReal) 52 else 41) + 0.8 * sin(t / 4) + if (busy) 2 else 0
        heat += ((if (isReal) 38 else 32) + (if (busy) 9 else 0) - heat) * dt / 40
    }
    fun finish() {
        val run = playing ?: return
        yaw = demoWrap(yaw + spin)
        spin = 0.0
        playing = null
        if (falls) { falls = false; fallen = true }
        if (run.track.seats) sitting = true
    }
    fun perform(name: String, track: DemoTrack, now: Double) { finish(); playing = Act(name, track, now, x, y) }

    // What its body reports

    val volts: Double get() = 6.9 + battery / 100 * 1.35
    /** Its trunk: height off the floor, or null while its feet are on it, and how it leans. */
    val body: JSON
        get() {
            val a = sway / 2
            val b = lean / 2
            val c = spin / 2
            return JSON.of(
                listOf(if (hop > 0.001) reading(hop) else null) + readings(
                    cos(a) * cos(b) * cos(c) + sin(a) * sin(b) * sin(c), sin(a) * cos(b) * cos(c) - cos(a) * sin(b) * sin(c),
                    cos(a) * sin(b) * cos(c) + sin(a) * cos(b) * sin(c), cos(a) * cos(b) * sin(c) - sin(a) * sin(b) * cos(c),
                ),
            )
        }
    /** What each zone of the distance sensor hits: how many millimetres away, and where that is in the camera's picture. */
    fun depth(): List<Pair<Double, DepthSpot?>?> = (0..63).map { n ->
        val down = head.nod + head.neck + ((n / 8 + 0.5) / 8 - 0.5) * DemoMap.VIEW
        val side = yaw + head.look - ((n % 8 + 0.5) / 8 - 0.5) * DemoMap.VIEW
        val dz = -sin(down)
        var far = room.reach(x, y, LENS, cos(down) * cos(side), cos(down) * sin(side), dz, DemoMap.REACH)
        if (dz < -1e-6) far = min(far, -LENS / dz)
        if (far >= DemoMap.REACH) return@map null
        val hit = DemoEye.of(this).see(x + far * cos(down) * cos(side), y + far * cos(down) * sin(side), LENS + far * dz)
        (far * 1000 * (1 + random.double(-0.01, 0.01))).rounded() to if (hit.ahead > 0.01 && hit.inside) DepthSpot(reading(hit.x), reading(hit.y)) else null
    }

    companion object {
        val STAND = doubleArrayOf(0.0, -0.0873, -0.4579, -0.0049, 0.453, 0.3491, 0.3491, 0.0, 0.0, 0.0, 0.0, 0.0873, 0.4579, 0.0049, -0.453)
        const val LENS = 0.2
        const val HALF = 0.1
        /** Which way each leg bends, and where its joints begin. */
        private val LEGS = listOf(1.0 to 0, -1.0 to 10)
    }
}

internal data class DemoGame(val alone: Boolean, val since: Double, val kicks: Int = 0, val kickAt: Double = Double.NEGATIVE_INFINITY, val phase: String = "")

/** A move a duck has learned, with the motion that goes with it. */
internal data class DemoMove(val move: Move, val track: DemoTrack, val seated: Boolean = false)
