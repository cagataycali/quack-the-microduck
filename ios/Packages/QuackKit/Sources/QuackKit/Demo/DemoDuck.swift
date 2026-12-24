import Foundation

struct DemoTwist: Equatable {
    var x = 0.0, y = 0.0, turn = 0.0
    var isZero: Bool { self == DemoTwist() }
}

/// One duck of the demo: its body and what happens to it. It belongs to `DemoWorld`, which is the only one to touch it.
/// The motion follows the dashboard's own simulator (`app/sim.py`).
final class DemoDuck {
    static let stand = [0, -0.0873, -0.4579, -0.0049, 0.453, 0.3491, 0.3491, 0, 0, 0, 0, 0.0873, 0.4579, 0.0049, -0.453]
    static let jointNames = ["left_hip_yaw", "left_hip_roll", "left_hip_pitch", "left_knee", "left_ankle", "neck_pitch", "head_pitch", "head_yaw",
                             "head_roll", "mouth_motor", "right_hip_yaw", "right_hip_roll", "right_hip_pitch", "right_knee", "right_ankle"]
    static let lens = 0.2, half = 0.1

    // Who it is.
    let id: String
    var name: String, color: Shell, mode: Mode
    var host = "", robotID = "", hasSetup = false, allowMotion = false
    var isReal: Bool { mode == .robot }
    var moves: [DemoMove] = []

    // Where it is and how it moves.
    var room: DemoRoom
    lazy var map = DemoMap(room, seen: room.known)
    var collecting = false
    var places: [(name: String, x: Double, y: Double)]
    var x = 0.0, y = 0.0, yaw = 0.0
    /// What was asked last, when, and how it really moves now.
    var twist = DemoTwist(), driveAt = -Double.infinity, pace = DemoTwist()
    /// Neck, nod, look and tilt: what is asked for and where the head is now.
    var gaze = DemoPose(), head = DemoPose()
    var beak = 0.0, soundAt = -Double.infinity
    var height = 0.0, roll = 0.0, pitch = 0.0
    var sitting = false, seat = 0.0
    var phase = 0.0, crouch = 0.0, lean = 0.0, sway = 0.0, spin = 0.0, hop = 0.0
    var playing: (name: String, track: DemoTrack, began: Double, x: Double, y: Double)?
    var joints = DemoDuck.stand, targets = DemoDuck.stand, velocities = Array(repeating: 0.0, count: 15)

    // How it is.
    var online = true, fallen = false, pickedUp = false, limp = false, started = true
    /// Lies down after the move it plays now: what an unrehearsed move can do to a real duck.
    var falls = false
    var battery: Double, cpu = 41.0, heat = 32.0
    var light = false, lightColor = "white", lightLevel = 1.0, volume = 70
    var pettedUntil = -Double.infinity
    var games: [GameName: DemoGame] = [:]
    var ball: (x: Double, y: Double), ballSpeed = (x: 0.0, y: 0.0), dot: (x: Double, y: Double), dotGoal: (x: Double, y: Double)
    var target: (x: Double, y: Double)?, restUntil = 0.0
    var walked = 0.0, turned = 0.0, walkedFor = 0.0, stoodFor = 0.0, satFor = 0.0
    var sees: [Seen] = []
    var look = DemoLook()
    var sightings: [Sighting] = []
    /// Where somebody it follows walks around.
    var friend = (x: 1.0, y: 0.0)

    // Who may move it: see DemoControl.swift.
    var control = DemoControlState()
    var random: DemoRandom

    init(id: String, name: String, color: Shell, mode: Mode, battery: Double, seed: UInt64) {
        self.id = id; self.name = name; self.color = color; self.mode = mode; self.battery = battery
        room = mode == .robot ? .flat : .practice
        places = room.places; ball = room.ball; dot = room.dot; dotGoal = room.dot
        random = DemoRandom(seed: seed)
        allowMotion = mode == .robot
    }

    var isWalking: Bool { abs(pace.x) + abs(pace.y) > 0.01 || abs(pace.turn) > 0.05 }
    var standing: Bool { !sitting && playing == nil && started && !fallen }
    var policy: String {
        if fallen { return "fallen" }
        if let playing { return playing.name }
        if isReal, sitting, seat < 0.6 { return "sit" }
        if isReal, !sitting, seat > 0.4 { return "rise" }
        return sitting ? "sit" : isWalking ? "walk" : "stand"
    }

    // MARK: Time

