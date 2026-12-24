import Foundation

/// The demo's agent: it understands simple requests, does them with the same tools as the real one, and answers in its own words.
extension DemoWorld {
    func chat(_ request: DemoRequest, _ tell: @escaping (JSON) -> Void) async throws {
        open()
        let text = request.body["message"].string ?? ""
        guard !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { throw DemoRefused("Invalid request", status: 422) }
        store.add("operator", "user", text)
        take(chip: text)
        agents.chatting += 1; defer { agents.chatting -= 1 }
        let turn = DemoTurn(source: "chat", model: preferences.model, prompt: text, group: random.key("group"))
        let talk = DemoTalk("chat", peers[request.body["peer"].string ?? ""], turn) { tell(DemoStore.json($0)) }
        var row: Int?
        /// Also what was said before the person took the question back.
        func kept() -> JSON {
            if row == nil, !talk.parts.isEmpty { row = store.add("agent", "reply", talk.text.isEmpty ? "Stopped" : talk.text, parts: talk.parts).id; answered(turn, talk.text) }
            return row.map { .number(Double($0)) } ?? .null
        }
        defer { _ = kept() }
        if request.body["picture"] == true, let d = eyes(talk).duck { talk.show(.pictures([await keep(d)])) }
        try await Task.sleep(for: .milliseconds(450))
        try await answer(talk, text)
        try await suggest(talk, after: text)
        tell(["type": "done", "id": kept()])
    }

    /// The ducks a message is about: the ones it names, or the ones on the person's screen.
    func targets(_ talk: DemoTalk, _ mind: DemoMind) -> [DemoDuck] {
        if mind.everyone { return ducks }
        let named = ducks.filter { mind.ducks.contains($0.name) }
        if !named.isEmpty { return named }
        if let one = talk.duck { return [one] }
        let chosen = ducks.filter { talk.peer?.selected.contains($0.id) == true }
        return chosen.isEmpty ? ducks : chosen
    }
    /// The duck to look through, and why it is not the one that was asked.
    private func eyes(_ talk: DemoTalk, _ asked: [DemoDuck]? = nil) -> (duck: DemoDuck?, why: String) {
        let asked = asked ?? targets(talk, DemoMind("", flock: [], faces: [:], words: [:]) { _ in false })
        if let one = asked.first(where: { $0.isReal && $0.online }) { return (one, "") }
        let other = ducks.first { $0.isReal && $0.online }
        return (other, other.map { "\(DemoMind.list(asked.map(\.name))) \(asked.count == 1 ? "is" : "are") simulated and \(asked.count == 1 ? "has" : "have") no camera, so I looked through \($0.name)'s. " } ?? "")
    }

