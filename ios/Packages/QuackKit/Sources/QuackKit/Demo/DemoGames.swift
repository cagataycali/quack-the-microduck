import Foundation

/// What a duck does in a game: where it wants to walk, and where it looks. After the dashboard's `playroom.py`.
extension DemoDuck {
    func play(_ now: Double, _ dt: Double, able: Bool) -> DemoTwist? {
        roll(now, dt)
        guard !games.isEmpty else { return nil }
        var wish: DemoTwist?, at: (x: Double, y: Double)?
        if let game = games[.ball], game.alone { wish = chase(now, game); at = ball } else if games[.laser] != nil {
            let (ahead, left) = toward(dot.x, dot.y)
            wish = go(ahead, left, stop: 0.2); at = dot
        } else if games[.follow] != nil {
            let (ahead, left) = toward(friend.x, friend.y)
            wish = go(ahead, left, stop: 0.7, pace: 0.24); at = friend
        } else if games[.solo] != nil {
            wish = stroll(now)
            gaze.look += (0.5 * sin(now * 0.7) - gaze.look) * min(1, dt * 6); gaze.nod += (0.12 * sin(now * 0.43) - gaze.nod) * min(1, dt * 6)
        }
        if let at {
            let (ahead, left) = toward(at.x, at.y), ease = min(1, dt * 6), up = games[.follow] != nil ? -0.35 : atan2(0.17, max(0.15, hypot(ahead, left)))
            gaze.look += (max(-1.2, min(1.2, atan2(left, ahead))) - gaze.look) * ease; gaze.nod += (up - gaze.nod) * ease
        }
        return able ? wish : nil
    }
    func toward(_ px: Double, _ py: Double) -> (ahead: Double, left: Double) {
        let dx = px - x, dy = py - y
        return (cos(yaw) * dx + sin(yaw) * dy, cos(yaw) * dy - sin(yaw) * dx)
    }
    private func go(_ ahead: Double, _ left: Double, stop: Double, pace: Double = 0.16) -> DemoTwist {
        let bearing = atan2(left, ahead), turn = max(-0.9, min(0.9, 2.2 * bearing))
        let speed = max(0, min(pace, 1.2 * (hypot(ahead, left) - stop))) * pow(max(0, cos(bearing)), 3)
        return DemoTwist(x: speed, y: 0, turn: abs(bearing) > 0.04 && (speed > 0 || abs(bearing) > 0.2) ? turn : 0)
    }
    private func chase(_ now: Double, _ game: DemoGame) -> DemoTwist {
        let (ahead, left) = toward(ball.x, ball.y), near = hypot(ahead, left)
        var game = game
        defer { games[.ball] = game }
        if now - game.kickAt < 1 { game.phase = "kicking"; return DemoTwist() }
        if near < 0.17, abs(atan2(left, ahead)) < 0.25 {
            let aim = yaw + Double.random(in: -0.3...0.3, using: &random)
            ballSpeed = (0.95 * cos(aim), 0.95 * sin(aim))
            game.kickAt = now; game.kicks += 1; game.phase = "kicking"
            return DemoTwist()
        }
        game.phase = near > 0.35 ? "approaching" : "lining up"
        return go(ahead, left, stop: 0.12)
    }
    private func stroll(_ now: Double) -> DemoTwist {
        guard now >= restUntil else { return DemoTwist() }
        if target == nil || !room.clear(x, y, target!.x, target!.y, Self.half) { target = somewhere() }
        guard let target else { return DemoTwist(x: 0, y: 0, turn: 0.6) }
        let (ahead, left) = toward(target.x, target.y)
        if hypot(ahead, left) < 0.12 { self.target = nil; restUntil = now + Double.random(in: 1.5...4, using: &random) }
        return go(ahead, left, stop: 0, pace: 0.14)
    }
    /// A free spot it can walk to in a straight line.
    func somewhere(within far: Double = 1.6) -> (x: Double, y: Double)? {
        for _ in 0..<24 {
            let way = Double.random(in: -Double.pi...Double.pi, using: &random), r = Double.random(in: 0.4...far, using: &random)
            let spot = (x: x + r * cos(way), y: y + r * sin(way))
            if room.clear(x, y, spot.x, spot.y) { return spot }
        }
        return nil
    }
    /// The ball, the laser dot and the person to follow move by themselves.
    private func roll(_ now: Double, _ dt: Double) {
        let (dx, dy) = (ball.x - x, ball.y - y), gap = max(1e-6, hypot(dx, dy))
        if gap < 0.105, isWalking {
            let push = max(0.12, 1.4 * hypot(pace.x, pace.y))
            ballSpeed = (dx / gap * push, dy / gap * push)
        }
        if ballSpeed.x != 0 || ballSpeed.y != 0 {
            let drag = exp(-0.9 * dt)
            ballSpeed = (abs(ballSpeed.x) > 0.004 ? ballSpeed.x * drag : 0, abs(ballSpeed.y) > 0.004 ? ballSpeed.y * drag : 0)
            let nx = ball.x + ballSpeed.x * dt, ny = ball.y + ballSpeed.y * dt
            if room.free(nx, ball.y, 0.035) { ball.x = nx } else { ballSpeed.x *= -0.6 }
            if room.free(ball.x, ny, 0.035) { ball.y = ny } else { ballSpeed.y *= -0.6 }
        }
        if !isReal || games[.laser] != nil { wander(&dot, 0.11 * dt) }
        if games[.follow] != nil { wander(&friend, 0.16 * dt) }
    }
    private func wander(_ at: inout (x: Double, y: Double), _ step: Double) {
        let away = hypot(dotGoal.x - at.x, dotGoal.y - at.y)
        if away < 0.05 || !room.clear(at.x, at.y, dotGoal.x, dotGoal.y, 0.06) {
            for _ in 0..<12 {
                let way = Double.random(in: -Double.pi...Double.pi, using: &random), r = Double.random(in: 0.4...1.2, using: &random)
                let spot = (x: at.x + r * cos(way), y: at.y + r * sin(way))
                if room.clear(at.x, at.y, spot.x, spot.y, 0.12) { dotGoal = spot; return }
            }
        } else { at.x += (dotGoal.x - at.x) / away * step; at.y += (dotGoal.y - at.y) / away * step }
    }
    func thereminBeak(_ t: Double) -> Double { games[.theremin] == nil ? 0 : (0.34 - hand(t)) / 0.26 }
    private func hand(_ t: Double) -> Double { 0.21 + 0.13 * sin(t * 1.1) * sin(t * 0.37) }