    func tick(_ now: Double, _ t: Double, _ dt: Double) {
        guard online else { return }
        var pose = DemoPose()
        if let run = playing {
            if let at = run.track.pose(at: now - run.began) {
                pose = at
                if run.track.seats { sitting = true }
            } else { finish() }
        }
        let still = sitting || playing != nil || fallen || !started || pickedUp || limp
        if now - driveAt > 0.35 { twist = DemoTwist() }
        let game = play(now, dt, able: !still)
        let wish = still ? DemoTwist() : twist.isZero ? game ?? DemoTwist() : twist
        walk(wish, dt)
        if let run = playing {
            place(run.x + cos(yaw) * pose.ahead - sin(yaw) * pose.side, run.y + sin(yaw) * pose.ahead + cos(yaw) * pose.side)
        }
        seat += ((sitting ? 1 : 0) - seat) * min(1, dt * (isReal ? 2.2 : 5))
        hold(pose, t, now, dt)
        look(after: dt, t)
        let busy = isWalking || playing != nil
        collecting = map.survey(dt, x, y, yaw + head.look, moving: busy || !twist.isZero)
        if busy { walkedFor += isWalking ? dt : 0 } else if sitting { satFor += dt } else { stoodFor += dt }
    }

    private func walk(_ wish: DemoTwist, _ dt: Double) {
        let ease = min(1, dt * 7)
        pace.x += (wish.x - pace.x) * ease; pace.y += (wish.y - pace.y) * ease; pace.turn += (wish.turn - pace.turn) * ease
        if wish.isZero, abs(pace.x) + abs(pace.y) < 0.01, abs(pace.turn) < 0.05 { pace = DemoTwist() }
        yaw = demoWrap(yaw + pace.turn * dt)
        let dx = dt * (cos(yaw) * pace.x - sin(yaw) * pace.y), dy = dt * (sin(yaw) * pace.x + cos(yaw) * pace.y)
        guard dx != 0 || dy != 0 else { turned += abs(pace.turn) * dt; return }
        let before = (x, y)
        // Slides along what it bumps into. A duck that is stuck in something may always walk out of it.
        if room.free(x + dx, y + dy, Self.half) || !room.free(x, y, Self.half) { x += dx; y += dy }
        else if room.free(x + dx, y, Self.half) { x += dx } else if room.free(x, y + dy, Self.half) { y += dy }
        place(x, y)
        walked += hypot(x - before.0, y - before.1); turned += abs(pace.turn) * dt
    }
    private func place(_ px: Double, _ py: Double) {
        x = min(room.x.upperBound - Self.half, max(room.x.lowerBound + Self.half, px))
        y = min(room.y.upperBound - Self.half, max(room.y.lowerBound + Self.half, py))
    }