    func mind(_ text: String) -> DemoMind {
        DemoMind(text, flock: ducks.map(\.name), faces: content.faces, words: content.json["words"], moves: content.library.compactMap { $0["label"].string }) { word in ducks.contains { DemoStep.find(word, in: $0.moves) != nil } }
    }
    func answer(_ talk: DemoTalk, _ text: String) async throws {
        let mind = mind(text)
        let who = targets(talk, mind), names = DemoMind.list(who.map(\.name))
        switch mind.wish {
        case .stop:
            let all = mind.ducks.isEmpty ? ducks : who
            let done = try await use(talk, "stop", [:], on: all) { [self] d in stop(d, "agent") }
            try await say(talk, "Stopped. \(DemoMind.list(done.map(\.duck.name))) \(done.count == 1 ? "stands" : "stand") still now.")
        case .talk(let about): try await small(talk, about, who)
        case .lost: try await small(talk, "lost", who)
        case .status(let warm):
            let all = mind.ducks.isEmpty && talk.duck == nil ? ducks : who
            try await use(talk, "status", [:], on: all) { [self] d in statusText(d) }
            try await say(talk, feeling(all, warm))
        case .lifetime:
            let d = who.first(where: \.isReal) ?? who[0], life = (d.isReal ? care(d).answers["robot.vetbook"] : nil)?["life"] ?? [:]
            let far = (life["distance_m"].double ?? 0) + d.walked, hours = (life["walking_s"].double ?? 0) / 3600, boots = Int(life["boots"].double ?? 1)
            let km = far >= 1000 ? String(format: "%.1f km", far / 1000) : String(format: "%.1f m", far)
            try await use(talk, "report", ["topic": "lifetime"], on: [d]) { _ in "\(km) walked in \(String(format: "%.1f", hours)) h, started \(boots) times" }
            try await say(talk, d.isReal ? "\(d.name) has walked \(km) so far. That is \(Int(hours.rounded())) hours on small feet." : "\(d.name) has walked \(km) since the demo was opened. A simulated duck starts young every time.")
        case .look(let what): try await look(talk, what, who)
        case .seen(let what): try await seen(talk, what, who)
        case .places:
            let all = who.count == 1 ? who : [who.first { $0.isReal } ?? who[0]]
            let d = all[0], near = d.places.min { hypot($0.x - d.x, $0.y - d.y) < hypot($1.x - d.x, $1.y - d.y) }
            try await use(talk, "map", [:], on: all) { "\($0.name): \($0.map.stops.count) stops, \($0.places.count) places" }
            try await say(talk, "\(d.name) is \(near.map { hypot($0.x - d.x, $0.y - d.y) < 0.3 ? "at the \($0.name)" : "near the \($0.name)" } ?? "in the room"). Its places are \(DemoMind.list(d.places.map(\.name))). Say “go to the \(d.places.last?.name ?? "start")” and it walks there.")
        case .go(let place):
            // Only one of them may know the place.
            let knows = who.filter { d in d.places.contains { $0.name.lowercased() == place } || d.sightings.contains { place.contains($0.label) || DemoMind.thing(place) == $0.label } }
            let all = knows.isEmpty ? who.count == 1 ? who : [who.first { $0.isReal } ?? who[0]] : knows, spot = knows.first.map { d in d.places.contains { $0.name.lowercased() == place } ? place : DemoMind.thing(place) } ?? place
            if !knows.isEmpty { try await say(talk, "\(DemoMind.list(all.map(\.name))) \(all.count == 1 ? "knows" : "know") the way.") }
            try await report(talk, try await perform(talk, ["go to \(spot)"], on: all, tool: "go_to", input: ["place": .string(spot)]), ["go to \(spot)"])
        case .explore: try await report(talk, try await perform(talk, ["explore"], on: who, tool: "explore", input: ["places": 1]), ["explore"])
        case .steps(let steps): try await report(talk, try await perform(talk, steps, on: who), steps)
        case .trick:
            let options = content.json["tricks"].array?.compactMap { $0.array?.compactMap(\.string) } ?? [], pick = options.randomElement(using: &random) ?? ["chirp"]
            // Every duck shows what it knows itself.
            let known = pick.filter { step in who.allSatisfy { d in (try? DemoStep.read(step, faces: content.faces))?.kind != .move || DemoStep.find(step, in: d.moves)?.move.trusted == true } }
            try await say(talk, "Watch this.")
            try await report(talk, try await perform(talk, known, on: who), known)
        case .play(nil):
            let done = try await use(talk, "play", ["game": "", "on": false], on: who) { [self] d in d.games.isEmpty ? "No game is running" : try command(talk, d) { $0.action = "play"; $0.on = false } }
            try await say(talk, done.allSatisfy { $0.text == "No game is running" } ? "No game is running." : "The game is over. That was fun.")
        case .play(let game?):
            let done = try await use(talk, game == .solo ? "wander" : "play", game == .solo ? ["on": true] : ["game": .string(game.rawValue), "on": true], on: who) { [self] d in try command(talk, d) { $0.action = "play"; $0.name = game.rawValue; $0.on = true; $0.alone = true } }
            let does = [GameName.ball: "looks for the ball", .laser: "hunts the laser dot", .solo: "wanders around alone", .theremin: "sings higher when your hand comes closer", .follow: "follows the person it sees"][game] ?? "plays"
            try await outcome(talk, done, "\(DemoMind.list(done.filter(\.ok).map(\.duck.name))) \(done.filter(\.ok).count == 1 ? does : does.replacingOccurrences(of: "^(\\w+?)s ", with: "$1 ", options: .regularExpression)) now. Say “stop playing” when it is enough.")
        case .photo:
            let d = eyes(talk, who).duck ?? who[0]
            let done = try await use(talk, "photo", [:], on: [d]) { [self] d in try command(talk, d) { $0.action = "photo" } }
            try await outcome(talk, done, "Click. The photo is on \(d.name). You find it under Care, Photos.")
        case .volume(let v):
            let done = try await use(talk, "volume", ["percent": .number(Double(v))], on: who) { [self] d in try command(talk, d) { $0.action = "volume"; $0.level = Double(v) / 100 } }
            try await outcome(talk, done, "The volume is at \(v)% now.")
        case .up:
            guard who.contains(where: { $0.isReal && ($0.fallen || !$0.started || $0.limp) }) else { return try await report(talk, try await perform(talk, ["stand"], on: who), ["stand"]) }
            let done = try await use(talk, "get_up", [:], on: who) { [self] d in try getUp(d, talk.peer) }
            try await outcome(talk, done, DemoMind.list(done.filter(\.ok).map(\.text)) + ".")
        case .remember(let note):
            let fact = note.trimmingCharacters(in: CharacterSet(charactersIn: " .!")), old = store.notes.contains { $0.text.lowercased() == fact.lowercased() }
            try await use(talk, "remember", ["note": .string(fact)]) {
                if old { return ("Already remembered", []) }
                store.notes.append(Note(id: (store.notes.map(\.id).max() ?? 0) + 1, ts: Date().timeIntervalSince1970, text: fact.prefix(1).uppercased() + fact.dropFirst()))
                return ("Remembered: \(fact)", [])
            }
            try await say(talk, old ? "I already know that." : "I will remember that. You can read and change my notes under Agents.")
        case .recall(let about):
            let wanted = DemoStep.words(about), found = store.notes.filter { wanted.isEmpty || !wanted.isDisjoint(with: DemoStep.words($0.text)) }
            try await use(talk, "recall", ["query": .string(about)]) { ("\(found.count) notes", []) }
            try await say(talk, found.isEmpty ? "I have no note about that." : (about.isEmpty ? "This is what I know:\n" : "I remember this:\n") + found.suffix(6).map { "- \($0.text)" }.joined(separator: "\n"))
        case .forgetNote(let about):
            let wanted = DemoStep.words(about), n = store.notes.firstIndex { !wanted.isEmpty && wanted.isSubset(of: DemoStep.words($0.text)) }
            guard let n else { return try await say(talk, "I have no note about that.") }
            let note = store.notes[n]
            try await use(talk, "forget", ["note_id": .number(Double(note.id))]) { store.notes.removeAll { $0.id == note.id }; return ("Forgot note \(note.id)", []) }
            try await say(talk, "Forgotten: “\(note.text)”")
        case .find(let query):
            let found = findMoves(query).filter { ($0["problem"].string ?? "").isEmpty }.prefix(12)
            try await use(talk, "find_moves", ["query": .string(query)]) { (query.isEmpty ? "\(found.count) moves" : "\(found.count) for “\(query)”", []) }
            let best = found.prefix(3).map { "- **\($0["label"].string ?? "")**: \($0["about"].string ?? "")" }.joined(separator: "\n")
            try await say(talk, found.isEmpty ? "I found no move like “\(query)”. Try another word, such as hop or bow." : "I found \(found.count) move\(found.count == 1 ? "" : "s"):\n\(best)\n\nSay “learn \(found.first?["label"].string?.lowercased() ?? "it")” and I teach it.")
        case .learn(let what):
            let new = findMoves(what).filter { m in (m["problem"].string ?? "").isEmpty && (!what.isEmpty || !who[0].moves.contains { $0.move.name == m["name"].string }) }
            guard let move = new.first else { return try await say(talk, "I found no move called “\(what)”. Say “find moves” to see what there is.") }
            try await say(talk, "\(move["label"].string ?? "") looks right. It is rehearsed first.")
            let done = try await use(talk, "learn_move", ["policy": move["id"]], on: who) { [self] d in
                if !preferences.moves { throw DemoRefused("Agent walking and moves are off. Turn them on in Settings.") }
                try await Task.sleep(for: .seconds(2.4))
                return try learn(d, move, actor: "agent")
            }
            try await outcome(talk, done, "\(DemoMind.list(done.filter(\.ok).map(\.duck.name))) can do the \(move["label"].string?.lowercased() ?? "move") now. Ask for it by its name.")
        case .forgetMove(let what):
            let done = try await use(talk, "forget_move", ["move": .string(what)], on: who) { [self] d in
                guard let known = DemoStep.find(what, in: d.moves), let at = d.moves.firstIndex(where: { $0.move.name == known.move.name }) else { throw DemoRefused("\(d.name) does not know \(what)") }
                d.moves.remove(at: at)
                note("agent", "learn", "Forgot \(known.move.label)", d)
                return "\(d.name) forgot \(known.move.name)"
            }
            try await outcome(talk, done, "\(names) forgot it. It is still in the library.")
        }
    }

