import Foundation
import Observation

/// Walks the chosen ducks while something is held: a stick, a gamepad, a key or the Digital Crown.
/// Sends ten times a second and lets go the moment the input ends, the link breaks or the controls change.
@MainActor @Observable
public final class Drive {
    /// Forward, left and turn-left are positive, each −1…1.
    public struct Input: Equatable, Sendable {
        public var x, y, turn: Double
        public init(x: Double = 0, y: Double = 0, turn: Double = 0) {
            func clamp(_ v: Double) -> Double { v.isFinite ? min(1, max(-1, v)) : 0 }
            self.x = clamp(x); self.y = clamp(y); self.turn = clamp(turn)
        }
        public static let zero = Input()
        public var isZero: Bool { self == .zero }
    }
    public let flock: Flock
    /// Metres a second at full stick.
    public var speed: Double
    /// The person drives by the camera picture: the dashboard then also stops the duck when its camera stops.
    public var camera = false
    /// The pictures they look at. With `camera` on, driving lasts only while all of them are fresh.
    @ObservationIgnored public var feeds: [VideoFeed] = []
    public private(set) var active = false
    /// Why the last drive ended by itself, or nil.
    public private(set) var trouble: String?
    @ObservationIgnored private var inputs: [String: Input] = [:]
    @ObservationIgnored private var loop: Task<Void, Never>?
    @ObservationIgnored private var epochs: [String: Int] = [:]
    @ObservationIgnored private var began: ContinuousClock.Instant?
    /// What the dashboard says about a command that was made from an old state, and how long that is fine after a touch.
    private static let old = "Control packet expired", patience = Duration.seconds(1.2)
    /// With several ducks the dashboard says who: “Duck, Sky: Control packet expired.” Another reason beside it counts as that reason.
    private static func onlyOld(_ why: String) -> Bool {
        if why == old { return true }
        let parts = why.components(separatedBy: ": \(old).")
        return parts.count == 2 && !parts[0].contains(":") && parts[1].isEmpty
    }
    /// Sources that must return to the centre before they count again. A gamepad and the keys say thirty times a second that
    /// nothing is held, and whoever looks at this is drawn again with every change, so it is only written when it differs.
    private var tired: Set<String> = []

    public init(_ flock: Flock, speed: Double = 0.4) {
        self.flock = flock; self.speed = speed
        flock.onHalt["drive"] = { [weak self] in self?.release() }
        flock.onRefused["drive"] = { [weak self] why in
            guard let self, self.active else { return }
            guard Self.onlyOld(why) else { self.trouble = why; self.release(); return }
            // The state this phone had was too old, and nothing moved. Right after a touch that is only a slow first moment,
            // so the next one tries again while the finger still holds. Later the duck was walking, and a new touch decides.
            if let began = self.began, ContinuousClock.now - began < Self.patience { return }
            self.trouble = "The connection is slow. Let go and try again."; self.release()
        }
    }

    /// The sum of everything held.
    public var total: Input {
        inputs.values.reduce(.zero) { Input(x: $0.x + $1.x, y: $0.y + $1.y, turn: $0.turn + $1.turn) }
    }
    /// The drive ended while this source still holds, by Stop or by itself. It counts again after it let go.
    public func ended(for source: String) -> Bool { tired.contains(source) }
    /// Sets what one source asks for. Zero lets go of it.
    public func set(_ input: Input, from source: String) {
        if input.isZero { inputs[source] = nil; if tired.contains(source) { tired.remove(source) }; if inputs.isEmpty { release() }; return }
        guard !tired.contains(source) else { return }
        guard !isBlind else { trouble = Self.blind; tired.insert(source); return }
        inputs[source] = input
        guard loop == nil else { return }
        trouble = nil
        epochs = Dictionary(uniqueKeysWithValues: flock.targets.map { ($0.id, $0.live.control.epoch) })
        active = true; began = .now
        loop = Task { [weak self] in
            while !Task.isCancelled {
                guard let self, self.tick() else { return }
                try? await Task.sleep(for: .milliseconds(100))
            }
        }
    }
    /// Lets go of everything. What is still held counts again only after it returned to the centre.
    public func release() {
        if !tired.isSuperset(of: inputs.keys) { tired.formUnion(inputs.keys) }
        inputs = [:]
        guard loop != nil else { return }
        loop?.cancel(); loop = nil
        active = false
        flock.fire("release", to: { _ in true })
    }
    private static let blind = "The camera picture stopped, so the duck stopped too."
    private var isBlind: Bool { camera && feeds.contains { $0.state != .fresh } }
    private func tick() -> Bool {
        if isBlind { trouble = Self.blind; release(); return false }
        // A duck that was not there at the start counts too. When the one that is driven goes, the others take its place on
        // the screen, and the stick was not meant for them.
        if flock.targets.contains(where: { epochs[$0.id] != $0.live.control.epoch }) {
            trouble = "The controls changed. Let go and try again."; release(); return false
        }
        let i = total
        let sent = flock.fire("drive", ["x": .number(i.x), "y": .number(i.y), "turn": .number(i.turn),
                                        "speed": .number(min(max(speed, 0.03), 0.4)), "camera": .bool(camera)], to: \.canWalk)
        if !sent { trouble = flock.whyNot ?? "The duck cannot walk now."; release() }
        return sent
    }
}
