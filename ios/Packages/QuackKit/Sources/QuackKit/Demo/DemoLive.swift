import Foundation

/// A live session: the Thinker looks and listens through this phone, and answers with an expression and a line. It has no
/// model, so its lines never pretend to know what is in the picture.
extension DemoWorld {
    private final class Session {
        /// Pictures with sound that came so far, and when the last one did.
        var packets = 0, last = 0.0
        var confirmed: Set<String> = [], problem = ""
    }
    // Four packets a second, each with a quarter of a second of sound at 16 kHz. A turn looks at the last four seconds.
    private static let perSecond = 4, sound = 8000, seen = 16, picture = 256 << 10

    func thinker(_ line: DemoLine) async {
        func end(_ why: String) { line.tell(["type": "end", "text": .string(why)]) }
        guard case .text(let text)? = await line.inbox.next(within: 5) else { return end("The panel stopped sending media. Check the selected devices and connection.") }
        let start = JSON(parsing: Data(text.utf8)) ?? .null
        guard Set((start.object ?? [:]).keys) == ["peer", "duck", "epoch", "seconds"], let id = start["peer"].string, let epoch = start["epoch"].int, let seconds = start["seconds"].int, LiveSessionStart.paces.contains(seconds),
              let duckID = start["duck"].string, !duckID.isEmpty else { return end("Check the selected duck and timing.") }
        guard let d = duck(duckID) else { return end("That duck is not on this dashboard") }
        let peer = peers[id]
        func problem() -> String? {
            guard let peer, peers[id] === peer else { return "Dashboard reconnected. Start live interaction again." }
            if !watches { return "Select GPT-6.3 Astra in Settings and start again." }
            if agents.thinkers[d.id]?.gestures != true || d.isReal && !preferences.gestures { return "Allow gestures before starting live interaction." }
            if !ducks.contains(where: { $0 === d }) || d.control.epoch != epoch || !armed(d, peer) { return "Controls changed or expired. Start again when ready." }
            if d.control.driver != nil || !d.games.isEmpty { return "End other actions before starting live interaction." }
            if let why = blocked(d) { return why }
            return d.isReal && (!preferences.camera || !d.online) ? "Allow camera access and wait for a fresh duck camera feed." : nil
        }
        if let t = agents.thinkers[d.id], !t.live.isEmpty || t.thinking || t.senses { return end("The thinker is already in use.") }
        if let why = problem() { return end(why) }
        if d.control.show != nil { return end("Wait for the current action to finish.") }
        agents.thinkers[d.id, default: DemoThinker()].live = d.id
        defer { agents.thinkers[d.id]?.live = "" }
        line.tell(["type": "ready", "fps": .number(Double(Self.perSecond)), "rate": 16000, "seconds": 4, "chunk_bytes": 32768, "jpeg_bytes": .number(Double(Self.picture)), "microphone": d.isReal ? "duck" : "browser"])

        let session = Session(), reading = Task { await watch(line, session, simulated: !d.isReal) }
        defer { reading.cancel() }
        let lines = (content.json["reactions"].array ?? []).filter { content.faces[$0["expression"].string ?? ""].map { !$0.seats } ?? false }
        var turn = 0, due = 0.0
        func wait(_ seconds: Double, until done: () -> Bool = { false }) async -> Bool {
            let end = now + seconds
            while now < end, !done() { guard await nextBeat(), line.isOpen, session.problem.isEmpty else { return false } }
            return true
        }
        while line.isOpen {
            if let why = session.problem.isEmpty ? problem() : session.problem { return end(why) }
            guard session.packets >= Self.seen, now >= due, d.control.effect == nil, d.control.show == nil else { if await wait(0.1) || line.isOpen { continue }; return }
            turn += 1; due = now + Double(seconds)
            line.tell(["type": "thinking", "turn": .number(Double(turn))])
            guard await wait(1.8) else { continue }
            let key = random.key("ask")
            line.tell(["type": "confirm", "id": .string(key)])
            guard await wait(2, until: { session.confirmed.contains(key) }) else { continue }
            guard session.confirmed.contains(key) else { return end("The tab could not confirm the gesture. No movement sent.") }
            if let why = problem() { return end(why) }
            let answer = lines[(turn - 1) % lines.count], face = answer["expression"].string ?? "", said = answer["message"].string ?? ""
            let asked = DemoTurn(source: "thinker", model: preferences.model, group: random.key("group"))
            asked.said = [said]; asked.tool = "expression"; asked.call = key
            var command = DemoCommand("express")
            command.name = face; command.epoch = epoch; command.stamp = real
            asking = asked
            do { let done = try perform(d, peer, command, actor: "agent"); asking = nil; toolEnded(asked, true, done) }
            catch { asking = nil; return end((error as? DemoRefused)?.text ?? "") }
            answered(asked, said)
            thinks(d, said, [.tool(Part.Tool(name: "expression", input: "\(Self.seen) frames + audio", ok: true, text: "\(face) · \(d.isReal ? "Command accepted" : "Simulated")")), .text(said)])
            line.tell(["type": "reaction", "expression": .string(face), "message": .string(said), "frames": .number(Double(Self.seen)), "turn": .number(Double(turn))])
        }
    }
    /// Whether the chosen model can watch and listen.
    var watches: Bool { preferences.provider == "openai" && preferences.model.hasPrefix("gpt-6.3-astra") }

    /// Takes the pictures and sound in, with the dashboard's rules about their size.
    private func watch(_ line: DemoLine, _ session: Session, simulated: Bool) async {
        var data = Data()
        while let frame = await line.inbox.next(within: session.packets > 0 ? 3 : 10) {
            guard case .data(let chunk) = frame else { if case .text(let id) = frame { session.confirmed.insert(id) }; continue }
            data.append(chunk)
            guard data.count >= 4 else { continue }
            let size = data.prefix(4).reduce(0) { $0 << 8 | Int64($1) }
            guard size >= Self.sound, size <= Self.sound + Self.picture, data.count <= size + 4 else { session.problem = "Invalid live media size."; return }
            guard data.count == size + 4 else { continue }
            if simulated, !data.dropFirst(4 + Self.sound).starts(with: [0xFF, 0xD8]) { session.problem = "No panel camera picture."; return }
            if !simulated, size != Self.sound { session.problem = "The duck camera is unavailable."; return }
            session.packets += 1; session.last = now; data = Data()
        }
        if line.isOpen { session.problem = "The panel stopped sending media. Check the selected devices and connection." }
    }
}
