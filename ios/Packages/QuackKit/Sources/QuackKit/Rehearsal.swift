import Foundation

/// A move played once by the dashboard's physics simulator: did it stay up, and every moment of it.
public struct Practice: Codable, Hashable, Sendable {
    public var name: String
    /// How long the move itself takes. The replay also shows two seconds of standing afterwards.
    public var seconds: Double
    public var ok: Bool
    /// Metres walked, and metres its feet left the floor.
    public var travel, height: Double
    /// The dashboard's own words.
    public var text: String
    public var hz: Double
    /// x, y and height against the start, the trunk's quaternion w x y z, then 15 joints.
    public var frames: [[Double]]
    static let width = 22

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        ok = try c.decode(Bool.self, forKey: .ok)
        name = c.get(.name, ""); seconds = c.get(.seconds, 0); travel = c.get(.travel, 0); height = c.get(.height, 0)
        text = c.get(.text, ""); hz = max(1, c.get(.hz, 50))
        frames = c.get(.frames, [[Double]]()).filter { $0.count == Self.width && $0.allSatisfy(\.isFinite) }
    }
    public var length: Double { Double(max(0, frames.count - 1)) / hz }
    /// The simulated duck at a moment of the rehearsal, for the 3D twin.
    public func duck(at time: Double, color: Shell = .cream) -> Duck? {
        guard !frames.isEmpty else { return nil }
        let f = frames[min(frames.count - 1, max(0, Int(near: time * hz)))]
        var live = Live()
        live.online = true; live.control.blocked = nil
        live.simPose = [f[0], f[1], 0]; live.simBody = Array(f[2...6]); live.joints = Array(f[7...])
        return Duck(about: About(id: "rehearsal", name: "Simulated duck", color: color, mode: .sim), live: live)
    }
    public var facts: [String] { MoveFacts.effect(travel: travel, height: height) }
}

/// What a move does, in few words.
public enum MoveFacts {
    /// The dot stays with what comes before it, so no line begins with one. A number stays with its unit too.
    public static let dot = "\u{A0}· "
    public static func length(_ seconds: Double) -> String { String(format: "%.1f\u{A0}s", seconds) }
    static func distance(_ metres: Double) -> String { metres < 1 ? "\(Int(near: metres * 100))\u{A0}cm" : String(format: "%.1f\u{A0}m", metres) }
    /// Small values are noise of the simulator, not a walk or a jump. The dashboard draws the line at the same place.
    public static func effect(travel: Double, height: Double) -> [String] {
        (travel >= 0.05 ? ["moves \(distance(travel))"] : []) + (height >= 0.01 ? ["\(distance(height)) off the floor"] : [])
    }
}
extension Move {
    /// "2.8 s · moves 35 cm"
    public var facts: String { ([MoveFacts.length(seconds)] + MoveFacts.effect(travel: travel, height: height)).joined(separator: MoveFacts.dot) }
}

extension API {
    /// Rehearses a move and returns the whole replay.
    public func practise(_ lesson: Lesson) async throws -> Practice {
        try await call("POST", "/api/moves/rehearse", lesson, query: ["frames": "true"], timeout: 150)
    }
    /// A real duck fetches the move itself and restarts its walking software, so this may take minutes.
    public func teach(_ lesson: Lesson) async throws -> Learned { try await call("POST", "/api/moves", lesson, timeout: 300) }
}

/// For a move without an end: for how long, and in which direction.
public struct MoveOptions: Hashable, Sendable {
    /// The dashboard's own choice when nobody says otherwise.
    public static let usual = 4.0
    public var seconds: Double
    /// Forward, left and turn.
    public var command: [Double]
    public init(_ policy: Policy) { seconds = Self.usual; command = policy.command.count == 3 ? policy.command : [0, 0, 0] }
}

/// Rehearses one move and teaches it to ducks. It lives on when its page closes, because teaching can take minutes.
@MainActor @Observable
public final class MoveTrainer: Identifiable {
    public enum Phase: Hashable, Sendable {
        case idle
        case rehearsing(since: Date)
        /// It fell over, and a real duck would do it: a person has to say yes.
        case asking([String])
        case teaching([String], since: Date)
        /// The answer got lost on the way. Watching whether the ducks know it.
        case checking([String], since: Date)
    }
    public let policy: Policy
    public private(set) var phase = Phase.idle
    public private(set) var practice: Practice?
    /// What happened to each duck the last time.
    public private(set) var results: [Outcome] = []
    public private(set) var trouble: String?
    /// Another choice is another rehearsal.
    public var options: MoveOptions { didSet { if options != oldValue { practice = nil; results = []; trouble = nil } } }
    /// Told when a rehearsal or a lesson ends, well or badly or by `cancel`, also after the page closed.
    @ObservationIgnored public var onDone: (() -> Void)?
    @ObservationIgnored private let flock: Flock
    @ObservationIgnored private var job: Task<Void, Never>?
    @ObservationIgnored var patience = 60

