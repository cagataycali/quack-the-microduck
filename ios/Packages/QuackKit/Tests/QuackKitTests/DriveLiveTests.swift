import Foundation
import Testing
@testable import QuackKit

/// Reaches the real dashboard, but can cut the line or make this side go silent, like a phone that leaves the Wi-Fi or hangs.
private final class DriveLine: Transport, @unchecked Sendable {
    private let lock = NSLock()
    private var open: [any Socket] = []
    private var quiet = false
    var isSilent: Bool { get { lock.withLock { quiet } } set { lock.withLock { quiet = newValue } } }
    func data(for request: URLRequest) async throws -> (Data, HTTPURLResponse) { try await API.network.data(for: request) }
    func lines(for request: URLRequest) -> AsyncThrowingStream<String, Error> { API.network.lines(for: request) }
    func socket(for request: URLRequest) -> any Socket {
        let real = API.network.socket(for: request)
        lock.withLock { open.append(real) }
        return Tap(real, self)
    }
    func cut() { lock.withLock { open }.forEach { $0.close() } }
    private final class Tap: Socket, @unchecked Sendable {
        let real: any Socket, line: DriveLine
        init(_ real: any Socket, _ line: DriveLine) { self.real = real; self.line = line }
        func send(_ frame: SocketFrame) async throws { if !line.isSilent { try await real.send(frame) } }
        func receive() async throws -> SocketFrame { try await real.receive() }
        func close() { real.close() }
    }
}

/// Everything the Drive screen sends, against the real server of the repository with its simulated duck.
@MainActor @Suite(.serialized, .enabled(if: ProcessInfo.processInfo.environment["QUACK_TEST_URL"] != nil))
struct DriveLiveTests {
    let dashboard = Dashboard(url: URL(string: ProcessInfo.processInfo.environment["QUACK_TEST_URL"] ?? "http://127.0.0.1:1")!, token: "")

    /// A connected phone that may move a standing duck.
    private func phone(_ line: DriveLine = DriveLine(), _ body: (Flock, @escaping () -> Duck) async throws -> Void) async throws {
        let flock = Flock(API(dashboard, transport: line))
        flock.start(); defer { flock.stop() }
        try await until(20) { flock.connection == .open && !flock.about.isEmpty }
        let id = flock.about[0].id
        flock.show(id)
        try await Remote.takeControls(of: id, on: flock)
        if !flock.duck(id)!.games.isEmpty { try await flock.send("play", ["on": false], to: { _ in true }) }
        if flock.duck(id)!.seat == true { try await flock.send("seat", ["name": "stand"]) }
        try await until(20) { let d = flock.duck(id)!; return d.free && d.canWalk && d.policy == "stand" }
        try await body(flock) { flock.duck(id)! }
    }
    private func moves(_ duck: Duck) -> Bool { duck.live.move?.applied.contains { abs($0) > 0.001 } == true }
    private func place(_ duck: Duck) -> [Double] { duck.simPose ?? [] }
    private func far(_ a: [Double], _ b: [Double]) -> Double { a.count == 3 && b.count == 3 ? hypot(a[0] - b[0], a[1] - b[1]) + abs(a[2] - b[2]) : .infinity }
    /// Seconds until `met`. The limits below leave room for a busy Mac: usually it is 0.1 s after letting go and 0.4 s after a lost link.
    private func seconds(_ limit: Double = 10, _ met: @MainActor () -> Bool) async throws -> Double {
        let from = ContinuousClock.now
        try await until(limit, met)
        return (ContinuousClock.now - from) / .seconds(1)
    }

    // MARK: Letting go

