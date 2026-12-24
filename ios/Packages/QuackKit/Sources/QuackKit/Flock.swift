import Foundation
import Observation

/// A sensor view of the one selected duck. The dashboard only sends what somebody watches.
public enum Sense: String, Codable, Sendable, CaseIterable { case map, depth, pad, updates, diagnostics, imu }

/// The live link to a dashboard and everything it says about its ducks. One per dashboard; every screen reads it.
@MainActor @Observable
public final class Flock {
    public enum Connection: Sendable, Equatable { case off, connecting, open, lost, signedOut }

    public let api: API
    public private(set) var connection = Connection.off
    public private(set) var about: [About] = []
    public private(set) var live: [String: Live] = [:]
    private var still: [String: Live] = [:]
    public private(set) var grids: [String: Grid] = [:]
    /// Rises when somebody chats anywhere: time to load newer history.
    public private(set) var lastChat = 0
    /// Names of ducks in a call through their own microphone, and agents working now, in words. Empty when none.
    public private(set) var calls = ""
    public private(set) var working = ""
    /// What the agents suggest to ask next. It outlives a short loss of the link: the dashboard says it again at once.
    public private(set) var chips = Chips()
    /// This connection's name on the dashboard. Chat, voice and the Thinker need it to move a duck for this phone.
    public private(set) var peer = ""
    /// The duck shown alone, or nil for the whole flock.
    public private(set) var open: String?
    /// Ducks left out while the whole flock is shown.
    public private(set) var left: Set<String> = []

    @ObservationIgnored private var socket: (any Socket)?
    @ObservationIgnored private var runner: Task<Void, Never>?
    @ObservationIgnored private var stamps: [String: (epoch: Int, stamp: Double)] = [:]
    @ObservationIgnored private var lastState = ContinuousClock.now - .seconds(60)
    @ObservationIgnored private var lag = Double.infinity
    @ObservationIgnored private var pending: [String: CheckedContinuation<String, Error>] = [:]
    @ObservationIgnored private var fresh: [UUID: CheckedContinuation<Void, Never>] = [:]
    @ObservationIgnored private var serial = 0
    @ObservationIgnored private var views: [String: Sense] = [:]
    @ObservationIgnored private var told: (select: [String], watch: [String])?
    /// Called when driving must end at once: the link broke, Stop was pressed or another duck was chosen.
    @ObservationIgnored public var onHalt: [String: () -> Void] = [:]
    /// Called with the reason when the dashboard refuses something nobody waits for, such as a drive packet.
    @ObservationIgnored public var onRefused: [String: (String) -> Void] = [:]
    /// The last of the packets that nobody waits for. See `post`.
    @ObservationIgnored private var outbox: Task<Void, Never>?

    public init(_ api: API, open: String? = nil) { self.api = api; self.open = open }

    // MARK: Ducks

    private var all: Flockmates { Flockmates(about: about, live: live, open: open, left: left) }
    /// The same ducks without joints, movement, sensors and map. A view that shows none of these reads this one, or it is
    /// built again 15 times a second for nothing.
    public var calm: Flockmates { Flockmates(about: about, live: still, open: open, left: left) }
    public var ducks: [Duck] { all.ducks }
    public func duck(_ id: String) -> Duck? { all.duck(id) }
    /// The one duck shown, when there is one.
    public var focus: Duck? { all.focus }
    /// The ducks a command goes to.
    public var targets: [Duck] { all.targets }

    public func show(_ id: String?) { letGo(); open = id; tell() }
    public func toggle(_ id: String) { letGo(); if left.remove(id) == nil { left.insert(id) }; tell() }
    /// Ask for a sensor while a screen shows it: `watch("map screen", .map)`, and nil when it closes.
    public func watch(_ place: String, _ sense: Sense?) { views[place] = sense; tell() }

    // MARK: The link

    public func start() {
        guard runner == nil else { return }
        connection = .connecting
        runner = Task { [weak self] in await self?.run() }
    }
    /// Lets go of the dashboard, for example in the background. A real duck's controls end with it unless they are kept on.
    public func stop() {
        runner?.cancel(); runner = nil
        socket?.close()
        drop(to: .off)
    }

