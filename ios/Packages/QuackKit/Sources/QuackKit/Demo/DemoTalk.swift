import Foundation

/// One turn of a conversation: who asked where, and everything the agent says and does about it.
final class DemoTalk {
    let channel: String, peer: DemoPeer?, turn: DemoTurn
    /// The duck whose voice it is, in a call or a thought.
    let duck: DemoDuck?
    var parts: [Part] = []
    let tell: (Part) -> Void
    init(_ channel: String, _ peer: DemoPeer?, _ turn: DemoTurn, duck: DemoDuck? = nil, tell: @escaping (Part) -> Void) { self.channel = channel; self.peer = peer; self.turn = turn; self.duck = duck; self.tell = tell }
    var text: String {
        parts.compactMap { if case .text(let v) = $0 { v.trimmingCharacters(in: .whitespacesAndNewlines) } else { nil } }.filter { !$0.isEmpty }.joined(separator: "\n\n")
    }
    func show(_ part: Part) { Part.add(part, to: &parts); tell(part) }
}

/// The agent's tools: the same names, inputs and answers as the real agent's, so the cards look alike.
extension DemoWorld {
    typealias Outcomes = [(duck: DemoDuck, ok: Bool, text: String)]

    /// Says something word by word, as a model does.
    func say(_ talk: DemoTalk, _ text: String) async throws {
        guard !text.isEmpty else { return }
        for word in text.split(separator: " ", omittingEmptySubsequences: false) {
            talk.show(.text(word + " "))
            try await Task.sleep(for: .milliseconds(28))
        }
        talk.turn.said.append(text)
    }
    /// Uses one tool, with a card that shows it while it works.
    @discardableResult
    func use(_ talk: DemoTalk, _ tool: String, _ input: [String: JSON], pictures: [Picture] = [], _ work: () async throws -> (text: String, pictures: [Picture])) async throws -> (ok: Bool, text: String) {
        let id = random.key("call"), shown = JSON.object(input).pretty, clock = real
        talk.show(.tool(Part.Tool(id: id, name: tool, input: shown)))
        talk.turn.tool = tool; talk.turn.call = id
        try await Task.sleep(for: .milliseconds(Int.random(in: 160...320, using: &random)))
        var good = true, said = "", seen: [Picture] = []
        do { (said, seen) = try await work() } catch let no as DemoRefused { good = false; said = no.text }
        toolEnded(talk.turn, good, said)
        try Task.checkCancellation()
        let card = Part.tool(Part.Tool(id: id, name: tool, input: shown, images: seen, ms: ((real - clock) * 1000).rounded(), ok: good, text: said))
        talk.show(card)
        store.add("agent", "tool", "\(tool.replacingOccurrences(of: "_", with: " ")) · \(said)", talk.channel, talk.duck?.name ?? "", parts: talk.channel == "voice" ? [card] : [])
        return (good, said)
    }
    /// Asks several ducks at the same time.
    func each(_ ducks: [DemoDuck], _ work: @escaping (DemoDuck) async throws -> String) async -> Outcomes {
        let jobs = ducks.map { d in Task { () -> (Bool, String) in
            do { return (true, try await work(d)) } catch let no as DemoRefused { return (false, no.text) } catch { return (false, "Stopped") }
        } }
        return await withTaskCancellationHandler {
            var all: Outcomes = []
            for (d, job) in zip(ducks, jobs) { let (ok, text) = await job.value; all.append((d, ok, text)) }
            return all
        } onCancel: { jobs.forEach { $0.cancel() } }
    }
    static func summary(_ all: Outcomes) -> String { summary(all.map { Outcome(id: $0.duck.id, name: $0.duck.name, ok: $0.ok, text: $0.text) }) }

    /// A tool for several ducks. It worked if it worked for any of them.
    @discardableResult
    func use(_ talk: DemoTalk, _ tool: String, _ input: [String: JSON], on ducks: [DemoDuck], _ work: @escaping (DemoDuck) async throws -> String) async throws -> Outcomes {
        var all: Outcomes = []
        try await use(talk, tool, input.merging(["name": .string(ducks.count == self.ducks.count && ducks.count > 1 ? "all" : ducks.map(\.name).joined(separator: ", "))]) { a, _ in a }) {
            all = await each(ducks, work)
            guard all.contains(where: \.ok) else { throw DemoRefused(Self.summary(all)) }
            return (Self.summary(all), [])
        }
        return all
    }
    /// Steps, with the person's own controls or, for what a duck does by itself, with its own.
    func perform(_ talk: DemoTalk, _ steps: [String], on ducks: [DemoDuck], tool: String = "perform", input: [String: JSON]? = nil) async throws -> Outcomes {
        try await use(talk, tool, input ?? ["steps": .strings(steps)], on: ducks) { [self] d in
            guard let peer = talk.peer else { throw DemoRefused("Open the dashboard to control this duck") }
            return try await combo(d, peer, steps, actor: talk.channel == "thinker" ? "thinker" : "agent", own: talk.channel == "thinker", turn: talk.turn)
        }
    }
    /// One command that is no step, such as a game.
    func command(_ talk: DemoTalk, _ d: DemoDuck, _ fill: (inout DemoCommand) -> Void) throws -> String {
        var c = DemoCommand("")
        fill(&c)
        c.epoch = d.control.epoch; c.stamp = real
        asking = talk.turn; defer { asking = nil }
        return try perform(d, talk.peer, c, actor: "agent")
    }

    func statusText(_ d: DemoDuck) -> String {
        guard d.online else { return "Offline. \(blocked(d) ?? ""). No current readings." }
        return ([d.isReal ? "Connected." : "Simulation.", "Policy \(d.policy).", "Battery \(Int(d.battery.rounded()))%.", String(format: "Board %.1f °C.", d.cpu), String(format: "Hottest motor %.1f °C.", d.heat)] + [blocked(d)].compactMap { $0 }).joined(separator: " ")
    }
    static func ago(_ ts: Double) -> String {
        let s = max(0, Date().timeIntervalSince1970 - ts)
        for (size, unit) in [(86400.0, "day"), (3600, "hour"), (60, "minute")] where s >= size { let n = Int(s / size); return "\(n) \(unit)\(n == 1 ? "" : "s") ago" }
        return "just now"
    }
}
