import Foundation

/// What the ducks do when nobody asks: now and then one of them has a thought, and acts on it.
extension DemoWorld {
    func live() {
        guard !rushed else { return }
        for d in ducks where d.online {
            // Somebody walks by and strokes the real one.
            if d.isReal, now >= nextStroke { nextStroke = now + 140; if free(d) { d.pettedUntil = now + 2.5 } }
            guard let t = agents.thinkers[d.id], t.on, !t.thinking, t.live.isEmpty, now >= t.next, free(d) else { continue }
            agents.thinkers[d.id]!.thinking = true
            Task { await think(d) }
        }
    }
    /// Nobody is doing anything with it.
    private func free(_ d: DemoDuck) -> Bool { d.control.show == nil && d.control.driver == nil && d.control.effect == nil && d.games.isEmpty && d.playing == nil && captures[d.id] == nil }

    private func think(_ d: DemoDuck) async {
        defer { agents.thinkers[d.id]?.thinking = false }
        for _ in 0..<30 { guard await nextBeat() else { return } }
        guard let t = agents.thinkers[d.id], t.on, d.online else { return }
        // Without a pause of its own it goes on as fast as the real one does with live pictures.
        agents.thinkers[d.id]!.next = now + (t.minutes > 0 ? Double(t.minutes) * 60 : 20)
        let turn = DemoTurn(source: "thinker", model: preferences.model, group: random.key("group"))
        // A real duck only moves while a person has its controls on.
        let peer = d.isReal ? d.control.owner : itself, talk = DemoTalk("thinker", peer, turn, duck: d) { _ in }
        var thought = "", steps: [String] = []
        if d.isReal, preferences.camera {
            let options = content.json["noticed"].array?.compactMap(\.string) ?? []
            thought = (options.randomElement(using: &random) ?? "{view}").replacingOccurrences(of: "{view}", with: Self.view(shot(d).things(at: now - began).map(\.seen)))
            _ = try? await use(talk, "camera", ["name": .string(d.name)]) { ("One picture from \(d.name)", [await keep(d)]) }
        } else {
            let all = content.json["thoughts"].array ?? [], fresh = all.indices.filter { !agents.used.contains($0) }
            guard let pick = fresh.randomElement(using: &random) else { return }
            agents.used = (agents.used + [pick]).suffix(all.count / 2)
            thought = all[pick]["text"].string ?? ""; steps = all[pick]["steps"].array?.compactMap(\.string) ?? []
        }
        turn.said = [thought]
        if t.gestures, preferences.gestures, !steps.isEmpty, armed(d, peer) { _ = try? await perform(talk, steps, on: [d]) }
        // Somebody else may have taken it out of the flock, or switched its Thinker off, in the meantime.
        guard ducks.contains(where: { $0 === d }), agents.thinkers[d.id]?.on == true else { return }
        talk.show(.text(thought))
        thinks(d, thought, talk.parts)
        answered(turn, thought)
    }
    func thinks(_ d: DemoDuck, _ thought: String, _ parts: [Part]) {
        let row = store.add("thinker", "thought", thought, "thinker", d.name, parts: parts)
        agents.thinkers[d.id]?.last = thought; agents.thinkers[d.id]?.lastAt = row.ts
        agents.thinkers[d.id]?.turn += 1
    }
}