    private func run() async {
        var delay = 0.4
        while !Task.isCancelled {
            let socket = api.socket("/ws")
            self.socket = socket
            lastState = .now
            let watchdog = Task { [weak self] in
                // Silence means a dead link, even when the socket still looks open.
                while !Task.isCancelled {
                    try? await Task.sleep(for: .milliseconds(350))
                    guard let self, self.socket === socket else { return }
                    if ContinuousClock.now - self.lastState > .seconds(self.connection == .open ? 1.8 : 8) { socket.close(); return }
                }
            }
            var code = 1006
            do {
                while !Task.isCancelled {
                    guard case .text(let text) = try await socket.receive() else { continue }
                    let packet = await Packet.read(text)
                    if let packet { if case .state = packet { delay = 0.4 }; take(packet) }
                }
            } catch let closed as SocketClosed { code = closed.code } catch {}
            watchdog.cancel()
            socket.close()
            guard !Task.isCancelled, self.socket === socket else { return }
            if code == 4401 { drop(to: .signedOut); runner = nil; return }
            drop(to: .lost)
            try? await Task.sleep(for: .seconds(delay))
            delay = min(5, delay * 2)
        }
    }
    private func drop(to state: Connection) {
        letGo()
        socket = nil; peer = ""; calls = ""; working = ""; told = nil; lag = .infinity; stamps = [:]
        if state == .off || state == .signedOut || !live.isEmpty { live = [:]; still = [:] }
        if state == .signedOut { chips = Chips() }
        connection = state
        let waiting = pending; pending = [:]
        waiting.values.forEach { $0.resume(throwing: QuackError.unreachable) }
        wake()
    }
    private func letGo() { onHalt.values.forEach { $0() } }
    private func wake() { let all = fresh; fresh = [:]; all.values.forEach { $0.resume() } }

    private func take(_ packet: Packet) {
        switch packet {
        case .flock(let all):
            // Everything finds a duck by its id, so the second one with the same id cannot be told apart.
            var known = Set<String>()
            let ducks = all.filter { known.insert($0.id).inserted }
            if about != ducks { about = ducks }
            tell()
        case .grid(let duck, let grid): grids[duck] = grid
        case .chips(let new): if chips != new { chips = new }
        case .state(let s):
            lastState = .now
            peer = s.peer
            for (id, one) in s.ducks { stamps[id] = (one.control.epoch, one.control.stamp) }
            // Late messages come in a burst after the app was held up. Only one that arrived about as fast as the
            // fastest says how the duck is now.
            if let stamp = s.ducks.values.first?.control.stamp {
                let behind = ProcessInfo.processInfo.systemUptime - stamp
                lag = min(lag, behind)
                if behind - lag < 0.3 { wake() }
            } else { wake() }
            if lastChat != s.chat { lastChat = s.chat }
            if calls != s.calls { calls = s.calls }
            if working != s.working { working = s.working }
            for (id, one) in s.ducks {
                var one = one
                // These two change with every message; leaving them out spares idle screens a redraw.
                one.control.stamp = 0; one.t = 0
                guard live[id] != one else { continue }
                live[id] = one
                let calm = one.calmed
                if still[id] != calm { still[id] = calm }
            }
            if live.count != s.ducks.count {
                live = live.filter { s.ducks[$0.key] != nil }
                still = still.filter { s.ducks[$0.key] != nil }
            }
            if connection != .open { connection = .open }
            tell()
        case .answer(let id, let ok, let message):
            guard let job = pending.removeValue(forKey: id) else {
                if !ok, id.isEmpty { onRefused.values.forEach { $0(message) } }
                return
            }
            if ok { job.resume(returning: message) } else { job.resume(throwing: QuackError.refused(message)) }
        }
    }
    private func tell() {
        guard connection == .open, let socket else { return }
        let select = calm.targets.map(\.id), watch = Set(views.values).map(\.rawValue).sorted()
        let old = told
        guard old?.select != select || old?.watch != watch else { return }
        told = (select, watch)
        if old?.select != select { post(JSON.object(["select": .array(select.map(JSON.string))]).line, over: socket) }
        if old?.watch != watch { post(JSON.object(["watch": .array(watch.map(JSON.string))]).line, over: socket) }
    }
    /// Packets that nobody waits for leave one after another, because sending gives way to others: a drive packet must
    /// never overtake its release, nor "watch nothing" the map that a screen asked for after it.
    private func post(_ line: String, over socket: any Socket) {
        let before = outbox
        outbox = Task { await before?.value; try? await socket.send(.text(line)) }
    }