    /// What the dashboard says about running games, for the picture and the map.
    /// The same games in the robot's own words, for the telemetry screen.
    func gamesJSON(_ t: Double) -> [String: JSON] {
        var told: [String: JSON] = [:]
        let eye = DemoEye(self), camera: JSON = isReal ? "on" : "simulated"
        func seen(_ at: (x: Double, y: Double), _ z: Double, _ size: Double) -> JSON {
            guard let spot = eye.spot(at.x, at.y, z, size: size) else { return ["seen": false] }
            return ["seen": true, "px": .readings([spot.x * 640, spot.y * 480]), "frame": [640, 480], "radius_px": .reading(spot.r * 640)]
        }
        func target(_ at: (x: Double, y: Double)) -> JSON { let to = toward(at.x, at.y); return .readings([to.ahead, to.left]) }
        if let game = games[.ball] {
            told["soccer"] = game.alone ? ["autonomous": true, "phase": .string(game.phase), "camera": camera, "ball": seen(ball, 0.03, 0.03), "target_m": target(ball), "kicks": .number(Double(game.kicks))]
                : ["autonomous": false, "phase": "manual", "camera": "off", "kicks": 0]
        }
        if games[.laser] != nil { told["laser"] = ["camera": camera, "dot": seen(dot, 0.002, 0.004), "target_m": target(dot)] }
        if games[.theremin] != nil {
            let beak = thereminBeak(t)
            told["theremin"] = ["hand_range_m": .reading(hand(t)), "note_hz": .number((2200 * pow(2, 2 * beak)).rounded() / 10), "mouth": .reading(beak), "sensor": .string(isReal ? "tof" : "simulated hand")]
        }
        return told
    }
    func playJSON(_ t: Double) -> JSON {
        var told: [String: JSON] = [:]
        func aim(_ at: (x: Double, y: Double)) -> JSON { let to = toward(at.x, at.y); return .array([.number((to.ahead * 100).rounded() / 100), .number((to.left * 100).rounded() / 100)]) }
        let camera: JSON = isReal ? "on" : "simulated"
        if let game = games[.ball] {
            let spot = game.alone ? DemoEye(self).spot(ball.x, ball.y, 0.03, size: 0.03) : nil
            told["ball"] = ["alone": .bool(game.alone), "phase": .string(game.alone ? game.phase : "manual"), "at": spot.map { .readings([$0.x, $0.y]) } ?? .null,
                            "r": .maybe(spot?.r), "target": game.alone ? aim(ball) : .null, "kicks": .number(Double(game.kicks)), "camera": game.alone ? camera : "off"]
        }
        if games[.laser] != nil {
            told["laser"] = ["at": DemoEye(self).spot(dot.x, dot.y, 0.002, size: 0.004).map { .readings([$0.x, $0.y]) } ?? .null, "target": aim(dot), "camera": camera]
        }
        if games[.theremin] != nil {
            told["theremin"] = ["hz": .number((2200 * pow(2, 2 * thereminBeak(t))).rounded() / 10), "hand": .reading(hand(t)), "note": .string(isReal ? "head distance sensor" : "simulated hand")]
        }
        if games[.solo] != nil { told["solo"] = [:] }
        if games[.follow] != nil { told["follow"] = ["target": aim(friend), "what": "person", "camera": camera] }
        return .object(told)
    }
}