    // MARK: Words

    /// An answer without a tool, from demo.json.
    private func small(_ talk: DemoTalk, _ about: String, _ who: [DemoDuck]) async throws {
        if about == "hello", preferences.gestures, talk.channel != "voice" {
            let free = who.filter { !$0.control.off && $0.control.show == nil && $0.games.isEmpty }
            if !free.isEmpty { try await use(talk, "sound", ["sound": "greet"], on: free) { [self] d in try command(talk, d) { $0.action = "sound"; $0.name = "greet"; $0.on = true } } }
        }
        let options = content.json["talk"][about].array?.compactMap(\.string) ?? []
        try await say(talk, (options.randomElement(using: &random) ?? "Quack.").replacingOccurrences(of: "{ducks}", with: DemoMind.list(ducks.map(\.name))).replacingOccurrences(of: "{duck}", with: who.first?.name ?? ""))
    }
    /// What worked in the agent's words, and what did not in the dashboard's.
    private func outcome(_ talk: DemoTalk, _ all: Outcomes, _ good: String) async throws {
        let off = all.filter { !$0.ok && $0.text == Self.motionOff }.map(\.duck.name), other = all.filter { !$0.ok && $0.text != Self.motionOff }
        var said = all.contains(where: \.ok) ? [good] : []
        if !off.isEmpty { said.append("\(DemoMind.list(off)) \(off.count == 1 ? "waits" : "wait"): switch motion on first, then I can move \(off.count == 1 ? "it" : "them") too.") }
        said += other.map { $0.text.contains($0.duck.name) || all.count == 1 ? $0.text : "\($0.duck.name): \($0.text)" }.map { $0.hasSuffix(".") ? $0 : $0 + "." }
        try await say(talk, said.joined(separator: " "))
    }
    private func report(_ talk: DemoTalk, _ all: Outcomes, _ steps: [String]) async throws {
        let done = all.filter(\.ok), d = done.first?.duck
        let words = steps.compactMap { text -> String? in
            guard var step = d.flatMap({ d in DemoStep.find(text, in: d.moves).map { DemoStep(kind: .move, label: $0.move.label.lowercased(), name: $0.move.name) } }) ?? (try? DemoStep.read(text, faces: content.faces)) else { return nil }
            if step.kind == .go, step.name.isEmpty == false { step.name = step.name.lowercased() }
            return DemoMind.done(step)
        }
        // A trip has more to tell than that it is over.
        let trip = steps.count == 1 && done.count == 1 ? done[0].text.components(separatedBy: ". ").dropFirst().joined(separator: ". ") : ""
        try await outcome(talk, all, "\(DemoMind.list(done.map(\.duck.name))) \(words.isEmpty ? "is done" : DemoMind.list(words)).\(trip.isEmpty || trip.count > 90 ? "" : " \(trip)\(trip.hasSuffix(".") ? "" : ".")")")
    }

