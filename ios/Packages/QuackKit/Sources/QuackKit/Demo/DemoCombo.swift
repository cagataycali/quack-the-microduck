import Foundation

/// Combos and trips: steps one after another, each with the same rules as a person's own command.
extension DemoWorld {
    func startCombo(_ d: DemoDuck, _ peer: DemoPeer, _ texts: [String], actor: String) throws -> String {
        let show = DemoShow(peer, try plan(d, texts, actor: actor), epoch: d.control.epoch, actor: actor)
        d.control.show = show
        note(actor, "combo", show.steps.map(\.label).joined(separator: ", "), d)
        show.turn = asking
        var command = DemoCommand("combo")
        command.steps = texts
        record(d, command, show.steps.map(\.label).joined(separator: ", "), show: show)
        if !rushed { Task { await run(show, d) } }
        return "Combo started · \(show.steps.map(\.label).joined(separator: ", "))"
    }
    /// Runs steps for an agent and says how they went once they are done.
    func combo(_ d: DemoDuck, _ peer: DemoPeer, _ texts: [String], actor: String, own: Bool = false, turn: DemoTurn? = nil) async throws -> String {
        // Something a duck does by itself makes room for what a person asks.
        if let running = d.control.show, running.own, !own { running.over = "A person asked for something else, which comes first."; for _ in 0..<30 where d.control.show === running { _ = await nextBeat() } }
        var command = DemoCommand("combo")
        command.steps = texts; command.epoch = d.control.epoch; command.stamp = real
        asking = turn; defer { asking = nil }
        _ = try perform(d, peer, command, actor: actor)
        asking = nil
        guard let show = d.control.show else { return "Finished" }
        show.own = own
        while !show.done {
            // The person took the question back.
            if Task.isCancelled { show.over = "The conversation was stopped" }
            guard await nextBeat() else { break }
        }
        if !show.problem.isEmpty { throw DemoRefused(show.problem) }
        return (["Finished " + show.steps.map(\.label).joined(separator: ", ")] + show.said).joined(separator: ". ")
    }

    func plan(_ d: DemoDuck, _ texts: [String], actor: String) throws -> [DemoStep] {
        guard !texts.isEmpty else { throw DemoRefused("Give at least one step") }
        var sitting = d.sitting, plan: [DemoStep] = []
        func seat(_ down: Bool) {
            let word = down ? "sit" : "stand"
            plan.append(DemoStep(kind: .seat, label: word, name: word, seconds: seatSeconds(d))); sitting = down
        }
        for text in texts {
            let own = d.moves.contains { $0.move.name == text }
            var step = own ? DemoStep(kind: .move, label: text, name: text) : try DemoStep.read(text, faces: content.faces)
            var seated: Bool?
            switch step.kind {
            case .seat:
                if (step.name == "sit") != sitting { seat(!sitting) }
                continue
            case .move:
                guard let known = DemoStep.find(step.name, in: d.moves) else {
                    let has = d.moves.isEmpty ? "It has not learned any moves yet." : "Its moves are \(d.moves.map(\.move.name).joined(separator: ", "))."
                    throw DemoRefused("\(d.name) has no step called “\(step.label)”. \(has) Find more under Find moves. Other steps look like \(DemoStep.examples).")
                }
                if actor != "operator", d.isReal, !known.move.trusted { throw DemoRefused("\(known.move.label) has not passed a rehearsal. Only a person can run it.") }
                step.name = known.move.name; step.label = known.move.label.lowercased(); step.seconds = known.move.seconds
                seated = known.seated
            case .drive, .pose, .go, .explore, .survey: seated = false
            default: break
            }
            if step.kind == .go, !step.name.isEmpty { step = try place(d, step) }
            if let seated, seated != sitting { seat(seated) }
            plan.append(step)
            if step.kind == .express, content.faces[step.name]?.seats == true { sitting = true }
        }
        guard !plan.isEmpty else { throw DemoRefused("\(d.name) is already \(sitting ? "sitting" : "standing")") }
        if actor != "operator", !preferences.moves, plan.contains(where: { $0.isTrip || [.move, .seat, .drive].contains($0.kind) }) {
            throw DemoRefused("Agent walking and moves are off. Turn them on in Settings.")
        }
        return plan
    }
    /// A trip to a named place, or to something it has seen.
    private func place(_ d: DemoDuck, _ step: DemoStep) throws -> DemoStep {
        let wanted = step.name.lowercased(), names = d.places.map { ($0.name.lowercased(), $0) }
        var step = step
        if let found = names.first(where: { $0.0 == wanted }) ?? names.first(where: { $0.0.contains(wanted) || wanted.contains($0.0) }) {
            step.label = "go to \(found.1.name)"; step.name = found.1.name; step.x = found.1.x; step.y = found.1.y
            return step
        }
        if let seen = d.sightings.first(where: { $0.label == wanted || wanted.contains($0.label) }) {
            step.label = "go to the \(seen.label)"; step.name = "the \(seen.label)"; step.x = seen.x; step.y = seen.y
            // It keeps a polite distance from people and animals.
            step.level = ["person", "cat", "dog"].contains(seen.label) ? 0.6 : 0.3
            return step
        }
        throw DemoRefused("\(d.name) has no place called “\(step.name)” on its map. " + (d.places.isEmpty ? "Name places on the map first." : "Its places are \(d.places.map(\.name).joined(separator: ", "))."))
    }

