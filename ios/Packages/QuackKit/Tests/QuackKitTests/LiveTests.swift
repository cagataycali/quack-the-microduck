import Foundation
import Testing
@testable import QuackKit

/// Against a real local dashboard with a simulated duck, which `scripts/kit.sh` starts and names in QUACK_TEST_URL.
/// The demo flock takes the same tests, to keep it honest. It never stands in for the real one.
@MainActor @Suite(.serialized)
struct LiveTests {
    enum Where: String, CaseIterable, Sendable { case demo, local }
    nonisolated static let places = ProcessInfo.processInfo.environment["QUACK_TEST_URL"] == nil ? [Where.demo] : Where.allCases
    func api(_ place: Where) -> API {
        place == .demo ? API(.demo, transport: DemoTransport(scenes: [])) : API(Dashboard(url: URL(string: ProcessInfo.processInfo.environment["QUACK_TEST_URL"]!)!, token: ""))
    }

    func connected(_ place: Where, _ body: (Flock) async throws -> Void) async throws {
        let api = api(place)
        let flock = Flock(api)
        flock.start(); defer { flock.stop() }
        for _ in 0..<100 where flock.connection != .open || flock.about.isEmpty { try await Task.sleep(for: .milliseconds(50)) }
        #expect(flock.connection == .open)
        try await body(flock)
    }
    @Test(arguments: places) func controls(_ place: Where) async throws {
        try await connected(place) { flock in
            let id = flock.about[0].id
            flock.show(id); flock.watch("test", .map)
            try await Remote.takeControls(of: id, on: flock)
            let looked = try await flock.send("head", ["yaw": 30, "pitch": 0, "roll": 0, "neck": 0])
            #expect(looked.contains("30"))
            let drive = Drive(flock)
            drive.set(.init(x: 1), from: "test")
            try await Task.sleep(for: .milliseconds(700))
            #expect(drive.active && flock.duck(id)!.live.control.driving)
            drive.set(.zero, from: "test")
            try await Task.sleep(for: .milliseconds(400))
            #expect(!drive.active && !flock.duck(id)!.live.control.driving)
            #expect(flock.grids[id] != nil)
            await #expect(throws: QuackError.self) { try await flock.send("move", ["name": "nonexistent"]) }
            let before = flock.duck(id)!.live.control.epoch, stopped = await flock.halt()
            #expect(stopped.contains("stopped"))
            for _ in 0..<40 where flock.duck(id)!.live.control.epoch == before { await flock.nextState() }
            #expect(flock.duck(id)!.live.control.epoch > before && !flock.duck(id)!.live.control.paused)
        }
    }
    @Test(arguments: places) func siriLikeCommand(_ place: Where) async throws {
        try await connected(place) { flock in
            Remote.shared = flock; defer { Remote.shared = nil }
            let done = try await Remote.perform(["look left", "chirp"])
            #expect(done == "Look left, chirp")
            let stopped = try await Remote.stop()
            #expect(stopped.contains("stopped"))
        }
    }
    @Test(arguments: places) func everyReadEndpoint(_ place: Where) async throws {
        let api = api(place), duck = try await api.duckRecords()[0].id
        _ = try await api.settings(); _ = try await api.agents(); _ = try await api.history(); _ = try await api.log()
        _ = try await api.runs(); _ = try await api.searchMoves(); _ = try await api.friends(); _ = try await api.recordings(duck)
        _ = try await api.links(duck); _ = try await api.gallery()
        let glance = try await Glance.load(api)
        #expect(!glance.birds.isEmpty)
    }
}