    /// Moves every joint toward what walking, sitting, the head and a performance ask for together.
    private func hold(_ pose: DemoPose, _ t: Double, _ now: Double, _ dt: Double) {
        let quick = min(1, dt * 14), performing = playing != nil
        for path in [\DemoPose.neck, \.nod, \.look, \.tilt] {
            head[keyPath: path] += ((performing ? pose[keyPath: path] : gaze[keyPath: path]) - head[keyPath: path]) * (performing ? 1 : min(1, dt * 7))
        }
        let level = sitting || isWalking || performing
        crouch += ((performing ? pose.crouch * 0.7 : level ? 0 : -14 * height / 1000) - crouch) * quick
        lean += ((performing ? pose.lean : level ? 0 : pitch) - lean) * quick
        sway += ((performing ? pose.sway : level ? 0 : roll) - sway) * quick
        spin = performing ? pose.spin : 0
        hop = performing ? pose.hop : 0

        let effort = max(pose.step, min(1, hypot(pace.x, pace.y) * 6 + abs(pace.turn) * 0.55))
        phase += dt * (8 + 5 * effort)
        let stride = sin(phase)
        var wanted = Self.stand
        for (side, base) in [(1.0, 0), (-1.0, 10)] {
            let lift = max(0, side * cos(phase)) * effort, travel = (pace.x + pace.turn * 0.045 * side) * stride
            wanted[base] += pace.turn * stride * 0.13
            wanted[base + 1] += (pace.y * stride + effort * stride * 0.055 + sway * 0.5) * side
            wanted[base + 2] += travel * 1.5 + side * (0.24 * seat + 0.35 * lift + 0.5 * crouch - (isReal ? lean : 0))
            wanted[base + 3] += side * (1.47 * seat + 0.58 * lift + crouch)
            wanted[base + 4] += side * (0.1 * seat + 0.23 * lift + 0.5 * crouch) - travel * 1.5
        }
        let breath = 0.012 * sin(t * 2.4)
        wanted[5] += head.neck + seat * 0.23 + breath
        wanted[6] += head.nod + seat * 0.2 + breath
        wanted[7] = head.look; wanted[8] = head.tilt
        let open = max(beak, performing ? pose.beak : 0, 1 - (now - soundAt) * 2.5, thereminBeak(t), 0)
        wanted[9] = open * .pi / 6
        if fallen || limp { for i in 0..<5 { wanted[i] *= 0.4; wanted[i + 10] *= 0.4 }; wanted[5] = 0.5; wanted[6] = 0.6 }
        targets = wanted
        let ease = min(1, dt * 12)
        for i in 0..<15 {
            let step = (wanted[i] - joints[i]) * ease
            joints[i] += step; velocities[i] = step / dt
        }
    }
    private func look(after dt: Double, _ t: Double) {
        let busy = isWalking || playing != nil
        // An hour or so of play from a full battery; slower while it rests.
        battery = max(4, battery - dt * (busy ? 0.016 : sitting ? 0.004 : 0.007))
        cpu = (isReal ? 52 : 41) + 0.8 * sin(t / 4) + (busy ? 2 : 0)
        heat += ((isReal ? 38 : 32) + (busy ? 9 : 0) - heat) * dt / 40
    }
    func finish() {
        guard let run = playing else { return }
        yaw = demoWrap(yaw + spin); spin = 0
        playing = nil
        if falls { falls = false; fallen = true }
        if run.track.seats { sitting = true }
    }
    func perform(_ name: String, _ track: DemoTrack, _ now: Double) { finish(); playing = (name, track, now, x, y) }

    // MARK: What its body reports

    var volts: Double { 6.9 + battery / 100 * 1.35 }
    /// Its trunk: height off the floor, or null while its feet are on it, and how it leans.
    var bodyJSON: JSON {
        let a = sway / 2, b = lean / 2, c = spin / 2
        let q = [cos(a) * cos(b) * cos(c) + sin(a) * sin(b) * sin(c), sin(a) * cos(b) * cos(c) - cos(a) * sin(b) * sin(c),
                 cos(a) * sin(b) * cos(c) + sin(a) * cos(b) * sin(c), cos(a) * cos(b) * sin(c) - sin(a) * sin(b) * cos(c)]
        return .array([hop > 0.001 ? .reading(hop) : .null] + q.map(JSON.reading))
    }
    func depth() -> [Double?] { zones().map(\.mm) }
    /// What each zone of the distance sensor hits: how far away it is, and where in the camera picture.
    func zones() -> [(mm: Double?, at: (x: Double, y: Double)?)] {
        let view = DemoMap.view, eye = DemoEye(self)
        var out: [(Double?, (x: Double, y: Double)?)] = []
        for row in 0..<8 {
            let down = head.nod + head.neck + ((Double(row) + 0.5) / 8 - 0.5) * view
            for col in 0..<8 {
                let side = yaw + head.look - ((Double(col) + 0.5) / 8 - 0.5) * view, dz = -sin(down)
                var (far, _) = room.hit(x, y, Self.lens, cos(down) * cos(side), cos(down) * sin(side), dz, far: DemoMap.reach)
                if dz < -1e-6 { far = min(far, -Self.lens / dz) }
                guard far < DemoMap.reach else { out.append((nil, nil)); continue }
                let spot = eye.spot(x + far * cos(down) * cos(side), y + far * cos(down) * sin(side), Self.lens + far * dz, size: 0)
                out.append(((far * 1000 * (1 + Double.random(in: -0.01...0.01, using: &random))).rounded(), spot.map { ($0.x, $0.y) }))
            }
        }
        return out
    }
}

struct DemoGame { var alone: Bool; var since: Double; var kicks = 0; var kickAt = -Double.infinity; var phase = "" }

/// A move a duck has learned, with the motion that goes with it.
struct DemoMove {
    var move: Move
    var track: DemoTrack
    var seated = false
    var json: JSON {
        ["name": .string(move.name), "label": .string(move.label), "seconds": .number(move.seconds), "about": .string(move.about), "source": .string(move.source),
         "trusted": .bool(move.trusted), "travel": .number(move.travel), "height": .number(move.height), "tipped": .bool(move.tipped)]
    }
}