    func run(_ show: DemoShow, _ d: DemoDuck) async {
        do {
            for (at, step) in show.steps.enumerated() { show.at = at; try await take(step, show, d) }
        } catch {
            event(d, "combo_failed", ["step": .number(Double(show.at))])
            show.problem = "Stopped at \(show.steps[show.at].label). \((error as? DemoRefused)?.text ?? "\(error)")"
            note("system", "warning", show.problem, d)
        }
        // Somebody else may have the duck by now.
        if d.control.show === show {
            if show.steps.contains(where: { $0.kind == .pose || $0.kind == .mouth }) { level(d) }
            d.control.show = nil
        }
        show.done = true
    }
    /// Its walk ends, unless somebody else walks the duck by now.
    private func letGo(_ show: DemoShow, _ d: DemoDuck) { if d.control.show === show { release(d, show.peer) } }
    private func check(_ show: DemoShow, _ d: DemoDuck) throws {
        if !show.over.isEmpty { throw DemoRefused(show.over) }
        if d.control.epoch != show.epoch { throw DemoRefused("Controls changed") }
    }
    private func rest(_ show: DemoShow, _ d: DemoDuck, _ seconds: Double) async throws {
        let until = now + seconds
        while now < until { guard await nextBeat() else { throw DemoRefused("The dashboard was closed") }; try check(show, d) }
    }
    private func send(_ command: DemoCommand, _ show: DemoShow, _ d: DemoDuck) throws {
        var command = command
        command.epoch = show.epoch; command.stamp = real
        _ = try perform(d, show.peer, command, actor: show.actor, show: show)
    }
    private func drive(_ x: Double, _ y: Double = 0, _ turn: Double, pace: Double = 1, _ show: DemoShow, _ d: DemoDuck) async throws {
        var c = DemoCommand("drive")
        c.x = x; c.y = y; c.turn = max(-1, min(1, turn)); c.speed = max(0.03, DemoStep.top * pace)
        try send(c, show, d)
        try await rest(show, d, 0.06)
    }

    private func take(_ step: DemoStep, _ show: DemoShow, _ d: DemoDuck) async throws {
        try check(show, d)
        switch step.kind {
        case .wait: try await rest(show, d, step.seconds)
        case .go, .explore, .survey:
            defer { show.route = []; letGo(show, d) }
            let said = step.kind == .go ? try await go(step.x, step.y, step.name, short: step.name.isEmpty || step.level == 1 ? 0 : step.level, show, d)
                : step.kind == .explore ? try await explore(show, d) : try await survey(show, d)
            note(show.actor, "drive", said, d)
            show.said.append(said)
            release(d, show.peer)
            try await rest(show, d, 0.3)
        case .drive:
            defer { letGo(show, d) }
            if step.angle > 0 {
                try await turn(step.angle * step.turn, show, d)
                note(show.actor, "drive", "Turned \(Int((step.angle * 180 / .pi).rounded()))° of \(Int((step.angle * 180 / .pi).rounded()))°", d)
            } else {
                let until = now + step.seconds
                while now < until { try await drive(step.x, step.y, step.turn, show, d) }
            }
            release(d, show.peer)
            try await rest(show, d, 0.3)
        case .sound where step.name == "wheee":
            var c = DemoCommand("sound"); c.name = step.name; c.on = true
            let until = now + step.seconds
            while now < until { try send(c, show, d); try await rest(show, d, 0.15) }
        default:
            var c = DemoCommand(step.kind.rawValue)
            c.name = step.name; c.yaw = step.yaw; c.pitch = step.pitch; c.roll = step.roll; c.height = step.height; c.level = step.level; c.on = step.on
            try send(c, show, d)
            try await rest(show, d, step.seconds + 0.1)
            while d.playing != nil || d.control.effect != nil { try await rest(show, d, 0.05) }
            if d.fallen { throw DemoRefused("It has fallen over") }
        }
    }