    @Test func everyWayWalksAndLettingGoStopsAtOnce() async throws {
        try await phone { flock, duck in
            let drive = Drive(flock, speed: 0.3)
            for (input, axis, sign) in [(Drive.Input(x: 1), 0, 1.0), (.init(x: -1), 0, -1), (.init(y: 1), 1, 1), (.init(y: -1), 1, -1), (.init(turn: 1), 2, 1), (.init(turn: -1), 2, -1)] {
                let before = place(duck())
                drive.set(input, from: "stick")
                try await until { (duck().live.move?.applied[axis] ?? 0) * sign > 0.05 }
                #expect(duck().control.driving)
                try await until { far(place(duck()), before) > 0.02 }
                drive.set(.zero, from: "stick")
                #expect(!drive.active)
                let took = try await seconds { !moves(duck()) && !duck().control.driving }
                #expect(took < 1, "letting go took \(took) s")
                // And it stays there.
                let rest = place(duck())
                try await Task.sleep(for: .milliseconds(300))
                #expect(far(place(duck()), rest) < 0.005)
            }
            // The speed is the one asked for.
            drive.speed = 0.2
            drive.set(.init(x: 1), from: "stick")
            try await until { abs((duck().live.move?.applied[0] ?? 0) - 0.2) < 0.011 }
            drive.release()
            try await until { !moves(duck()) }
            #expect(drive.trouble == nil)
        }
    }
    @Test func losingTheLinkStopsTheDuck() async throws {
        let line = DriveLine()
        try await phone { watcher, _ in
            try await phone(line) { flock, duck in
                let drive = Drive(flock), id = duck().id
                drive.set(.init(x: 1), from: "stick")
                try await until { moves(watcher.duck(id)!) }
                line.cut()
                let took = try await seconds { !moves(watcher.duck(id)!) && !watcher.duck(id)!.control.driving }
                #expect(took < 1.5, "it walked on for \(took) s")
                try await until { !drive.active }
                // The link comes back by itself; the thumb that never let go does not start it again.
                try await until(20) { flock.connection == .open && duck().ready }
                drive.set(.init(x: 1), from: "stick")
                try await Task.sleep(for: .milliseconds(400))
                #expect(!drive.active && !moves(watcher.duck(id)!))
                drive.set(.zero, from: "stick"); drive.set(.init(x: 1), from: "stick")
                try await until { moves(watcher.duck(id)!) }
                drive.release()
                try await until { !moves(watcher.duck(id)!) }
            }
        }
    }
    @Test func aPhoneThatHangsStopsTheDuck() async throws {
        let line = DriveLine()
        try await phone { watcher, _ in
            try await phone(line) { flock, duck in
                let drive = Drive(flock), id = duck().id
                drive.set(.init(x: 1), from: "stick")
                try await until { moves(watcher.duck(id)!) }
                // The line stays open, but nothing leaves the phone any more.
                line.isSilent = true
                let took = try await seconds { !moves(watcher.duck(id)!) && !watcher.duck(id)!.control.driving }
                #expect(took < 1.5, "it walked on for \(took) s")
                try await Task.sleep(for: .milliseconds(1500))
                // Back again after a while, the old hold is over: somebody else may have the duck by now.
                line.isSilent = false
                try await until { !drive.active }
                try await Task.sleep(for: .milliseconds(300))
                #expect(!moves(watcher.duck(id)!))
            }
        }
    }
    @Test func closingTheAppStopsTheDuck() async throws {
        try await phone { watcher, _ in
            try await phone { flock, duck in
                let drive = Drive(flock), id = duck().id
                drive.set(.init(turn: 1), from: "stick")
                try await until { moves(watcher.duck(id)!) }
                flock.stop()
                #expect(!drive.active)
                let took = try await seconds { !moves(watcher.duck(id)!) }
                #expect(took < 1.5, "it walked on for \(took) s")
            }
        }
    }

    // MARK: Stop

    @Test func stopEndsDrivingAndTheStickMustRest() async throws {
        try await phone { flock, duck in
            let drive = Drive(flock)
            drive.set(.init(x: 1), from: "stick")
            try await until { moves(duck()) }
            let said = await flock.halt()
            #expect(said.contains("stopped") && !drive.active)
            try await until { !moves(duck()) }
            drive.set(.init(x: 1), from: "stick")
            #expect(!drive.active, "the thumb is still down")
            // Stop leaves the motion switched on: there is nothing to resume.
            #expect(duck().ready && DriveNotice.all(flock.targets).isEmpty)
            drive.set(.zero, from: "stick"); drive.set(.init(x: 1), from: "stick")
            try await until { moves(duck()) }
            drive.release()
        }
    }
    @Test func stopFromAnotherScreenEndsTheHold() async throws {
        try await phone { other, _ in
            try await phone { flock, duck in
                let drive = Drive(flock)
                drive.set(.init(x: 1), from: "stick")
                try await until { moves(duck()) }
                await other.halt()
                try await until { !drive.active && !moves(duck()) }
                #expect(drive.trouble != nil)
            }
        }
    }
    /// Whoever presses last has the duck, and the hold before ends with the reason.
    @Test func theNewestDriveTakesTheDuck() async throws {
        try await phone { other, _ in
            try await phone { flock, duck in
                let first = Drive(other), second = Drive(flock)
                first.set(.init(turn: 1), from: "stick")
                try await until { moves(duck()) }
                second.set(.init(x: 1), from: "stick")
                try await until { !first.active }
                #expect(first.trouble == "Something newer came first.")
                try await until { second.active && duck().control.driving }
                second.release()
                try await until { !moves(duck()) }
            }
        }
    }
    @Test func aShortStepEndsByItself() async throws {
        try await phone { flock, duck in
            let before = place(duck())
            try await flock.send("combo", ["steps": ["walk forward 1"]], to: \.free)
            try await until { duck().control.combo != nil }
            try await until(20) { duck().control.combo == nil && !moves(duck()) }
            #expect(far(place(duck()), before) > 0.1)
        }
    }

