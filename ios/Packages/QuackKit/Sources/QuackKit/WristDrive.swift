import Foundation
import Observation

/// One moment of a held pad, ten times a second.
public struct WristDrive: Codable, Hashable, Sendable {
    /// How long the phone waits for the next one before it lets go.
    public static let patience = 0.3
    public static let pace = 0.1
    public var duck: String
    /// Which press this belongs to.
    public var hold: Int
    /// When it was made, on the watch's clock.
    public var at: Double
    public var x, y, turn: Double
    public init(duck: String, hold: Int, at: Double = Date.now.timeIntervalSince1970, input: Drive.Input) {
        self.duck = duck; self.hold = hold; self.at = at; x = input.x; y = input.y; turn = input.turn
    }
    public var input: Drive.Input { Drive.Input(x: x, y: y, turn: turn) }
}

/// Which of the watch's drive messages still count when they reach the phone.
/// Messages held up on the way arrive in a burst after the finger has lifted. Walking on them would be wrong.
struct WristGate {
    private var ended: Int?
    /// The shortest way so far, including the difference between the two clocks.
    private var lag = Double.infinity
    private var heard = -Double.infinity
    mutating func admits(_ m: WristDrive, now: Double) -> Bool {
        // After a pause the clocks may have been set anew.
        if now - heard > 60 || now < heard { lag = .infinity }
        heard = now
        lag = min(lag, now - m.at)
        if m.input.isZero { ended = m.hold; return true }
        return m.hold != ended && now - m.at - lag < WristDrive.patience
    }
}

/// From a finger on the round pad to walking. Up is forward.
public enum WristPad {
    static let still = 0.16
    /// `dx` and `dy` are points from the middle, down and right positive.
    public static func input(dx: Double, dy: Double, radius: Double) -> Drive.Input {
        guard radius > 0 else { return .zero }
        let far = min(1, hypot(dx, dy) / radius)
        guard far > still else { return .zero }
        var angle = atan2(dy, dx)
        // A finger is wide and the pad is small: nearly straight means straight.
        let quarter = (angle / (.pi / 2)).rounded() * .pi / 2
        if abs(angle - quarter) < .pi / 14 { angle = quarter }
        // Very slow commands leave a duck's legs still, so the edge of the still zone already walks a little.
        let strength = 0.35 + 0.65 * (far - still) / (1 - still)
        func tidy(_ v: Double) -> Double { abs(v) < 0.001 ? 0 : v }
        return Drive.Input(x: tidy(-sin(angle) * strength), y: tidy(-cos(angle) * strength))
    }
}

/// Turning while the Digital Crown turns. A crown cannot be held, so the duck turns as long as it moves and a moment longer.
public struct WristCrown: Sendable {
    static let rest = 0.35
    private var last = -Double.infinity
    private var speed = 0.0
    public init() {}
    /// `delta` in turns of the crown; up is positive and turns left.
    public mutating func moved(by delta: Double, at now: Double) {
        guard delta != 0, delta.isFinite else { return }
        let dt = min(max(now - last, 0.02), 0.3), v = delta / dt
        speed = v * speed < 0 ? v : speed * 0.6 + v * 0.4
        last = now
    }
    public func turn(at now: Double) -> Double {
        guard now - last < Self.rest, speed != 0 else { return 0 }
        return (speed < 0 ? -1 : 1) * min(1, max(0.4, abs(speed)))
    }
    public mutating func stop() { last = -.infinity; speed = 0 }
}

/// The watch's side of driving: it repeats what is held and says once when it ends.
@MainActor @Observable
public final class WristHold {
    public private(set) var input = Drive.Input.zero
    public private(set) var active = false
    /// Why the last hold ended by itself.
    public private(set) var trouble: String?
    /// The duck to walk, or nil when none can.
    @ObservationIgnored var duck: () -> String? = { nil }
    @ObservationIgnored var send: (WristDrive) -> Void = { _ in }
    @ObservationIgnored private var pad = Drive.Input.zero
    @ObservationIgnored private var crown = WristCrown()
    @ObservationIgnored private var hold = Int.random(in: 1...1_000_000_000)
    @ObservationIgnored private var walking = ""
    @ObservationIgnored private var loop: Task<Void, Never>?
    /// The finger must lift before the pad counts again.
    @ObservationIgnored private var spent = false

    public init() {}

    /// The finger's place, or nil once it lifted.
    public func pad(_ input: Drive.Input?) {
        guard let input else { spent = false; pad = .zero; beat(); return }
        guard !spent else { return }
        pad = input
        begin()
    }
    public func crown(by delta: Double, now: Double = ProcessInfo.processInfo.systemUptime) {
        crown.moved(by: delta, at: now)
        begin()
    }
    /// Ends the walk at once: the wrist dropped, the screen closed, Stop, or the phone said why it cannot go on.
    public func letGo(_ why: String? = nil) {
        spent = !pad.isZero
        pad = .zero; crown.stop()
        if let why, active { trouble = why }
        beat()
    }
    private func begin() {
        guard loop == nil else { return }
        guard !(pad.isZero && crown.turn(at: ProcessInfo.processInfo.systemUptime) == 0) else { return }
        guard let duck = duck() else { return }
        walking = duck; hold += 1; trouble = nil; active = true
        loop = Task { [weak self] in
            while !Task.isCancelled {
                guard let self, self.beat() else { return }
                try? await Task.sleep(for: .seconds(WristDrive.pace))
            }
        }
    }
    @discardableResult
    private func beat() -> Bool {
        guard active else { return false }
        input = Drive.Input(x: pad.x, y: pad.y, turn: crown.turn(at: ProcessInfo.processInfo.systemUptime))
        let last = input.isZero
        // Before sending: when that fails, this is called again.
        if last { loop?.cancel(); loop = nil; active = false }
        send(WristDrive(duck: walking, hold: hold, input: input))
        return !last && active
    }
}