    // MARK: Commands

    var isStale: Bool { socket == nil || connection != .open || ContinuousClock.now - lastState > .seconds(1) }

    /// Waits for the next state that is current, at most `seconds`.
    public func nextState(within seconds: Double = 2) async {
        let id = UUID()
        await withCheckedContinuation { (c: CheckedContinuation<Void, Never>) in
            fresh[id] = c
            Task { try? await Task.sleep(for: .seconds(seconds)); self.fresh.removeValue(forKey: id)?.resume() }
        }
    }

    /// Sends a command to the chosen ducks and returns the dashboard's answer in words.
    ///
    ///     try await flock.send("express", ["name": "curious"], to: \.free)
    ///
    /// Actions and their parameters are in docs/API.md. `ids` overrides which ducks are meant.
    @discardableResult
    public func send(_ action: String, _ params: [String: JSON] = [:], to which: (Duck) -> Bool = \.ready, ids: [String]? = nil) async throws -> String {
        // Stop needs no current state, so it never waits for one.
        let now = action == "stop"
        if !now, isStale, socket != nil { await nextState() }
        guard let socket, now || !isStale else { throw QuackError.unreachable }
        let meant = (ids.map { ids in ducks.filter { ids.contains($0.id) } } ?? targets).filter(which)
        guard !meant.isEmpty else { throw QuackError.refused(whyNot ?? "No duck is ready for that.") }
        serial += 1
        let id = String(serial), line = packet(action, params, meant, id: id)
        return try await withCheckedThrowingContinuation { (c: CheckedContinuation<String, Error>) in
            pending[id] = c
            Task {
                do { try await socket.send(.text(line)) } catch { self.pending.removeValue(forKey: id)?.resume(throwing: QuackError.unreachable) }
                try? await Task.sleep(for: .seconds(4))
                self.pending.removeValue(forKey: id)?.resume(throwing: QuackError.refused("The duck did not confirm that."))
            }
        }
    }
    /// Sends without waiting for an answer and without queueing: driving, where late is worse than never.
    /// Returns false when it could not be sent.
    @discardableResult
    func fire(_ action: String, _ params: [String: JSON] = [:], to which: (Duck) -> Bool) -> Bool {
        let everyone = action == "release"
        guard let socket, everyone || !isStale else { return false }
        let meant = everyone ? ducks : targets.filter(which)
        guard !meant.isEmpty else { return false }
        post(packet(action, params, meant, id: ""), over: socket)
        return true
    }
    private func packet(_ action: String, _ params: [String: JSON], _ meant: [Duck], id: String) -> String {
        var body = params
        body["action"] = .string(action); body["id"] = .string(id)
        body["to"] = .object(Dictionary(uniqueKeysWithValues: meant.map {
            let s = stamps[$0.id] ?? ($0.live.control.epoch, 0)
            return ($0.id, .array([.number(Double(s.0)), .number(s.1)]))
        }))
        return JSON.object(body).line
    }
    /// Why the chosen ducks cannot act, in the dashboard's words.
    public var whyNot: String? {
        guard connection == .open else { return QuackError.unreachable.errorDescription }
        let targets = calm.targets
        for duck in targets where !duck.ready {
            let c = duck.live.control
            if !duck.live.online { return duck.live.error.isEmpty ? "\(duck.name) is offline." : duck.live.error }
            if let blocked = c.blocked, !blocked.isEmpty { return blocked }
            if c.effect != nil || c.combo != nil { return "\(duck.name) is still busy: \(duck.performing)." }
            if c.busy { return c.guest ? "\(c.holder ?? "A friend") has the controls." : "Another screen has the controls." }
            if !c.armed { return "Switch motion on first." }
        }
        return targets.isEmpty ? "Choose a duck first." : nil
    }