    // MARK: Going somewhere

    private func turn(_ angle: Double, _ show: DemoShow, _ d: DemoDuck) async throws {
        var done = 0.0, last = d.yaw
        while abs(done) < abs(angle) - 0.05 {
            let left = abs(angle) - abs(done)
            try await drive(0, 0, (angle < 0 ? -1 : 1) * max(0.3, min(1, left / 0.4)), show, d)
            done += demoWrap(d.yaw - last); last = d.yaw
        }
        release(d, show.peer)
    }
    private func go(_ x: Double, _ y: Double, _ label: String, short: Double, _ show: DemoShow, _ d: DemoDuck) async throws -> String {
        let name = label.isEmpty ? String(format: "(%.2f, %.2f)", x, y) : label
        var (points, end, exact) = try DemoPlanner(d.map).route(d.x, d.y, x, y)
        let before = d.walked
        var since = now, best = Double.infinity, stuck = 0
        while let next = points.first {
            show.route = points
            let gap = hypot(next.x - d.x, next.y - d.y), left = hypot(end.x - d.x, end.y - d.y)
            if left < 0.08 || short > 0 && hypot(x - d.x, y - d.y) <= short { break }
            if points.count > 1, gap < 0.15 { points.removeFirst(); best = .infinity; since = now; continue }
            if gap < best - 0.03 { best = gap; since = now } else if now - since > 3 {
                // Something the map does not show stands there: go around it.
                stuck += 1
                guard stuck <= 3 else { throw DemoRefused("It stopped getting closer, \(String(format: "%.2f", left)) m from \(name)") }
                for _ in 0..<8 { try await drive(-1, 0, stuck.isMultiple(of: 2) ? 0.6 : -0.6, pace: 0.4, show, d) }
                (points, end, exact) = try DemoPlanner(d.map).route(d.x, d.y, x, y); best = .infinity; since = now
                continue
            }
            let bearing = demoWrap(atan2(next.y - d.y, next.x - d.x) - d.yaw)
            if abs(bearing) > 0.6 { try await drive(0, 0, (bearing < 0 ? -1 : 1) * max(0.35, min(1, abs(bearing) / 0.4)), show, d) }
            else { try await drive(1, 0, 1.6 * bearing, pace: left > 0.4 ? 0.8 : max(0.25, left / 0.5), show, d) }
        }
        release(d, show.peer)
        let missed = hypot(x - d.x, y - d.y), walked = String(format: "%.1f", d.walked - before)
        if short > 0, missed <= short + 0.1 { return "Came within \(String(format: "%.2f", missed)) m of \(name), after \(walked) m" }
        if exact { return "Arrived at \(name), \(Int((missed * 100).rounded())) cm from it, after \(walked) m" }
        return "Stopped \(String(format: "%.2f", missed)) m from \(name), as something stands there or right beside it. Walked \(walked) m"
    }
    private func survey(_ show: DemoShow, _ d: DemoDuck) async throws -> String {
        let before = d.map.stops.count
        for part in 0..<8 {
            try await rest(show, d, 1)
            if part < 7 { try await turn(.pi / 4, show, d) }
        }
        return "Looked all around. The map has \(d.map.stops.count) stops, \(d.map.stops.count - before) of them new"
    }
    private func explore(_ show: DemoShow, _ d: DemoDuck) async throws -> String {
        guard let edge = DemoPlanner(d.map).frontier(d.x, d.y, avoid: d.control.explored) else { return "Nothing left to explore that it can reach: the map has no open edges" }
        d.control.explored.append(edge)
        let went = try await go(edge.x, edge.y, String(format: "the edge of the map at (%.2f, %.2f)", edge.x, edge.y), short: 0, show, d)
        return "\(went). \(try await survey(show, d))"
    }
}
