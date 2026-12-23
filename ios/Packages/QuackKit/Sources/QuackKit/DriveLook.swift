import Foundation

/// Where the head points, in degrees, as the `head` action takes it. +yaw is left, +pitch is down.
public struct DriveLook: Equatable, Sendable {
    public var yaw = 0.0, pitch = 0.0, roll = 0.0, neck = 0.0
    public init(yaw: Double = 0, pitch: Double = 0, roll: Double = 0, neck: Double = 0) {
        self.yaw = yaw; self.pitch = pitch; self.roll = roll; self.neck = neck
    }
    /// From `Live.head`: neck, pitch, yaw and roll in radians, kept within reach.
    public init(_ head: [Double]?, within reach: Reach) {
        guard let head, head.count == 4 else { return }
        func degrees(_ v: Double, _ axis: String) -> Double { Self.keep((v * 180 / .pi).rounded(), reach.head(axis)) }
        neck = degrees(head[0], "neck"); pitch = degrees(head[1], "pitch"); yaw = degrees(head[2], "yaw"); roll = degrees(head[3], "roll")
    }
    /// Seconds a fully pushed stick takes from one end of the reach to the other.
    static let sweep = 2.4
    /// Moves on while a stick is held. `right` and `up` are −1…1.
    public mutating func move(right: Double, up: Double, seconds: Double, within reach: Reach) {
        func by(_ share: Double, _ range: ClosedRange<Double>) -> Double { share * (range.upperBound - range.lowerBound) * seconds / Self.sweep }
        yaw = Self.keep(yaw - by(right, reach.head("yaw")), reach.head("yaw"))
        pitch = Self.keep(pitch - by(up, reach.head("pitch")), reach.head("pitch"))
    }
    /// `alpha` is the share of the way the head goes per tick; nil leaves it to the robot.
    public func params(alpha: Double? = nil) -> [String: JSON] {
        func one(_ v: Double) -> JSON { .number((v * 10).rounded() / 10) }
        var all: [String: JSON] = ["yaw": one(yaw), "pitch": one(pitch), "roll": one(roll), "neck": one(neck)]
        if let alpha { all["alpha"] = .number(alpha) }
        return all
    }
    private static func keep(_ v: Double, _ range: ClosedRange<Double>) -> Double { min(range.upperBound, max(range.lowerBound, v)) }
}