    public init(_ policy: Policy, flock: Flock) { self.policy = policy; self.flock = flock; options = MoveOptions(policy) }

    public var busy: Bool { switch phase { case .idle, .asking: false; default: true } }
    public var isTeaching: Bool { switch phase { case .teaching, .checking: true; default: false } }

    func lesson(_ ducks: [String] = [], anyway: Bool = false) -> API.Lesson {
        var lesson = API.Lesson(policy, ducks: ducks, anyway: anyway)
        if policy.endless, options != MoveOptions(policy) { lesson.seconds = options.seconds; lesson.command = options.command }
        return lesson
    }
    /// The move as the duck knows it, when it is this very version.
    public func known(by duck: About) -> Move? { duck.moves.first { $0.source == policy.source } }
    /// It knows this move in another version.
    public func outdated(on duck: About) -> Bool { known(by: duck) == nil && duck.moves.contains { $0.origin?.id == policy.id } }

    public func rehearse() {
        guard !busy else { return }
        run(.rehearsing(since: .now)) { try await self.practise() }
    }
    /// Teaches ducks, after a rehearsal when there was none yet. When it falls there and one of them is real, it asks first.
    public func teach(_ ids: [String]) {
        guard !busy, !ids.isEmpty else { return }
        run(practice == nil ? .rehearsing(since: .now) : .teaching(ids, since: .now)) {
            if self.practice == nil { try await self.practise() }
            if self.practice?.ok == false, ids.contains(where: { self.flock.duck($0)?.isReal == true }) { self.phase = .asking(ids); return }
            try await self.learn(ids, anyway: false)
        }
    }
    /// The person was warned that it fell and wants it on these ducks all the same.
    public func teachAnyway(_ ids: [String]) {
        guard !busy, !ids.isEmpty, practice?.ok == false else { return }
        run(.teaching(ids, since: .now)) { try await self.learn(ids, anyway: true) }
    }
    /// Stops waiting for a rehearsal, or takes the question back. Teaching cannot be stopped half-way.
    public func cancel() {
        guard !isTeaching else { return }
        let waited = busy
        job?.cancel(); job = nil; phase = .idle
        if waited { onDone?() }
    }

    /// `first` is set at once, so a second tap finds it busy.
    private func run(_ first: Phase, _ work: @escaping @MainActor () async throws -> Void) {
        trouble = nil; results = []; phase = first
        job = Task {
            var why: String?
            do { try await work() } catch { why = error.localizedDescription }
            // Whoever cancelled it has moved on, perhaps to another rehearsal.
            guard !Task.isCancelled else { return }
            trouble = why
            if case .asking = phase {} else { phase = .idle }
            onDone?()
        }
    }
    private func practise() async throws {
        let done = try await flock.api.practise(lesson())
        try Task.checkCancellation()
        practice = done
    }
    private func learn(_ ids: [String], anyway: Bool) async throws {
        let since = Date.now
        let before = Dictionary(uniqueKeysWithValues: ids.compactMap { id in flock.duck(id).map { (id, known(by: $0.about)) } })
        phase = .teaching(ids, since: since)
        do { results = try await flock.api.teach(lesson(ids, anyway: anyway)).results } catch QuackError.unreachable {
            // The dashboard goes on without us. Its ducks tell whether it worked.
            phase = .checking(ids, since: since)
            results = await settled(ids, before: before)
        }
    }
    private func settled(_ ids: [String], before: [String: Move?]) async -> [Outcome] {
        var open = ids, found: [Outcome] = []
        for _ in 0..<patience where !open.isEmpty {
            for id in open {
                guard let duck = flock.duck(id), let move = known(by: duck.about), before[id] != .some(move) else { continue }
                found.append(Outcome(id: id, name: duck.name, ok: true, text: "\(duck.name) learned \(move.label)."))
            }
            open.removeAll { id in found.contains { $0.id == id } }
            if !open.isEmpty { try? await Task.sleep(for: .seconds(1)) }
        }
        return found + open.map {
            Outcome(id: $0, name: flock.duck($0)?.name ?? $0, ok: false, text: "The connection broke while it was learning. It may still finish; look again in a minute.")
        }
    }
}