    // MARK: Head, body, voice and light

    @Test func headBodyAndBeak() async throws {
        try await phone { flock, duck in
            let settings = try await flock.api.settings(), reach = settings.reach
            var look = DriveLook(duck().head, within: reach)
            for _ in 0..<5 { look.move(right: -1, up: -1, seconds: 0.05, within: reach) }
            #expect(look.yaw > 0 && look.pitch > 0)
            let dial = DriveDial<DriveLook>(send: { try await flock.send("head", $0.params(), to: \.free) }, failed: { Issue.record($0) })
            for i in 0..<12 { var next = look; next.yaw = look.yaw * Double(i) / 11; dial.change(next); try await Task.sleep(for: .milliseconds(20)) }
            try await until { abs(DriveLook(duck().head, within: reach).yaw - look.yaw) <= 2 && dial.held == nil }
            try await flock.send("aim", ["x": 0.5, "y": -0.5, "aspect": 1.33], to: \.free)
            try await until { DriveLook(duck().head, within: reach).yaw < look.yaw - 5 }
            // The head may move while it walks.
            let drive = Drive(flock)
            drive.set(.init(x: 1), from: "stick")
            try await until { moves(duck()) }
            try await flock.send("head", DriveLook().params(), to: \.free)
            #expect(drive.active)
            drive.release()
            try await until { !duck().control.driving }

            try await flock.send("pose", ["height": .number(reach.body("height").lowerBound), "roll": 5, "pitch": -5], to: \.free)
            try await until { duck().stance.height == reach.body("height").lowerBound && duck().stance.roll == 5 && duck().stance.pitch == -5 }
            try await flock.send("mouth", ["level": 0.6], to: \.free)
            try await until { duck().stance.open == 0.6 }
            try await flock.send("pose", ["height": 0, "roll": 0, "pitch": 0], to: \.free)
            try await flock.send("mouth", ["level": 0], to: \.free)
            try await until { duck().stance == Stance() }
        }
    }
    @Test func soundsLightAndVolume() async throws {
        try await phone { flock, duck in
            let settings = try await flock.api.settings()
            for sound in settings.sounds where sound != "wheee" {
                let before = duck().cue?[0].int ?? 0
                try await flock.send("sound", ["name": .string(sound)])
                try await until { (duck().cue?[0].int ?? 0) > before }
                let path = try #require(duck().cue?[1].string)
                #expect(path.contains(sound))
                #expect(try await flock.api.data(path).count > 1000)
                try await Task.sleep(for: .milliseconds(370))
            }
            // Held: told again and again, then let go. One ride is one sound.
            let before = duck().cue?[0].int ?? 0
            for _ in 0..<5 { try await flock.send("sound", ["name": "wheee", "on": true]); try await Task.sleep(for: .milliseconds(110)) }
            try await flock.send("sound", ["name": "wheee", "on": false])
            await flock.nextState()
            #expect(duck().cue?[0].int == before + 1)

            for (i, light) in settings.lights.enumerated() {
                try await flock.send("light", ["on": true, "name": .string(light), "level": .number(Double(i + 1) / 10)])
                try await until { duck().light == Light(on: true, color: light, level: Double(i + 1) / 10) }
                try await Task.sleep(for: .milliseconds(60))
            }
            try await flock.send("light", ["on": false, "name": "white", "level": 1])
            try await until { duck().light?.on == false }
            try await flock.send("volume", ["level": 0.4])
            try await until { duck().volume == 40 }
            try await Task.sleep(for: .milliseconds(60))
            try await flock.send("volume", ["level": 0.7])
        }
    }

