import Foundation

/// Something held counts only after it was at rest once. A duck must never start because a stick was already
/// pushed, or a key already down, when the screen opened, motion was switched on or a message closed.
public struct GamepadGate: Sendable {
    private var rested = false
    public init() {}
    public mutating func pass(_ input: Drive.Input, enabled: Bool) -> Drive.Input {
        guard enabled else { rested = false; return .zero }
        if input.isZero { rested = true }
        return rested ? input : .zero
    }
}

/// True once for every press of a button that is read again and again.
public struct GamepadPress: Sendable {
    private var down = false
    public init() {}
    public mutating func callAsFunction(_ now: Bool) -> Bool { defer { down = now }; return now && !down }
}

/// The keys that drive: the letters of the dashboard and the arrows.
public enum GamepadKey: String, CaseIterable, Sendable {
    case forward, back, stepLeft, stepRight, turnLeft, turnRight

    public static func input(_ held: Set<GamepadKey>) -> Drive.Input {
        func way(_ more: GamepadKey, _ less: GamepadKey) -> Double { (held.contains(more) ? 1 : 0) - (held.contains(less) ? 1 : 0) }
        return .init(x: way(.forward, .back), y: way(.stepLeft, .stepRight), turn: way(.turnLeft, .turnRight))
    }
}

/// Turns where a thumb is into what the duck is asked, for sticks on the screen and on a gamepad.
public struct GamepadStick: Sendable {
    /// Shares of the stick's radius that count as rest, and degrees around straight that count as straight.
    public var rest = 0.15, straight = 9.0
    public init() {}

    /// `right` and `up` in shares of the radius. Returns the same, from 0 at the edge of the rest zone to 1 at full reach.
    public func shape(right: Double, up: Double) -> (right: Double, up: Double) {
        let reach = min(hypot(right, up), 1)
        guard right.isFinite, up.isFinite, reach > rest else { return (0, 0) }
        let way = snapped(atan2(up, right)), much = eased(reach)
        return (tidy(cos(way) * much), tidy(sin(way) * much))
    }
    /// One axis alone, for turning.
    public func shape(_ value: Double) -> Double {
        let reach = min(abs(value), 1)
        guard value.isFinite, reach > rest else { return 0 }
        return tidy(value < 0 ? -eased(reach) : eased(reach))
    }
    /// Fine control near the middle, everything at the edge.
    private func eased(_ reach: Double) -> Double {
        let share = (reach - rest) / (1 - rest)
        return share * (0.6 + 0.4 * share)
    }
    private func snapped(_ angle: Double) -> Double {
        let quarter = (angle / (.pi / 2)).rounded() * (.pi / 2)
        return abs(angle - quarter) <= straight * .pi / 180 ? quarter : angle
    }
    private func tidy(_ v: Double) -> Double { (v * 1000).rounded() / 1000 }
}
