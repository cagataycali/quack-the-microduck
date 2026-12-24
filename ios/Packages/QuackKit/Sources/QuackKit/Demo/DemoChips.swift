import Foundation

/// What can be asked next. The real agents set it with their tool `set_chips` when the situation has changed; this one
/// does so after its answers, and it only offers what `DemoMind` understands and the duck can do.
extension DemoWorld {
    static let chipSeconds = 1800.0

    func chipsJSON() -> JSON {
        func list(_ all: [Chip]) -> JSON { .array(all.map { ["label": .string($0.label), "say": .string($0.say)] }) }
        let good = chips.filter { now - $0.value.since < Self.chipSeconds && !$0.value.all.isEmpty && ($0.key.isEmpty || duck($0.key) != nil) }
        return ["type": "chips", "all": list(good[""]?.all ?? []), "ducks": .object(good.filter { !$0.key.isEmpty }.mapValues { list($0.all) })]
    }
    /// Whoever clears a duck's suggestions sees the flock's in their place, so those go too.
    func clearChips(_ duck: String) throws -> JSON {
        if !duck.isEmpty { _ = try need(duck) }
        chips[duck] = nil; chips[""] = nil
        return chipsJSON()
    }
    /// One that was taken is used up.
    func take(chip words: String) {
        for key in chips.keys { chips[key]?.all.removeAll { $0.say == words } }
    }

    /// Changes the suggestions to what fits after `text` was answered.
    func suggest(_ talk: DemoTalk, after text: String) async throws {
        let mind = mind(text), who = targets(talk, mind), chosen = talk.peer?.selected ?? []
        let screen = talk.duck ?? (chosen.count == 1 ? duck(chosen[0]) : nil)
        var all = ideas(after: mind.wish, who, talk)
        // Asked from another duck's screen, or the flock's, it has to say whom it means.
        if !mind.ducks.isEmpty, who.map(\.id) != [screen?.id] { all = all.map { Chip($0.label, say: "\(DemoMind.list(who.map(\.name))), \($0.say.prefix(1).lowercased())\($0.say.dropFirst())") } }
        guard !all.isEmpty, all != chips[screen?.id ?? ""]?.all else { return }
        try await use(talk, "set_chips", ["chips": .array(all.map { $0.say == $0.label ? .string($0.label) : ["label": .string($0.label), "say": .string($0.say)] }), "name": .string(screen?.name ?? "")]) {
            chips[screen?.id ?? ""] = (now, all)
            return ("On the screens now: \(all.map(\.label).joined(separator: " · "))", [])
        }
    }

    private func ideas(after wish: DemoMind.Wish, _ who: [DemoDuck], _ talk: DemoTalk) -> [Chip] {
        func talks(_ topic: String) -> [Chip] { (content.json["chips"][topic].array ?? []).compactMap(\.string).map { Chip($0) } }
        // A real duck stays where it is until a person has switched its motion on.
        let free = who.first { !$0.control.off && !$0.fallen }
        func go(besides place: String = "") -> [Chip] {
            guard let d = free else { return [] }
            return d.places.filter { hypot($0.x - d.x, $0.y - d.y) > 0.4 && $0.name.lowercased() != place }.shuffled(using: &random).prefix(2).map { Chip("To the \($0.name)", say: "Go to the \($0.name)") }
        }
        var all: [Chip]
        switch wish {
        case .look, .photo:
            let seen = who.first(where: \.isReal)?.sees.map(\.label) ?? []
            all = Array(Set(seen)).sorted().prefix(2).map { Chip("Where is the \($0)?") } + talks("look")
        case .seen(let what): all = (free.map { d in d.sightings.contains { $0.label == what } } == true ? [Chip("Go there", say: "Go to the \(what)")] : []) + talks("seen")
        case .go(let place): all = talks("go") + go(besides: place)
        case .explore: all = talks("go") + go()
        case .places: all = go() + talks("places")
        case .steps, .trick, .up: all = (free == nil ? [] : talks("steps")) + go()
        case .play(nil): all = talks("steps") + go()
        case .play: all = talks("play")
        case .find(let query): all = findMoves(query).filter { ($0["problem"].string ?? "").isEmpty }.prefix(3).compactMap(\.["label"].string).map { Chip("Learn \($0.lowercased())") } + talks("find")
        case .learn, .forgetMove: all = (free?.moves.first.map { [Chip($0.move.label)] } ?? []) + talks("find")
        case .remember, .recall, .forgetNote: all = talks("notes")
        case .status, .lifetime: all = talks("status") + go().prefix(1)
        case .stop, .volume, .talk, .lost: all = talks("hello") + go().prefix(1)
        }
        if who.contains(where: \.fallen) { all.insert(Chip("Get up"), at: 0) }
        // Not the same question again.
        return all.filter { $0.say.lowercased() != talk.turn.prompt.lowercased() }
    }
}
