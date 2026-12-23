import Foundation
import Testing
@testable import QuackKit

/// Both devices show the demo flock, and each app has one of its own inside.
@MainActor @Suite(.serialized) struct WristDemoTests {
    @MainActor private final class Pair {
        let flock: Flock, drive: Drive, pipe: WristFakePipe, watch: WristModel
        init(scenes: [String]) {
            let flock = Flock(API(.demo, transport: DemoTransport(seed: 3, scenes: scenes))), drive = Drive(flock)
            let defaults = UserDefaults(suiteName: "wrist-demo-tests")!
            defaults.removePersistentDomain(forName: "wrist-demo-tests")
            self.flock = flock; self.drive = drive
            pipe = WristFakePipe(WristRelay(.init(flock: { flock }, drive: { drive }, settings: { nil }, choose: { flock.show($0) })))
            watch = WristModel(store: .init(load: { .demo }, save: { _ in }, defaults: defaults))
            watch.pipe = pipe
        }
        func start() async throws {
            flock.start()
            for _ in 0..<300 where flock.connection != .open || flock.about.isEmpty { try await Task.sleep(for: .milliseconds(10)) }
            await watch.refresh()
        }
        func end() { watch.close(); flock.stop(); Glance.clear() }
    }

    @Test func theWatchUsesThePhonesFlock() async throws {
        let pair = Pair(scenes: ["armed"]); defer { pair.end() }
        try await pair.start()
        #expect(pair.watch.route == .phone)
        let id = try #require(pair.watch.duck?.id)
        #expect(pair.flock.duck(id)?.live.control.holding == true)
        // Over HTTP on a real dashboard. In a flock of its own the watch would release a duck that nobody shows.
        await pair.watch.release()
        for _ in 0..<200 where pair.flock.duck(id)?.live.control.holding == true { try await Task.sleep(for: .milliseconds(10)) }
        #expect(pair.flock.duck(id)?.live.control.holding == false)
    }
    /// WatchConnectivity carries at most 64 KB in a message.
    @Test func thePictureFitsIntoAMessage() async throws {
        let pair = Pair(scenes: []); defer { pair.end() }
        try await pair.start()
        let picture = try await pair.watch.picture()
        #expect(!picture.isEmpty)
        #expect(WristWire.pack(WristAnswer.demo(status: 200, body: picture)).count < 60_000)
    }
    @Test func itAnswersThroughThePhoneAndAlone() async throws {
        let pair = Pair(scenes: []); defer { pair.end() }
        try await pair.start()
        for near in [true, false] {
            pair.pipe.reachable = near
            pair.watch.tell("How are you?")
            for _ in 0..<2000 where pair.watch.asking { try await Task.sleep(for: .milliseconds(10)) }
            #expect(pair.watch.talk.last?.text.isEmpty == false, "near: \(near)")
            #expect(pair.watch.talk.last?.trouble == nil)
        }
    }
}