    /// Stops ducks now, over whichever way works. An empty list stops all of them.
    @discardableResult
    public func halt(_ ids: [String] = [], release: Bool = false) async -> String {
        do { return try await brake(ids, release: release) } catch {
            let why = error.localizedDescription
            return why.hasPrefix("Stop unconfirmed") ? why : "Stop unconfirmed. \(why)"
        }
    }
    /// Stops over the open link and over HTTP. The second way follows as soon as the first fails, or stays silent for a
    /// moment. Not both at once: the dashboard would stop twice, and the later one would undo what a person did in between.
    func brake(_ ids: [String], release: Bool = false) async throws -> String {
        letGo()
        let (answers, box) = AsyncStream<Result<String, Error>>.makeStream()
        // A link that has been silent may be dead, so then nothing waits.
        let pause = Task { [isStale] in if !isStale || release { try? await Task.sleep(for: .seconds(0.3)) } }
        func way(second: Bool, _ stop: @escaping @MainActor () async throws -> String) -> Task<Void, Never> {
            Task {
                do {
                    if second { await pause.value; try Task.checkCancellation() }
                    box.yield(.success(try await stop()))
                } catch { box.yield(.failure(error)) }
            }
        }
        // Only HTTP can also switch motion off, so it goes first then.
        let ways = [
            way(second: release) { try await self.send("stop", to: { _ in true }, ids: ids.isEmpty ? self.ducks.map(\.id) : ids) },
            way(second: !release) { try await self.api.stop(ids, release: release).message },
        ]
        var why: Error = QuackError.unreachable, left = ways.count
        for await answer in answers {
            switch answer {
            case .success(let said): ways.forEach { $0.cancel() }; pause.cancel(); return said
            // The one that comes second may hear "already pending" at once, so the last answer tells most.
            case .failure(let error): pause.cancel(); if error as? QuackError != .unreachable { why = error }
            }
            left -= 1
            if left == 0 { break }
        }
        throw why
    }
    /// Switches motion on, for everybody and until somebody switches it off. Only an older dashboard asks for `keep`: there
    /// motion would else end with this connection.
    @discardableResult
    public func enable(keep: Bool? = nil, ids: [String]? = nil) async throws -> String {
        let meant = ids.map { ids in ducks.filter { ids.contains($0.id) } } ?? targets
        func arm(_ ids: [String], _ keep: Bool) async throws -> String { try await send("arm", ["keep": .bool(keep)], to: \.canEnable, ids: ids) }
        let able = meant.filter(\.canEnable), kept = able.filter(\.live.control.keep).map(\.id), others = able.filter { !$0.live.control.keep }.map(\.id)
        let answer: String
        if keep == nil, !kept.isEmpty, !others.isEmpty {
            // Every duck stays as it was: one that is kept on must not switch that on for the others.
            answer = try await arm(kept, true) + " " + arm(others, false)
        } else { answer = try await arm(meant.map(\.id), keep ?? !kept.isEmpty) }
        // The next command needs the new epoch.
        await nextState()
        return answer
    }
}

extension JSON {
    var line: String { String(decoding: (try? JSONEncoder().encode(self)) ?? Data("{}".utf8), as: UTF8.self) }
}

/// A message of `/ws`.
enum Packet: Sendable {
    struct State: Decodable, Sendable {
        var peer: String
        var chat: Int
        var calls, working: String
        var ducks: [String: Live]
        init(from decoder: Decoder) throws {
            let c = try decoder.container(keyedBy: Name.self)
            peer = c.get(Name("peer"), ""); chat = c.get(Name("chat"), 0); calls = c.get(Name("calls"), "")
            working = c.get(Name("working"), ""); ducks = try c.decode([String: Live].self, forKey: Name("ducks"))
        }
    }
    case flock([About])
    case grid(String, Grid)
    case chips(Chips)
    case state(State)
    case answer(id: String, ok: Bool, message: String)

    /// Decodes off the main actor.
    nonisolated static func read(_ text: String) async -> Packet? { parse(Data(text.utf8)) }
    nonisolated static func parse(_ data: Data) -> Packet? {
        struct Head: Decodable { var type: String; var id: String?; var message: String?; var duck: String? }
        struct Ducks: Decodable { var ducks: [About] }
        struct Map: Decodable { var grid: Grid }
        let d = JSONDecoder()
        guard let head = try? d.decode(Head.self, from: data) else { return nil }
        switch head.type {
        case "flock": return (try? d.decode(Ducks.self, from: data)).map { .flock($0.ducks) }
        case "grid": return (try? d.decode(Map.self, from: data)).map { .grid(head.duck ?? "", $0.grid) }
        case "chips": return JSON(parsing: data).map { .chips(Chips($0)) }
        case "state": return (try? d.decode(State.self, from: data)).map { .state($0) }
        case "ack", "error": return .answer(id: head.id ?? "", ok: head.type == "ack", message: head.message ?? "")
        default: return nil
        }
    }
}
