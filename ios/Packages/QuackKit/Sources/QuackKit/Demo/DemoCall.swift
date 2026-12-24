import Foundation

/// A voice call. Nothing here understands speech, so the duck says that first and then plays a short example: what a person
/// could ask, and what really happens then.
final class DemoCall {
    /// Nil for a call through the duck's own microphone, which this phone only watches.
    let line: DemoLine?
    let peer: DemoPeer, duck: DemoDuck?
    var over = false, cut = false
    /// When somebody was last loud, and since when.
    var loudAt = -Double.infinity, loudSince = -Double.infinity
    init(_ line: DemoLine?, _ peer: DemoPeer, _ duck: DemoDuck? = nil) { self.line = line; self.peer = peer; self.duck = duck }
}

extension DemoWorld {
    /// The largest piece of sound the dashboard takes.
    private static let piece = 4096

    func voice(_ line: DemoLine) async {
        func hangUp(_ why: String) { line.tell(["type": "end", "text": .string(why)]) }
        guard case .text(let id)? = await line.inbox.next(within: 5), let peer = peers[id] else { return hangUp("Dashboard reconnected. Start voice again.") }
        guard !agents.voiceActive else { return hangUp("Voice is already in use in another tab.") }
        agents.voiceActive = true; defer { agents.voiceActive = false }
        line.tell(["type": "ready", "input": .number(DemoSound.rate), "output": .number(DemoSound.rate), "barge": true])
        store.add("system", "voice", "Voice started with \(["openai": "OpenAI", "gemini": "Google Gemini", "nova": "Amazon Nova"][agents.provider] ?? "")", "voice")
        let call = DemoCall(line, peer), talking = Task { await converse(call) }
        defer { call.over = true; talking.cancel() }
        while let frame = await line.inbox.next() {
            guard peers[id] === peer else { return hangUp("Dashboard reconnected. Start voice again.") }
            switch frame {
            case .text(let text):
                guard JSON(parsing: Data(text.utf8))?["type"] == "barge" else { return }
                call.cut = true; line.tell(["type": "flush"])
            case .data(let sound):
                guard !sound.isEmpty, sound.count % 2 == 0, sound.count <= Self.piece else { return hangUp("Unexpected audio from the microphone.") }
                if DemoSound.level(sound) > 0.03 { if real - call.loudAt > 0.6 { call.loudSince = real }; call.loudAt = real }
            }
        }
    }
    /// A call through the duck's own microphone: what is said shows up in the shared conversation.
    func deviceCall(_ d: DemoDuck, _ peer: DemoPeer?) throws {
        guard agents.lines[d.id] == nil else { return }
        guard let peer else { throw DemoRefused("Open the dashboard to control this duck") }
        let call = DemoCall(nil, peer, d)
        agents.lines[d.id] = call; agents.calls.insert(d.id)
        store.add("system", "voice", "Voice started with \(d.name)'s own microphone", "voice", d.name)
        Task { await converse(call) }
    }
    func endDeviceCall(_ id: String) { agents.lines.removeValue(forKey: id)?.over = true; agents.calls.remove(id) }

