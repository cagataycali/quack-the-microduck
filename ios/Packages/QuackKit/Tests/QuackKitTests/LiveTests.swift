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
            // Biscuit, first in the practice flock, is a real duck: a person switches it on.
            if flock.duck(id)?.canEnable == true { try await flock.enable(ids: [id]) }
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
    /// An older dashboard says nothing of suggestions, and then the app shows its own. A newer one tells them before the
    /// first state, so the row does not change right after the app was opened.
    @Test(arguments: places) func suggestions(_ place: Where) async throws {
        try await connected(place) { flock in
            let id = flock.about[0].id
            flock.show(id); await flock.nextState(); await flock.nextState()
            @MainActor func say(_ text: String) async throws {
                for try await _ in flock.api.ask(text, peer: flock.peer) {}
                for _ in 0..<3 { await flock.nextState() }
            }
            do { try await flock.api.clearChips(id) } catch {
                #expect(place == .local, "\(error)")
                print("This dashboard knows no suggestions: \(error.localizedDescription)")
                try await say("suggest Battery? | Go home = Walk back to your charger")
                #expect(flock.chips == Chips() && flock.connection == .open)
                return
            }
            #expect(flock.chips == Chips())
            try await say(place == .demo ? "Where are you?" : "suggest Battery? | Go home = Walk back to your charger")
            let own = flock.chips.suggested(for: id)
            if place == .local { #expect(own == [Chip("Battery?"), Chip("Go home", say: "Walk back to your charger")]) }
            #expect(!own.isEmpty && flock.chips.all.isEmpty)
            // Another screen has them at once, and one that was taken is gone everywhere.
            let other = Flock(flock.api, open: id)
            other.start(); defer { other.stop() }
            for _ in 0..<100 where other.connection != .open { try await Task.sleep(for: .milliseconds(50)) }
            #expect(other.chips == flock.chips)
            let taken = try #require(own.last)
            try await say(taken.say)
            #expect(!flock.chips.suggested(for: id).contains(taken))
            for _ in 0..<3 { await other.nextState() }
            #expect(other.chips == flock.chips)
            try await flock.api.clearChips(id)
            for _ in 0..<3 { await flock.nextState() }
            #expect(flock.chips == Chips())
            await #expect(throws: QuackError.self) { try await flock.api.clearChips("nobody") }
        }
    }
    @Test(arguments: places) func siriLikeCommand(_ place: Where) async throws {
        try await connected(place) { flock in
            Remote.shared = flock; defer { Remote.shared = nil }
            if flock.ducks[0].canEnable { try await flock.enable(ids: [flock.ducks[0].id]) }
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