    // MARK: Faces, moves, posture, combos and games

    @Test func facesMovesAndPosture() async throws {
        try await phone { flock, duck in
            let settings = try await flock.api.settings()
            let face = try #require(duck().expressions.first { !settings.withPosture.contains($0) }), move = try #require(duck().moves.first)
            try await flock.send("express", ["name": .string(face)], to: \.free)
            try await until { duck().control.effect == face }
            try await until(30) { duck().free && duck().policy == "stand" }
            try await flock.send("move", ["name": .string(move.name)])
            try await until { duck().control.effect == move.name }
            try await until(30) { duck().free && duck().policy == "stand" }
            try await flock.send("seat", ["name": "sit"], to: \.free)
            try await until(20) { duck().seat == true && duck().ready }
            #expect(!duck().canWalk)
            try await Task.sleep(for: .milliseconds(400))
            try await flock.send("seat", ["name": "stand"], to: \.free)
            try await until(20) { duck().seat == false && duck().canWalk }
            await #expect(throws: QuackError.self, "a simulated duck takes no photos") { try await Task.sleep(for: .milliseconds(1500)); try await flock.send("photo", to: \.free) }
        }
    }
    @Test func aComboShowsItsProgressAndStopEndsIt() async throws {
        try await phone { flock, duck in
            var combo = DriveCombo(steps: ["look left", "wait 1"], times: 2)
            combo.add(flock.focus?.moves.first?.name ?? "wait 1")
            #expect(combo.all.count == 6)
            try await flock.send("combo", ["steps": .array(DriveCombo(steps: ["look left", "look right"], times: 2).all.map(JSON.string))], to: \.free)
            try await until { duck().control.combo?.steps.count == 4 }
            try await until { duck().control.combo?.at == 2 }
            try await until(20) { duck().control.combo == nil && duck().ready }
            try await Task.sleep(for: .milliseconds(360))
            // Every basic step is one the dashboard knows.
            for step in DriveCombo.basics.flatMap(\.steps) {
                try await flock.send("combo", ["steps": [.string(step)]], to: \.free)
                // The answer comes before the state that shows it.
                await flock.nextState(); await flock.nextState()
                try await until(30) { duck().control.combo == nil && duck().ready }
                try await Task.sleep(for: .milliseconds(360))
            }
            try await flock.send("combo", ["steps": ["walk forward 5"]], to: \.canWalk)
            try await until { moves(duck()) }
            await flock.halt()
            try await until { duck().control.combo == nil && !moves(duck()) }
        }
    }
    @Test func gamesStartSpeakAndEnd() async throws {
        try await phone { flock, duck in
            for game in DriveGame.all where !game.real {
                #expect(game.canStart(on: duck()))
                try await flock.send("play", ["name": .string(game.name.rawValue), "on": true, "alone": .bool(game.alone)], to: game.canStart)
                try await until { game.runs(on: duck()) && !DriveGame.news(duck()).isEmpty }
                #expect(!game.canStart(on: duck()) && !duck().free)
                try await flock.send("play", ["on": false], to: { !$0.live.games.isEmpty })
                try await until { duck().games.isEmpty }
                try await Task.sleep(for: .milliseconds(400))
            }
            // Never offered here: a simulated duck refuses it, and then this server cannot start or end any other game.
            #expect(DriveGame.all.filter(\.real).allSatisfy { !$0.canStart(on: duck()) })
            // Stop ends a game too.
            try await Task.sleep(for: .milliseconds(400))
            try await flock.send("play", ["name": "solo", "on": true, "alone": true])
            try await until { duck().games == [.solo] }
            await flock.halt()
            try await until { duck().games.isEmpty && !moves(duck()) }
        }
    }

    // MARK: Camera

    @Test func theCameraSaysWhenThereIsNoPicture() async throws {
        let api = API(dashboard), socket = api.socket("/ws/video", query: ["duck": ""])
        try await socket.send(.text("next"))
        do { _ = try await socket.receive(); Issue.record("a simulated duck has no camera") } catch let closed as SocketClosed { #expect(closed.code == 1013) }
        let feed = VideoFeed("duck", api: api, timing: .init(gone: 2.2))
        let view = Task { await feed.hold() }; defer { view.cancel() }
        try await until(20) { feed.state == .gone }
        #expect(feed.frame == nil)
    }
}