    private func converse(_ call: DemoCall) async {
        let script = content.json["call"]
        try? await Task.sleep(for: .milliseconds(500))
        await speak(call, script["greeting"].string ?? "")
        for ask in script["asks"].array?.compactMap(\.string) ?? [] {
            await pause(call, 1.6)
            guard !call.over else { return }
            await asked(call, ask)
            let turn = DemoTurn(source: "voice", model: agents.voiceModel, prompt: ask, group: random.key("group"))
            let talk = DemoTalk("voice", call.peer, turn, duck: call.duck) { part in if case .tool(let tool) = part, tool.ok != nil { call.line?.tell(DemoStore.json(part)) } }
            guard (try? await answer(talk, ask)) != nil else { return }
            answered(turn, talk.text)
            await speak(call, talk.text)
            try? await suggest(talk, after: ask)
        }
        await pause(call, 1)
        await speak(call, script["goodbye"].string ?? "")
        // From here it answers a voice with its own: it hears that somebody spoke, and no more.
        var heard = real
        while !call.over {
            await pause(call, 0.3)
            guard call.loudAt > heard, real - call.loudAt > 0.8 else { continue }
            let long = call.loudAt - call.loudSince > 0.25
            heard = real
            if long { await speak(call, (script["heard"].array?.compactMap(\.string) ?? []).randomElement(using: &random) ?? "Quack.") }
        }
    }
    private func pause(_ call: DemoCall, _ seconds: Double) async {
        let end = real + seconds
        while real < end, !call.over { try? await Task.sleep(for: .milliseconds(100)); if Task.isCancelled { call.over = true } }
    }
    /// The words of the example's person, as they would be recognised.
    private func asked(_ call: DemoCall, _ text: String) async {
        let id = random.key("ask")
        for word in text.split(separator: " ") {
            guard !call.over else { return }
            call.line?.tell(["type": "transcript", "role": "user", "id": .string(id), "text": .string(word + " "), "final": false])
            try? await Task.sleep(for: .milliseconds(170))
        }
        call.line?.tell(["type": "transcript", "role": "user", "id": .string(id), "text": .string(text), "final": true])
        store.add("operator", "user", text, "voice", call.duck?.name ?? "")
        try? await Task.sleep(for: .milliseconds(400))
    }
    /// Words with their sound. A model is faster than its own voice, and so is this one: a little sound is always ahead.
    private func speak(_ call: DemoCall, _ text: String) async {
        let words = text.replacingOccurrences(of: "*", with: "").split(whereSeparator: \.isWhitespace).map(String.init), id = random.key("say")
        guard !words.isEmpty, !call.over else { return }
        call.cut = false
        call.line?.tell(["type": "reply"])
        var said: [String] = [], until = real
        for (n, word) in words.enumerated() {
            guard !call.over, !call.cut else { break }
            let sound = DemoSound.speech(word, at: Double(n) / Double(words.count))
            said.append(word)
            call.line?.tell(["type": "transcript", "role": "reply", "id": .string(id), "text": .string(word + " "), "final": false])
            call.line?.tell(DemoSound.bytes(sound))
            until += Double(sound.count) / DemoSound.rate
            let ahead = until - real - 0.5
            if ahead > 0 { try? await Task.sleep(for: .seconds(ahead)) }
        }
        call.line?.tell(["type": "transcript", "role": "reply", "id": .string(id), "text": .string(said.joined(separator: " ")), "final": true])
        store.add("agent", "reply", said.joined(separator: " "), "voice", call.duck?.name ?? "")
        while real < until, !call.over, !call.cut { try? await Task.sleep(for: .milliseconds(60)); if Task.isCancelled { call.over = true } }
    }
}

extension DemoSound {
    /// How loud a piece of sound is, 0…1.
    static func level(_ sound: Data) -> Double {
        let samples = sound.withUnsafeBytes { Array($0.bindMemory(to: Int16.self)) }
        guard !samples.isEmpty else { return 0 }
        return (samples.reduce(0) { $0 + pow(Double($1) / 32768, 2) } / Double(samples.count)).squareRoot()
    }
    /// A word as a duck would hum it: one soft note for each syllable, falling toward the end of the sentence.
    static func speech(_ word: String, at place: Double) -> [Int16] {
        var beats = 0, vowel = false
        for letter in word.lowercased() { let v = "aeiouy".contains(letter); if v, !vowel { beats += 1 }; vowel = v }
        let seed = word.unicodeScalars.reduce(7) { ($0 &* 31 &+ Int($1.value)) & 0xFFFF }, ends = word.last.map { ".!?".contains($0) } ?? false, base = 330.0 - 60 * place
        let count = max(1, min(4, beats)), notes = (0..<count).map { n -> (hz: Double, to: Double, at: Double, long: Double) in
            let hz = base + Double((seed >> (n * 3)) & 7) * 16
            return (hz, word.hasSuffix("?") && n == count - 1 ? hz * 1.35 : hz * (ends ? 0.78 : 0.94), Double(n) * 0.125, 0.15)
        }
        return tones(notes, volume: 0.09) + Array(repeating: 0, count: Int(rate * (ends ? 0.3 : word.hasSuffix(",") || word.hasSuffix(":") ? 0.16 : 0.02)))
    }
}
