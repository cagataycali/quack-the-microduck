import Foundation

/// The pretend dashboard: three ducks, the rooms they live in and everything their dashboard would remember.
/// It moves fifteen times a second while somebody is connected, and not at all otherwise.
actor DemoWorld {
    /// States that are hard to reach by hand, for screenshots and tests. They are about the real duck unless they say otherwise.
    enum Scene: String, CaseIterable {
        /// Its motion is switched on.
        case armed
        case offline, fallen, held, asleep, low, sitting
        /// On another Wi-Fi, so that the dashboard reaches it over the internet.
        case away
        /// It plays with the ball, or walks around by itself. `driving` is about the simulated ducks.
        case playing, wandering, driving
        /// Nothing has been said yet, no agent is on.
        case fresh
    }
    static let beat = 1.0 / 15

    let content = DemoContent.shared
    let store = DemoStore()
    var random: DemoRandom
    var ducks: [DemoDuck] = []
    var peers: [String: DemoPeer] = [:]
    /// Who a simulated duck is when it does something by itself.
    let itself = DemoPeer(id: "itself", line: nil)
    var nextStroke = ProcessInfo.processInfo.systemUptime + 70
    var preferences = DemoPreferences()
    var agents = DemoAgents()
    /// What the agents suggest, by duck and under "" for the whole flock, and since when.
    var chips: [String: (since: Double, all: [Chip])] = [:]
    var takes = DemoTakes()
    var firmware: [String: DemoFirmware] = [:]
    var friends: [Friend] = []
    var runs: [DemoRun] = [], captures: [String: DemoCapture] = [:], runSettings = DemoRunSettings()
    /// The agent's turn that asks for something right now, so that its runs say who it was.
    var asking: DemoTurn?
    /// Runs from before this demo began: see DemoPast.swift.
    var past: Task<Past, Never>?, remembered = false
    /// In a world that only acts out the past, somebody presses Stop then.
    var stopAt: Double?
    var library = DemoLibrary()
    let scenes: Set<Scene>
    let seed: UInt64
    /// Its clock does not wait: every step follows at once.
    let rushed: Bool
    private var furnished = false

    /// The demo's clock follows the phone's in fixed steps, so every run of the app goes the same way.
    private(set) var now = ProcessInfo.processInfo.systemUptime
    private(set) var began = ProcessInfo.processInfo.systemUptime
    private(set) var beats = 0, lines = 0
    /// The time that commands are stamped with.
    var real: Double { rushed ? now : ProcessInfo.processInfo.systemUptime }
    private var loop: Task<Void, Never>?
    private var waiting: [CheckedContinuation<Void, Never>] = []

    init(seed: UInt64, scenes: Set<Scene>, rushed: Bool = false) {
        random = DemoRandom(seed: seed); self.scenes = scenes; self.seed = seed; self.rushed = rushed
    }
    /// Nothing is made before somebody asks: most people never open the demo.
    func open() { if !furnished { furnished = true; furnish(seed) } }

    // MARK: Time

    private func start() {
        guard loop == nil, !rushed else { return }
        now = max(now, ProcessInfo.processInfo.systemUptime)
        loop = Task {
            while lines > 0 {
                let real = ProcessInfo.processInfo.systemUptime
                // After the app was held up it goes on from here instead of racing through what it missed.
                if real - now > 1 { now = real - Self.beat }
                while now + Self.beat <= ProcessInfo.processInfo.systemUptime { beat() }
                try? await Task.sleep(for: .seconds(max(0.004, now + Self.beat - ProcessInfo.processInfo.systemUptime)))
            }
            loop = nil
            // Nobody is left to see how a run goes on, and its clock stands still from here.
            for d in ducks { endRun(d, "idle") }
            wake()
        }
    }
    private func beat() {
        now += Self.beat; beats += 1
        for duck in ducks { duck.tick(now, now - began, Self.beat); supervise(duck) }
        if beats % 5 == 0 { lookAround() }
        if let at = stopAt, now >= at { stopAt = nil; for d in ducks { _ = stop(d, "operator") } }
        recordAll()
        live()
        report()
        wake()
    }
    private func wake() { let all = waiting; waiting = []; all.forEach { $0.resume() } }
    /// Waits for the next step of the world. False when it has stopped because nobody is connected.
    func nextBeat() async -> Bool {
        if rushed { beat(); return true }
        guard loop != nil else { return false }
        await withCheckedContinuation { waiting.append($0) }
        return loop != nil
    }
    var isRunning: Bool { loop != nil }

    // MARK: Connections

    func serve(_ line: DemoLine, _ request: DemoRequest) async {
        guard line.isOpen else { return }
        open()
        lines += 1
        start()
        switch request.whole {
        case "/ws": await control(line)
        case "/ws/video": await video(line, request.query["duck"] ?? "")
        case "/ws/voice": await voice(line)
        case "/ws/thinker": await thinker(line)
        default: line.end(4404)
        }
        line.end(1000)
        lines -= 1
    }
    private func control(_ line: DemoLine) async {
        // In order of arrival, so the newest screen is the one that gets kept controls back.
        let peer = DemoPeer(id: String(format: "%06d-", beats) + random.key(), line: line)
        peers[peer.id] = peer
        dress()
        report(to: peer)
        while case .text(let text)? = await line.inbox.next() { hear(text, from: peer) }
        leave(peer)
    }
    private func hear(_ text: String, from peer: DemoPeer) {
        guard let line = peer.line else { return }
        let packet = JSON(parsing: Data(text.utf8)) ?? .null
        if let wanted = packet["select"].array { peer.selected = ducks.map(\.id).filter { wanted.contains(.string($0)) }; return }
        if let wanted = packet["watch"].array { peer.views = wanted.compactMap { $0.string.flatMap(Sense.init) }; return }
        guard let to = packet["to"].object, var command = DemoCommand(packet), let id = packet["id"].string else { line.tell(["type": "error", "message": "Invalid command"]); return }
        var results: [Outcome] = []
        for duck in ducks where to[duck.id] != nil {
            command.epoch = to[duck.id]?[0].int ?? -1; command.stamp = to[duck.id]?[1].double ?? 0
            do { results.append(Outcome(id: duck.id, name: duck.name, ok: true, text: try perform(duck, peer, command))) }
            catch { results.append(Outcome(id: duck.id, name: duck.name, ok: false, text: (error as? DemoRefused)?.text ?? "\(error)")) }
        }
        if results.isEmpty { line.tell(["type": "error", "id": .string(id), "message": "That duck is not on this dashboard"]); return }
        if command.action == "stop" { report() }
        let good = results.allSatisfy(\.ok)
        guard !good || !id.isEmpty else { return }
        line.tell(["type": good ? "ack" : "error", "id": .string(id), "message": .string(Self.summary(results)), "results": Self.json(results)])
    }
    static func json(_ results: [Outcome]) -> JSON { .array(results.map { ["id": .string($0.id), "name": .string($0.name), "ok": .bool($0.ok), "text": .string($0.text)] }) }
    /// One sentence about several ducks: those with the same answer together.
    static func summary(_ results: [Outcome]) -> String {
        if results.count == 1 { return results[0].text }
        var said: [(text: String, who: [String])] = []
        for r in results { if let at = said.firstIndex(where: { $0.text == r.text }) { said[at].who.append(r.name) } else { said.append((r.text, [r.name])) } }
        return said.map { one in "\(one.who.joined(separator: ", ")): \(one.text.hasSuffix(".") ? String(one.text.dropLast()) : one.text)." }.joined(separator: " ")
    }

    /// Everybody hears of a change before its answer arrives, so the next state after Stop is a stopped one.
    func report() { for peer in peers.values { report(to: peer) } }
    private func report(to peer: DemoPeer) {
        guard let line = peer.line, line.isOpen else { return }
        let flock = JSON.array(ducks.map(aboutJSON))
        if flock != peer.shownFlock { peer.shownFlock = flock; line.tell(["type": "flock", "ducks": flock]) }
        let chips = chipsJSON()
        if chips != peer.shownChips { peer.shownChips = chips; line.tell(chips) }
        let alone = peer.selected.count == 1
        if alone, peer.views.contains(.map), let duck = duck(peer.selected[0]) {
            let version = "\(duck.id) \(duck.map.version)"
            if version != peer.shownMap { peer.shownMap = version; line.tell(["type": "grid", "duck": .string(duck.id), "grid": duck.map.json(Pose(x: duck.x, y: duck.y, yaw: duck.yaw))]) }
        }
        line.tell(state: ["type": "state", "peer": .string(peer.id), "chat": .number(Double(store.lastChat)), "mind": 0, "calls": .string(calls), "working": .string(working),
                   "ducks": .object(Dictionary(uniqueKeysWithValues: ducks.map { ($0.id, liveJSON($0, peer, detailed: alone && peer.selected.contains($0.id))) }))])
    }

    func duck(_ id: String) -> DemoDuck? { ducks.first { $0.id == id } }
    func need(_ id: String) throws -> DemoDuck {
        guard let duck = id.isEmpty ? ducks.first : duck(id) else { throw DemoRefused("That duck is not on this dashboard") }
        return duck
    }
}
