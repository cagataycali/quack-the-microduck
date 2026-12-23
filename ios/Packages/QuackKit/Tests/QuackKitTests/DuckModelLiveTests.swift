import Foundation
import simd
import Testing
@testable import QuackKit

/// Everything the Duck tab reads and sends, against the real dashboard with a simulated duck.
@MainActor @Suite(.serialized, .enabled(if: ProcessInfo.processInfo.environment["QUACK_TEST_URL"] != nil))
struct DuckModelLiveTests {
    let api = API(Dashboard(url: URL(string: ProcessInfo.processInfo.environment["QUACK_TEST_URL"] ?? "http://127.0.0.1:1")!, token: ""))
    let rest = DuckModelTests.duck.rest

    private func connected(_ body: (Flock, String) async throws -> Void) async throws {
        let flock = Flock(api)
        flock.start(); defer { flock.stop() }
        try await until { flock.connection == .open && !flock.about.isEmpty }
        let id = flock.about[0].id
        flock.show(id)
        try await Remote.takeControls(of: id, on: flock)
        try await body(flock, id)
    }
    private func until(_ seconds: Double = 20, _ done: () -> Bool) async throws {
        let limit = ContinuousClock.now + .seconds(seconds)
        while !done() {
            guard ContinuousClock.now < limit else { Issue.record("waited \(seconds) s in vain"); return }
            try await Task.sleep(for: .milliseconds(20))
        }
    }

    /// A move may last a little longer than the dashboard's state says; then it asks to wait, and a person tries again.
    private func play(_ pin: DrivePin, on flock: Flock, _ id: String) async throws -> String {
        let limit = ContinuousClock.now + .seconds(30)
        while true {
            try await until { flock.duck(id).map(pin.isAble) == true }
            do { return try await flock.send(pin.action, pin.parameters, to: { $0.id == id && pin.isAble($0) }) } catch QuackError.refused(let why) where why.hasPrefix("Wait ") && ContinuousClock.now < limit {
                try await Task.sleep(for: .milliseconds(200))
            }
        }
    }

    /// The model that draws the duck and the server that moves it agree on joints, pose and beak.
    @Test func poseFollowsTheDuck() async throws {
        try await connected { flock, id in
            @MainActor func pose() -> DuckPose { DuckPose(flock.duck(id)!.live, rest: rest) }
            // Until the first live state is here, the duck is drawn as it stands at rest.
            try await until { flock.duck(id)?.live.joints?.isEmpty == false && pose().joints != rest }
            let start = pose()
            #expect(start.joints.count == 15)
            try await flock.send("mouth", ["level": 1], to: \.free)
            try await until { pose().joints[DuckModel.beak] > 0.3 }
            let open = pose()
            let beak = DuckModelTests.duck.bones.count - 1
            let tip = DuckModelTests.duck.pieces.first { $0.bone == beak }!.positions.min { $0.z < $1.z }!
            #expect(DuckModelTests.duck.frames(open.joints)[beak](tip).z < DuckModelTests.duck.frames(rest)[beak](tip).z - 0.01)
            // A walk with a turn moves it and turns it the same way.
            let drive = Drive(flock)
            drive.set(.init(x: 1, turn: 1), from: "test")
            try await until { flock.duck(id)!.doings().contains { $0.kind == .walk } }
            try await until { pose().heading > start.heading + 0.1 && simd_distance(pose().place, start.place) > 0.05 }
            drive.set(.zero, from: "test")
            _ = await flock.halt()
        }
    }
    /// The favourites a new person starts with all work, one after the other.
    @Test func favourites() async throws {
        let settings = try await api.settings()
        try await connected { flock, id in
            let about = flock.about[0], store = UserDefaults(suiteName: "DuckModelLiveTests")!
            store.removePersistentDomain(forName: "DuckModelLiveTests")
            let shown = DriveShelf(store).shown(on: about, sounds: settings.sounds)
            #expect(Set(shown.map(\.kind)) == [.face, .sound, .move])
            for pin in shown where pin.warning(on: about, sitting: settings.withPosture) == nil {
                let answer = try await play(pin, on: flock, id)
                #expect(!answer.isEmpty)
                // The answer comes before the state that says it is busy.
                await flock.nextState()
            }
            #expect(DrivePin(.face, settings.withPosture[0]).warning(on: about, sitting: settings.withPosture) != nil)
        }
    }
    @Test func comboAndGameShowUp() async throws {
        let sound = try await api.settings().sounds[0]
        try await connected { flock, id in
            await flock.nextState()
            let pin = DrivePin(.combo, "Hello", steps: ["look left", sound, "wait 1"])
            _ = try await play(pin, on: flock, id)
            try await until { flock.duck(id)!.doings().first { $0.kind == .combo }.map { $0.detail.hasSuffix("of 3") && $0.progress ?? 0 > 0 } ?? false }
            try await until { flock.duck(id)!.free }
            try await flock.send("play", ["name": "ball", "on": true, "alone": true])
            try await until { flock.duck(id)!.doings().contains { $0.kind == .game } }
            try await until { flock.duck(id)!.live.simRoom?.count == 4 }
            // The End button of the Duck tab.
            try await flock.send("play", ["on": false], to: { $0.live.online && !$0.live.games.isEmpty })
            try await until { flock.duck(id)!.live.games.isEmpty }
        }
    }
    @Test func agentsAndGlance() async throws {
        let info = try await api.agents()
        let id = try #require(info.thinkers.keys.first)
        // A preview never spends money: it says so, and the app shows its words.
        #expect(info.locked && info.thinkers[id]?.on == false)
        var wish = info.thinkers[id]!.settings
        wish.on = true
        await #expect(throws: QuackError.self) { _ = try await api.set(thinker: wish, for: id) }
        try await connected { flock, id in
            try await until { let bird = Glance.Bird(flock.duck(id)!); return bird.online && bird.battery != nil && !bird.mood.isEmpty }
        }
    }
}
