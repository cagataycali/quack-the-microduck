import Foundation
import Observation
import Testing
@testable import QuackKit

/// What the app may do 15 times a second, and what it may not.
@Suite @MainActor struct SpeedTests {
    /// Three ducks that walk: every message has other joints, another place, another current and another age.
    private static func state(_ n: Int, mood: String = "walk", ducks: Int = 3) -> String {
        let x = Double(n) * 0.01
        let joints = JSON.array((0..<15).map { .number(x + Double($0) * 0.1) })
        let duck: JSON = [
            "online": true, "policy": .string(mood), "joints": joints, "targets": joints, "velocities": joints, "currents_ma": joints, "head": [0.1, 0.2, .number(x), 0],
            "sim_pose": [.number(x), 0, .number(x)], "sim_body": [0.1, 1, 0, 0, .number(x)], "t": .number(x), "loop": ["hz": .number(50 + x), "missed": 0],
            "move": ["applied": [.number(x), 0, 0], "requested": [0.2, 0, 0], "limited_by": []],
            "safety": ["fallen": false, "picked_up": false, "limp": false, "gravity": [.number(x), 0, -1]],
            "health": ["healthy": true, "cpu_temp_c": .number(50 + x), "motors": ["max_c": .number(40 + x), "hottest": "left knee"], "battery": ["percent": .number(86 + x / 100), "volts": .number(7.9 - x / 100)]],
            "readiness": ["homed": true, "enabled": true], "seat": false, "camera": true, "recording": .number(x),
            "control": ["epoch": 1, "stamp": .number(x), "armed": true, "blocked": ""],
        ]
        return JSON.object(["type": "state", "peer": "me", "chat": 0, "calls": "", "working": "",
                            "ducks": .object(Dictionary(uniqueKeysWithValues: (0..<ducks).map { ("duck\($0)", duck) }))]).line
    }
    private static func flock(_ ids: [String]) -> String {
        JSON.object(["type": "flock", "ducks": .array(ids.map { ["id": .string($0), "name": .string($0.titled), "color": "cream", "mode": "sim"] })]).line
    }

    private static func link(_ about: String, _ first: String, open: String? = nil) async throws -> (Flock, ScriptedSocket) {
        let (api, line) = scriptedAPI { $0.say(.text(about)); $0.say(.text(first)) }
        let flock = Flock(api, open: open)
        flock.start()
        for _ in 0..<200 where flock.connection != .open || flock.about.isEmpty { try await Task.sleep(for: .milliseconds(10)) }
        return (flock, try #require(line.sockets.first))
    }

    /// Counts how often a view that reads `what` would be built.
    private final class Built {
        var times = 0
        func watch(_ what: @escaping @MainActor () -> Void) {
            withObservationTracking { MainActor.assumeIsolated { what() } } onChange: { Task { @MainActor in self.times += 1; self.watch(what) } }
        }
    }

    @Test func calmReadersAreLeftAlone() async throws {
        let (flock, socket) = try await Self.link(Self.flock(["duck0", "duck1", "duck2"]), Self.state(0))
        defer { flock.stop() }
        let live = Built(), calm = Built()
        live.watch { _ = flock.targets.map(\.mood.text) }
        calm.watch { _ = (flock.calm.targets.map(\.mood.text), flock.calm.duck("duck1")?.battery, flock.calm.focus?.name, flock.whyNot) }
        func send(_ n: Int, _ mood: String = "walk") async throws {
            socket.say(.text(Self.state(n, mood: mood)))
            for _ in 0..<200 where flock.duck("duck2")?.live.simPose?.first != Double(n) * 0.01 { try await Task.sleep(for: .milliseconds(5)) }
            for _ in 0..<5 { await Task.yield() }
        }
        for n in 1...20 { try await send(n) }
        #expect(live.times >= 15 && calm.times == 0)
        // What it does and how it is still arrives at once, also there.
        try await send(21, "sit")
        for _ in 0..<200 where calm.times == 0 { try await Task.sleep(for: .milliseconds(5)) }
        #expect(calm.times == 1 && flock.calm.targets.map(\.mood.text) == flock.targets.map(\.mood.text))
        #expect(flock.calm.targets.map(\.ready) == [true, true, true] && flock.calm.targets.map(\.battery) == flock.targets.map(\.battery))
    }

    @Test func aDuckThatIsNamedTwiceOrLeaves() async throws {
        let (flock, socket) = try await Self.link(Self.flock(["duck0", "duck1", "duck1"]), Self.state(0, ducks: 2), open: "duck1")
        defer { flock.stop() }
        #expect(flock.about.map(\.id) == ["duck0", "duck1"] && flock.focus?.id == "duck1")
        _ = flock.fire("drive", ["x": 1], to: { _ in true })
        // Its screen is open while it goes away.
        socket.say(.text(Self.flock(["duck0"]))); socket.say(.text(Self.state(1, ducks: 1)))
        for _ in 0..<200 where flock.live.count > 1 { try await Task.sleep(for: .milliseconds(10)) }
        #expect(flock.duck("duck1") == nil && flock.calm.duck("duck1") == nil && flock.calm.ducks.count == 1 && flock.focus?.id == "duck0")
    }

    /// Prints what one message costs. It asserts only that nothing is lost; a time would fail on a busy Mac.
    @Test func costOfAMessage() throws {
        let data = Data(Self.state(3).utf8), clock = ContinuousClock()
        var parsed: Packet?
        let decode = clock.measure { for _ in 0..<100 { parsed = Packet.parse(data) } }
        guard case .state(let s)? = parsed else { Issue.record("no state"); return }
        let calm = clock.measure { for _ in 0..<100 { for one in s.ducks.values { _ = one.calmed == one } } }
        print("SPEED \(data.count) bytes, decode \(decode / 100), calm copy and comparison \(calm / 100)")
        #expect(s.ducks.count == 3)
    }
}