    private func feeling(_ all: [DemoDuck], _ warm: Bool) -> String {
        let here = all.filter(\.online), away = all.filter { !$0.online }.map { "\($0.name) is offline." }
        guard !here.isEmpty else { return away.joined(separator: " ") }
        func percent(_ d: DemoDuck) -> Int { Int(d.battery.rounded()) }
        var said: [String]
        if warm { said = here.map { "\($0.name)'s warmest motor has \(Int($0.heat.rounded()))°." } + (here.allSatisfy { $0.heat < 60 } ? ["That is comfortable."] : ["Time for a rest."]) }
        else if here.count == 1 { said = ["\(here[0].name) has \(percent(here[0]))% battery and is \(here[0].sitting ? "sitting" : here[0].isWalking ? "walking" : here[0].fallen ? "lying on the floor" : "standing")."] }
        else { said = [DemoMind.list(here.enumerated().map { "\($0.element.name) \($0.offset == 0 ? "has \(percent($0.element))% battery" : "\(percent($0.element))%")" }) + "."] }
        let low = here.filter { $0.battery < 20 }.map(\.name), trouble = here.compactMap { d in blocked(d).map { "\(d.name): \($0)." } }
        if !low.isEmpty { said.append("\(DemoMind.list(low)) should charge soon.") } else if !warm, trouble.isEmpty { said.append(here.count == 1 ? "It feels fine." : "They all feel fine.") }
        return (said + trouble + away).joined(separator: " ")
    }

