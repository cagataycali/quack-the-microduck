import Foundation

/// The last minute of the values worth watching, one sample at a time.
public struct Readings: Hashable, Sendable {
    public enum Value: String, CaseIterable, Sendable, Identifiable {
        case battery, loop, temperature, speed
        public var id: String { rawValue }
    }
    public struct Sample: Hashable, Sendable, Identifiable {
        public var time: Date
        public var value: Double
        /// Samples with a gap between them are not joined by a line.
        public var run: Int
        public var id: Date { time }
    }
    public static let span: TimeInterval = 60
    public private(set) var samples: [Value: [Sample]] = [:]
    public init() {}

    public static func value(_ which: Value, of live: Live) -> Double? {
        guard live.online else { return nil }
        return switch which {
        case .battery: live.health.battery?.percent
        case .loop: live.loop?.hz
        case .temperature: live.health.cpuTempC
        case .speed: live.move.flatMap { $0.applied.count > 1 ? hypot($0.applied[0], $0.applied[1]) : nil }
        }
    }
    public mutating func add(_ live: Live, at now: Date) {
        for which in Value.allCases {
            var list = samples[which] ?? []
            if let value = Self.value(which, of: live), value.isFinite {
                let gap = list.last.map { now.timeIntervalSince($0.time) > 3 } ?? false
                list.append(Sample(time: now, value: value, run: (list.last?.run ?? 0) + (gap ? 1 : 0)))
            }
            // One older sample stays, so that the line reaches the left edge.
            let edge = now.addingTimeInterval(-Self.span)
            if let first = list.firstIndex(where: { $0.time >= edge }), first > 1 { list.removeFirst(first - 1) }
            else if list.last.map({ $0.time < edge }) == true { list = [] }
            samples[which] = list
        }
    }
    public subscript(which: Value) -> [Sample] { samples[which] ?? [] }

    /// A calm scale: never so narrow that noise looks like an event.
    public func scale(_ which: Value) -> ClosedRange<Double> {
        let all = self[which].map(\.value), low = all.min() ?? 0, high = all.max() ?? 1
        switch which {
        case .battery: return 0...100
        case .loop: return 0...max(60, high * 1.1)
        case .temperature: return min(20, low - 2)...max(80, high + 2)
        case .speed: return 0...max(0.4, high * 1.1)
        }
    }
}

/// What a person should know first: is the duck well, and if not, why.
public struct Checkup: Hashable, Sendable {
    public var well: Bool
    public var title: String
    public var detail: String

    public init(_ duck: Duck) {
        let live = duck.live, name = duck.name
        func set(_ w: Bool, _ t: String, _ d: String) -> (Bool, String, String) { (w, t, d) }
        let found: (Bool, String, String)
        if !live.online { found = set(false, "\(name) is offline", live.error.isEmpty ? "Waiting for a connection." : live.error) }
        else if duck.fallen { found = set(false, "\(name) has fallen", "Help it up, or use Get up.") }
        else if live.safety?.pickedUp == true { found = set(false, "\(name) is being held", "It does not walk until it stands on the floor.") }
        else if live.safety?.limp == true { found = set(false, "\(name) is limp", "Its motors are not holding it up.") }
        else if live.health.healthy == false { found = set(false, "\(name) needs a look", live.health.reason ?? "The robot reports a problem.") }
        else if let battery = duck.battery, battery < 15 { found = set(false, "\(name) needs charging", "\(battery)% left.") }
        else if live.captureError { found = set(false, "\(name) could not save a recording", "Check the free space on the dashboard's computer.") }
        else { found = set(true, "\(name) is well", Self.doing(duck)) }
        (well, title, detail) = found
    }
    static func doing(_ duck: Duck) -> String {
        var parts = [duck.performing.isEmpty ? duck.mood.text : duck.performing]
        if let speed = Readings.value(.speed, of: duck.live), speed >= 0.01 { parts.append(String(format: "%.2f m/s", speed)) }
        if let battery = duck.battery { parts.append("\(battery)% battery") }
        return parts.joined(separator: " · ")
    }
}

extension Safety {
    /// How far the body leans to the side and to the front, in degrees, from where gravity pulls. Right and forward are positive.
    public var lean: (side: Double, front: Double)? {
        guard let g = gravity, g.count == 3, hypot(hypot(g[0], g[1]), g[2]) > 0.5 else { return nil }
        // The trunk's x points forward and y to the left. Leaning forward lets gravity pull along +x.
        return (atan2(-g[1], -g[2]) * 180 / .pi, atan2(g[0], -g[2]) * 180 / .pi)
    }
}

extension Live {
    public struct Joint: Hashable, Sendable, Identifiable {
        public var id: Int
        public var name: String
        /// Degrees; rad/s; mA.
        public var target, measured, velocity, current: Double?
    }
    public struct Limb: Hashable, Sendable, Identifiable {
        public var name: String
        public var joints: [Joint]
        public var id: String { name }
    }
    public var limbs: [Limb] {
        let leg = ["Hip yaw", "Hip roll", "Hip pitch", "Knee", "Ankle"]
        func at(_ list: [Double]?, _ i: Int) -> Double? { list.flatMap { $0.indices.contains(i) ? $0[i] : nil } }
        return [("Left leg", leg, 0), ("Head", ["Neck pitch", "Pitch", "Yaw", "Roll", "Beak"], 5), ("Right leg", leg, 10)].map { name, names, start in
            Limb(name: name, joints: names.enumerated().map { i, joint in
                let n = start + i
                return Joint(id: n, name: joint, target: at(targets, n).map { $0 * 180 / .pi }, measured: at(joints, n).map { $0 * 180 / .pi },
                             velocity: at(velocities, n), current: at(currents, n))
            })
        }
    }
}
