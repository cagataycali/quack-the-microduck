import Foundation

/// The ducks at one moment, and which of them are meant. `Flock` has two of these: one with everything, which changes
/// about 15 times a second, and `Flock.calm`.
public struct Flockmates: Sendable {
    var about: [About]
    var live: [String: Live]
    var open: String?
    var left: Set<String>

    public var ducks: [Duck] { about.map { Duck(about: $0, live: live[$0.id] ?? Live()) } }
    public func duck(_ id: String) -> Duck? { about.first { $0.id == id }.map { Duck(about: $0, live: live[id] ?? Live()) } }
    /// The one duck shown, when there is one.
    public var focus: Duck? { about.count == 1 ? duck(about[0].id) : open.flatMap(duck) }
    /// The ducks a command goes to.
    public var targets: [Duck] { focus.map { [$0] } ?? ducks.filter { !left.contains($0.id) } }
}

extension Live {
    /// The same duck without its streaming readings: no joints, no movement, no sensors, no map, whole percents. What is
    /// left says what the duck is doing and may do, and changes only when that does.
    var calmed: Live {
        var one = self
        one.joints = nil; one.targets = nil; one.velocities = nil; one.currents = nil; one.head = nil
        one.simPose = nil; one.simBody = nil; one.simRoom = nil
        one.t = 0; one.loop = nil; one.move = nil; one.safety?.gravity = nil
        one.health.cpuTempC = nil; one.health.motors = nil
        one.health.battery = health.battery.map { Health.Battery(percent: $0.percent.rounded(), volts: nil) }
        one.play = .null; one.sees = []; one.found = found.map { Found(words: $0.words) }; one.nearby = []; one.stance = Stance(); one.recording = recording.map { _ in 0 }; one.cue = nil
        one.control.stamp = 0
        one.map = nil; one.depth = nil; one.pad = nil; one.updates = nil; one.diagnostics = nil; one.imu = nil
        return one
    }
}