    // MARK: Seeing

    private func look(_ talk: DemoTalk, _ what: String, _ who: [DemoDuck]) async throws {
        let (duck, why) = eyes(talk, who)
        var found: [Seen] = []
        let (ok, text) = try await use(talk, "camera", ["name": .string((duck ?? who[0]).name)]) {
            guard preferences.camera else { throw DemoRefused("Agent camera access is off. Turn it on in Settings.") }
            guard let duck else { throw DemoRefused(who.allSatisfy { !$0.isReal } ? "A simulated duck has no camera" : "No fresh camera frame") }
            let picture = await keep(duck)
            found = shot(duck).things(at: now - began).map(\.seen)
            return ("One picture from \(duck.name)", [picture])
        }
        guard ok, let duck else { return try await say(talk, text.hasSuffix(".") ? text : text + ".") }
        if what.isEmpty { return try await say(talk, why + Self.view(found)) }
        if let one = found.first(where: { $0.label == what || what.contains($0.label) }) { return try await say(talk, why + "Yes. I see \(Self.a(one.label)) \(Self.side(one)).") }
        let last = duck.sightings.filter { $0.label == what || what.contains($0.label) }.max { $0.last < $1.last }
        try await say(talk, why + "No, not from here. " + (last.map { "\(duck.name) last saw \(Self.a($0.label)) \(near($0.x, $0.y, duck)), \(Self.ago($0.last))." } ?? Self.view(found)))
    }
    private func seen(_ talk: DemoTalk, _ what: String, _ who: [DemoDuck]) async throws {
        let d = eyes(talk, who).duck ?? ducks.first(where: \.isReal) ?? who[0], last = d.sightings.filter { $0.label == what }.max { $0.last < $1.last }
        try await use(talk, "sightings", ["what": .string(what)], on: [d]) { d in last.map { "\(d.name) saw: \($0.label) at (\(String(format: "%.2f, %.2f", $0.x, $0.y))), \(Self.ago($0.last))" } ?? "\(d.name) has not seen \(what) yet." }
        try await say(talk, last.map { "\(d.name) saw \(Self.a(what)) \(near($0.x, $0.y, d)), \(Self.ago($0.last)). Say “go to the \(what)” and it walks there." } ?? "\(d.name) has not seen \(Self.a(what)) yet.")
    }
    private func near(_ x: Double, _ y: Double, _ d: DemoDuck) -> String { d.places.min { hypot($0.x - x, $0.y - y) < hypot($1.x - x, $1.y - y) }.map { "near the \($0.name)" } ?? "in the room" }
    private static func a(_ word: String) -> String { (word.first.map { "aeiou".contains($0) } == true ? "an " : "a ") + word }
    private static func side(_ one: Seen) -> String {
        guard one.box.count == 4 else { return "there" }
        let middle = (one.box[0] + one.box[2]) / 2
        return middle < 0.36 ? "on the left" : middle > 0.64 ? "on the right" : "in the middle"
    }
    /// What is in a picture, from left to right.
    static func view(_ found: [Seen]) -> String {
        guard !found.isEmpty else { return "I see the room, but nothing that I know by name." }
        var said: [String] = []
        for side in ["on the left", "in the middle", "on the right"] {
            let here = Dictionary(grouping: found.filter { Self.side($0) == side }, by: \.label).sorted { $0.key < $1.key }.map { $0.value.count > 1 ? "\($0.value.count) \($0.key == "person" ? "people" : $0.key + "s")" : a($0.key) }
            if !here.isEmpty { said.append("\(DemoMind.list(here)) \(side)") }
        }
        return "I see \(DemoMind.list(said))."
    }
}
