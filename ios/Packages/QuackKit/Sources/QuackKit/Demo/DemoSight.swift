import Foundation

/// What a duck recognises in its picture, found from the room itself. Only what is really visible counts, so the boxes
/// always fit the picture.
extension DemoShot {
    /// Too small to recognise, or too far away.
    static let smallest = 0.004, farthest = 4.2

    func things(at t: Double) -> [(seen: Seen, x: Double, y: Double)] {
        var out: [(Seen, Double, Double)] = []
        for (n, thing) in room.things.enumerated() where hypot(thing.x - eye.x, thing.y - eye.y) < Self.farthest {
            var box = (x0: 1.0, y0: 1.0, x1: 0.0, y1: 0.0), asked = 0, found = 0
            for solid in room.solids where solid.thing == n {
                for p in points(of: solid) {
                    let v = eye.see(p.0, p.1, p.2)
                    asked += 1
                    guard v.ahead > 0.05 else { continue }
                    let at = DemoEye.picture(v)
                    guard (0...1).contains(at.x), (0...1).contains(at.y) else { continue }
                    // A line from the eye to this point that meets nothing else first.
                    let d = (p.0 - eye.x, p.1 - eye.y, p.2 - eye.z), hit = room.hit(eye.x, eye.y, eye.z, d.0, d.1, d.2, far: 0.98)
                    guard hit.1 == nil || hit.1?.thing == n else { continue }
                    found += 1
                    box = (min(box.x0, at.x), min(box.y0, at.y), max(box.x1, at.x), max(box.y1, at.y))
                }
            }
            guard asked > 0, Double(found) / Double(asked) > 0.12, found > 3 else { continue }
            let wide = box.x1 - box.x0, tall = box.y1 - box.y0
            guard wide * tall > Self.smallest else { continue }
            // A detector is surer of what is large and whole, and never quite sure.
            let score = min(0.94, 0.52 + 0.6 * (wide * tall).squareRoot() + 0.25 * Double(found) / Double(asked) + 0.015 * sin(t * 0.8 + Double(n)))
            out.append((Seen(label: thing.label, box: [box.x0, box.y0, box.x1, box.y1].map { (($0 * 1000).rounded()) / 1000 }, score: (score * 100).rounded() / 100), thing.x, thing.y))
        }
        return out.sorted { ($0.0.score ?? 0) > ($1.0.score ?? 0) }.prefix(6).map { (seen: $0.0, x: $0.1, y: $0.2) }
    }
    /// Points spread over the outside of a thing.
    private func points(of s: DemoSolid) -> [(Double, Double, Double)] {
        switch s.form {
        case .limb(let a, let b, let r):
            return stride(from: 0.0, through: 1, by: 0.25).flatMap { t -> [(Double, Double, Double)] in
                let p = (a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t)
                return [(p.0 - r, p.1, p.2), (p.0 + r, p.1, p.2), (p.0, p.1 - r, p.2), (p.0, p.1 + r, p.2), (p.0, p.1, p.2 + r), (p.0, p.1, max(0.005, p.2 - r))]
            }
        case .ball(let r):
            let z = (s.z0 + s.z1) / 2
            return [(s.x - r, s.y, z), (s.x + r, s.y, z), (s.x, s.y - r, z), (s.x, s.y + r, z), (s.x, s.y, z + r), (s.x, s.y, max(0.005, z - r))]
        default:
            // Slightly outside, so the thing does not hide its own corners.
            var out: [(Double, Double, Double)] = []
            for i in 0...4 { for k in 0...4 {
                let u = Double(i) / 4, z = s.z0 + (s.z1 - s.z0) * Double(k) / 4 + (k == 0 ? 0.005 : 0)
                let x = s.x0 + (s.x1 - s.x0) * u, y = s.y0 + (s.y1 - s.y0) * u
                out += [(x, s.y0 - 0.003, z), (x, s.y1 + 0.003, z), (s.x0 - 0.003, y, z), (s.x1 + 0.003, y, z)]
            } }
            return out
        }
    }
}

extension DemoWorld {
    func shot(_ d: DemoDuck) -> DemoShot { DemoShot(eye: DemoEye(d), room: d.room, ball: d.ball, dot: d.games[.laser] == nil ? nil : d.dot, tagged: true) }

    /// Recognises things a few times a second, and remembers where they are, as the dashboard does.
    func lookAround() {
        for d in ducks where d.isReal && d.online {
            let found = shot(d).things(at: now - began)
            d.sees = found.map(\.seen)
            guard preferences.camera, beats % 15 == 0 else { continue }
            let wall = Date().timeIntervalSince1970
            for one in found where (one.seen.score ?? 0) > 0.6 {
                // The same kind of thing close by is the same thing, seen once more.
                if let at = d.sightings.firstIndex(where: { $0.label == one.seen.label && hypot($0.x - one.x, $0.y - one.y) < 0.7 }) { d.sightings[at].last = wall }
                else { d.sightings.append(Sighting(label: one.seen.label, x: one.x, y: one.y, last: wall)) }
            }
        }
    }

    // MARK: Pictures

    /// A picture that belongs to a message. Those of the demo's past are drawn when somebody looks at them.
    func picture(_ key: String) async -> Data? {
        if let ready = store.pictures[key] { return ready }
        guard let from = store.scenes[key], let d = ducks.first(where: \.isReal) else { return nil }
        let shot = DemoShot(eye: DemoEye(x: from.x, y: from.y, yaw: from.yaw), room: d.room)
        let data = await Self.draw(shot, 640)
        store.pictures[key] = data
        return data
    }
    /// Takes a picture now and keeps it under a new key.
    func keep(_ d: DemoDuck) async -> Picture {
        let key = random.key(), data = await Self.draw(shot(d), 640)
        store.pictures[key] = data
        return Picture(key: key, label: d.name)
    }
    /// Drawing takes a few milliseconds, which the ducks need not wait for.
    nonisolated static func draw(_ shot: DemoShot, _ wide: Int) async -> Data { shot.jpeg(wide: wide) }

    /// Sends a picture each time the app asks for the next one, about ten a second.
    func video(_ line: DemoLine, _ id: String) async {
        guard let d = duck(id) ?? (id.isEmpty ? ducks.first : nil) else { return line.end(1013) }
        var last = -1.0
        while let frame = await line.inbox.next(within: 5) {
            guard frame == .text("next") || frame == .text("tags") else { return line.end(1008) }
            let asked = now
            // The server closes with 1013 when there is no picture.
            guard d.isReal, d.online, ducks.contains(where: { $0 === d }) else { try? await Task.sleep(for: .seconds(1.5)); return line.end(1013) }
            while now - last < 0.095 { guard await nextBeat() else { return } }
            last = now
            let picture = await Self.draw(shot(d), 640)
            if frame == .text("tags") { line.tell(DemoTags.header(at: last, waited: last - asked)) }
            line.tell(picture)
        }
        line.end(1013)
    }
}