/// The duck's camera as geometry: where a point of the room lands in its picture.
struct DemoEye {
    static let tangent = tan(65.0 / 2 * .pi / 180), aspect = 4.0 / 3
    let x: Double, y: Double, z: Double
    private let ahead: (Double, Double, Double), left: (Double, Double, Double), up: (Double, Double, Double)

    init(_ duck: DemoDuck) {
        // Its steps show in the picture, a little.
        let lens = DemoDuck.lens - 0.09 * duck.seat - 0.03 * duck.crouch + duck.hop + (duck.isWalking ? 0.004 * sin(duck.phase * 2) : 0)
        self.init(x: duck.x, y: duck.y, yaw: duck.yaw + duck.head.look + duck.spin, down: duck.head.nod + duck.head.neck * 0.5 + duck.lean, tilt: duck.head.tilt, lens: lens)
    }
    init(x: Double, y: Double, yaw way: Double, down: Double = 0, tilt: Double = 0, lens: Double = DemoDuck.lens) {
        z = lens; self.x = x + 0.05 * cos(way); self.y = y + 0.05 * sin(way)
        ahead = (cos(down) * cos(way), cos(down) * sin(way), -sin(down))
        let l = (-sin(way), cos(way), 0.0), u = (sin(down) * cos(way), sin(down) * sin(way), cos(down))
        left = (cos(tilt) * l.0 + sin(tilt) * u.0, cos(tilt) * l.1 + sin(tilt) * u.1, cos(tilt) * l.2 + sin(tilt) * u.2)
        up = (cos(tilt) * u.0 - sin(tilt) * l.0, cos(tilt) * u.1 - sin(tilt) * l.1, cos(tilt) * u.2 - sin(tilt) * l.2)
    }
    /// How far ahead, left and up a point is, seen from the camera.
    func see(_ px: Double, _ py: Double, _ pz: Double) -> (ahead: Double, left: Double, up: Double) {
        let dx = px - x, dy = py - y, dz = pz - z
        return (dx * ahead.0 + dy * ahead.1 + dz * ahead.2, dx * left.0 + dy * left.1 + dz * left.2, dx * up.0 + dy * up.1 + dz * up.2)
    }
    /// 0…1 across and down the picture. Only for points ahead of the camera.
    static func picture(_ p: (ahead: Double, left: Double, up: Double)) -> (x: Double, y: Double) {
        (0.5 - p.left / p.ahead / tangent / aspect / 2, 0.5 - p.up / p.ahead / tangent / 2)
    }
    func spot(_ px: Double, _ py: Double, _ pz: Double, size: Double) -> (x: Double, y: Double, r: Double)? {
        let p = see(px, py, pz)
        guard p.ahead > 0.05 else { return nil }
        let at = Self.picture(p)
        guard (0...1).contains(at.x), (0...1).contains(at.y) else { return nil }
        return (at.x, at.y, size / p.ahead / Self.tangent / Self.aspect / 2)
    }
}
