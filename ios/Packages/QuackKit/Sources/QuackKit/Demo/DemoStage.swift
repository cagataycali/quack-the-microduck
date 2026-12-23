import Foundation

/// Sets the demo up as if people had lived with it for a while.
extension DemoWorld {
    nonisolated static let flock: [(id: String, name: String, color: Shell, mode: Mode, battery: Double)] = [
        ("biscuit", "Biscuit", .cream, .robot, 78), ("puddle", "Puddle", .sky, .sim, 86), ("plum", "Plum", .lavender, .sim, 64)]

    func furnish(_ seed: UInt64) {
        let wall = Date().timeIntervalSince1970
        peers[itself.id] = itself
        for (n, one) in Self.flock.enumerated() {
            let d = DemoDuck(id: one.id, name: one.name, color: one.color, mode: one.mode, battery: one.battery, seed: seed &+ UInt64(n) &* 97)
            teachStarters(d)
            for json in content.library where (one.id == "puddle" && ["slow_twirl", "peekaboo"].contains(json["name"].string)) || (one.id == "biscuit" && ["puddle_hop", "heron_stand"].contains(json["name"].string)) { d.moves.insert(content.move(json), at: 0) }
            agents.thinkers[one.id] = DemoThinker(on: one.id == "plum" && !scenes.contains(.fresh), next: now + 20)
            ducks.append(d)
        }
        if let d = duck("biscuit") {
            d.host = "biscuit.local"; d.robotID = "demo-0001"; d.hasSetup = true
            d.sightings = [Sighting(label: "couch", x: -1.9, y: -0.6, last: wall - 900), Sighting(label: "cat", x: 1.02, y: -1.32, last: wall - 1300), Sighting(label: "book", x: 0.72, y: 0.92, last: wall - 1360), Sighting(label: "potted plant", x: -2.08, y: 0.76, last: wall - 1500)]
        }
        duck("puddle")?.yaw = 0.7
        if let d = duck("plum") { d.x = -0.5; d.y = 0.5; d.yaw = -0.6 }
        guard !scenes.contains(.fresh) else { agents.telegram = false; agents.telegramToken = false; return }

        agents.people = content.json["people"].array?.compactMap { try? $0.decode() } ?? []
        let rows = ((content.json["timeline"].array ?? []) + (content.json["log"].array ?? [])).sorted { ($0["ago"].double ?? 0) > ($1["ago"].double ?? 0) }
        for row in rows {
            store.add(row["actor"].string ?? "", row["kind"].string ?? "", row["text"].string ?? "", row["channel"].string ?? "chat", row["duck"].string ?? "",
                      parts: row["parts"].array?.compactMap { try? $0.decode(Part.self) } ?? [], at: wall - (row["ago"].double ?? 0) * 60)
        }
        for (key, at) in content.json["pictures"].object ?? [:] { store.scenes[key] = (at[0].double ?? 0, at[1].double ?? 0, at[2].double ?? 0) }
        store.notes = (content.json["notes"].array ?? []).enumerated().map { Note(id: $0.offset + 1, ts: wall - ($0.element["ago"].double ?? 0) * 60, text: $0.element["text"].string ?? "") }
        friends = (content.json["friends"].array ?? []).compactMap { one in
            guard var f: Friend = try? one.decode() else { return nil }
            f.expires = wall + f.expires * 60; f.seen = f.seen == 0 ? 0 : wall + f.seen * 60
            return f
        }
        if let last = store.thoughts("Plum").first { agents.thinkers["plum"]?.last = last.text; agents.thinkers["plum"]?.lastAt = last.ts }
        stage()
    }

    /// The scenes that need no screen to be there.
    private func stage() {
        guard let real = ducks.first(where: \.isReal) else { return }
        if scenes.contains(.offline) { real.online = false }
        if scenes.contains(.fallen) { real.fallen = true }
        if scenes.contains(.held) { real.pickedUp = true }
        if scenes.contains(.asleep) { real.started = false }
        if scenes.contains(.low) { real.battery = 9 }
        if scenes.contains(.sitting) { real.sitting = true; real.seat = 1 }
        if scenes.contains(.busy) { real.control.stranger = ("Another tab", false) }
        if scenes.contains(.guest) { real.control.stranger = ("Robin", true) }
        if scenes.contains(.driving) { for d in ducks where !d.isReal { d.games = [.solo: DemoGame(alone: true, since: now)] } }
    }
    /// The scenes in which this screen already has the controls.
    func dress(for peer: DemoPeer) {
        guard let real = ducks.first(where: \.isReal), !scenes.isDisjoint(with: [.armed, .playing, .wandering]), real.control.owner == nil else { return }
        real.control.owner = peer; real.control.keep = true; real.control.epoch += 1
        if scenes.contains(.playing) { real.games = [.ball: DemoGame(alone: true, since: now)] }
        if scenes.contains(.wandering) { real.games = [.solo: DemoGame(alone: true, since: now)] }
    }
}
