import Foundation
import Observation
import os
import Testing
@testable import QuackKit

@MainActor @Suite(.serialized) struct DriveTests {
    /// A screen that asks for the map just after the link opened got none, because "watch nothing" left after it.
    @Test func whatIsWatchedLastIsToldLast() async throws {
        let (api, transport) = scriptedAPI { $0.say(.text((["type": "flock", "ducks": [["id": "duck", "name": "duck", "mode": "sim"]]] as JSON).line)) }
        let flock = Flock(api); defer { flock.stop() }
        flock.start()
        try await until { transport.sockets.first != nil }
        let socket = transport.sockets[0]
        socket.onSend = { _, text in
            guard text.contains("select") else { return }
            Task { @MainActor in flock.watch("test", .map) }
            Thread.sleep(forTimeInterval: 0.2)
        }
        socket.say(.text((["type": "state", "peer": "p", "ducks": ["duck": ScriptedFlock.duck()]] as JSON).line))
        func told() -> [[String]] {
            socket.sent.compactMap { try? JSONDecoder().decode(JSON.self, from: Data($0.utf8)) }.compactMap { $0["watch"].array?.compactMap(\.string) }
        }
        try await until { told().count == 2 }
        #expect(told() == [[], ["map"]])
    }
    @Test func walksWhileHeldAndLetsGo() async throws {
        let s = try await ScriptedFlock(); defer { s.stop() }
        let drive = Drive(s.flock, speed: 0.3)
        drive.set(.init(x: 1), from: "stick")
        drive.set(.init(turn: -0.5), from: "turn")
        try await until { s.socket.packets("drive").count >= 3 }
        #expect(drive.active)
        let last = s.socket.packets("drive").last!
        #expect(last["x"].double == 1 && last["turn"].double == -0.5 && last["speed"].double == 0.3 && last["camera"].bool == false)
        // One thumb up: the other keeps going.
        drive.set(.zero, from: "stick")
        #expect(drive.active)
        try await until { s.socket.packets("drive").last!["x"].double == 0 }
        drive.set(.zero, from: "turn")
        #expect(!drive.active)
        try await until { s.socket.packets("release").count == 1 }
        // Nothing may follow the release.
        let sent = s.socket.sent.count
        try await Task.sleep(for: .milliseconds(250))
        #expect(s.socket.sent.count == sent && s.socket.packets("release").count == 1)
        #expect(s.socket.sent.last?.contains("release") == true)
    }
    @Test func afterStopAHeldStickMustRestFirst() async throws {
        let s = try await ScriptedFlock(); defer { s.stop() }
        let drive = Drive(s.flock)
        drive.set(.init(x: 1), from: "stick")
        try await until { s.socket.packets("drive").count >= 1 }
        s.flock.show("duck")
        #expect(!drive.active)
        drive.set(.init(x: 0.9), from: "stick")
        #expect(!drive.active && drive.total.isZero)
        #expect(drive.ended(for: "stick") && !drive.ended(for: "other"))
        drive.set(.zero, from: "stick")
        #expect(!drive.ended(for: "stick"))
        drive.set(.init(x: 0.9), from: "stick")
        #expect(drive.active)
        drive.release()
    }
    /// Hands say "nothing" thirty times a second. Nobody who looks at the drive may be drawn again for that.
    @Test func restIsNoNews() async throws {
        let s = try await ScriptedFlock(); defer { s.stop() }
        let drive = Drive(s.flock), news = OSAllocatedUnfairLock(initialState: 0)
        withObservationTracking { _ = (drive.active, drive.trouble, drive.ended(for: "keys")) } onChange: { news.withLock { $0 += 1 } }
        for _ in 0..<5 { drive.set(.zero, from: "keys"); drive.set(.zero, from: "gamepad"); drive.release() }
        #expect(news.withLock { $0 } == 0)
        drive.set(.init(x: 1), from: "keys")
        #expect(news.withLock { $0 } == 1)
        drive.release()
    }
    @Test func endsWhenTheControlsChange() async throws {
        let s = try await ScriptedFlock(); defer { s.stop() }
        let drive = Drive(s.flock)
        drive.set(.init(x: 1), from: "stick")
        try await until { s.socket.packets("drive").count >= 1 }
        s.ducks["duck"] = ScriptedFlock.duck(epoch: 2)
        try await until { !drive.active }
        #expect(drive.trouble?.contains("changed") == true)
    }
    /// Somebody removes the duck that is driven. The screen then shows the others, and none of them may walk off.
    @Test func endsWhenOtherDucksTakeItsPlace() async throws {
        let s = try await ScriptedFlock(["a": ScriptedFlock.duck(), "b": ScriptedFlock.duck()]); defer { s.stop() }
        let drive = Drive(s.flock)
        s.flock.show("a")
        drive.set(.init(x: 1), from: "stick")
        try await until { s.socket.packets("drive").count >= 1 }
        s.ducks["a"] = nil
        try await until { !drive.active }
        #expect(drive.trouble?.contains("changed") == true)
        try await until { !s.socket.packets("release").isEmpty }
        #expect(s.socket.packets("drive").allSatisfy { $0["to"].object?.keys.sorted() == ["a"] })
    }
    @Test func aDuckThatJoinsDoesNotWalkOff() async throws {
        let s = try await ScriptedFlock(); defer { s.stop() }
        let drive = Drive(s.flock)
        drive.set(.init(x: 1), from: "stick")
        try await until { s.socket.packets("drive").count >= 1 }
        s.ducks["new"] = ScriptedFlock.duck()
        try await until { !drive.active }
        #expect(s.socket.packets("drive").allSatisfy { $0["to"].object?["new"] == nil })
    }
    @Test func endsWhenTheDashboardRefuses() async throws {
        let s = try await ScriptedFlock(); defer { s.stop() }
        let drive = Drive(s.flock)
        drive.set(.init(x: 1), from: "stick")
        try await until { s.socket.packets("drive").count >= 1 }
        s.socket.say(.text(#"{"type":"error","id":"","message":"Another tab is driving"}"#))
        try await until { !drive.active }
        #expect(drive.trouble == "Another tab is driving")
        // A refusal while nothing is held is nobody's business.
        drive.set(.zero, from: "stick")
        s.socket.say(.text(#"{"type":"error","id":"","message":"Late"}"#))
        try await Task.sleep(for: .milliseconds(60))
        #expect(drive.trouble == "Another tab is driving")
    }
    /// Right after a touch the phone's picture of the duck may be too old. That must not cost the touch.
    @Test func triesAgainWhenTheFirstCommandWasTooOld() async throws {
        let s = try await ScriptedFlock(); defer { s.stop() }
        let drive = Drive(s.flock), old = #"{"type":"error","id":"","message":"Control packet expired"}"#
        drive.set(.init(x: 1), from: "stick")
        try await until { s.socket.packets("drive").count >= 1 }
        s.socket.say(.text(old))
        let sent = s.socket.packets("drive").count
        try await until { s.socket.packets("drive").count > sent + 1 }
        #expect(drive.active && drive.trouble == nil)
        // With several ducks it says who.
        s.socket.say(.text(#"{"type":"error","id":"","message":"Duck, Sky: Control packet expired."}"#))
        try await Task.sleep(for: .milliseconds(80))
        #expect(drive.active && drive.trouble == nil)
        // Once it walks, a slow link ends the drive, and only a new touch starts another.
        try await Task.sleep(for: .seconds(1.3))
        s.socket.say(.text(old))
        try await until { !drive.active }
        #expect(drive.trouble == "The connection is slow. Let go and try again.")
        drive.set(.init(x: 1), from: "stick"); #expect(!drive.active)
        drive.set(.zero, from: "stick"); drive.set(.init(x: 1), from: "stick"); #expect(drive.active && drive.trouble == nil)
    }
    @Test func anotherReasonBesideAnOldCommandEndsTheDrive() async throws {
        let s = try await ScriptedFlock(); defer { s.stop() }
        let drive = Drive(s.flock)
        drive.set(.init(x: 1), from: "stick")
        try await until { s.socket.packets("drive").count >= 1 }
        s.socket.say(.text(#"{"type":"error","id":"","message":"Duck: Control packet expired. Sky: Motion is off."}"#))
        try await until { !drive.active }
        #expect(drive.trouble == "Duck: Control packet expired. Sky: Motion is off.")
    }
    @Test func endsWhenTheLinkBreaks() async throws {
        let s = try await ScriptedFlock(); defer { s.stop() }
        let drive = Drive(s.flock)
        drive.set(.init(x: 1), from: "stick")
        try await until { drive.active }
        s.socket.end(1006)
        try await until { !drive.active }
    }
    @Test func doesNotStartWhenSittingOrOff() async throws {
        let s = try await ScriptedFlock(["duck": ScriptedFlock.duck(seat: true)]); defer { s.stop() }
        let drive = Drive(s.flock)
        drive.set(.init(x: 1), from: "stick")
        try await until { !drive.active }
        #expect(drive.trouble != nil && s.socket.packets("drive").isEmpty)
        s.ducks["duck"] = ScriptedFlock.duck(armed: false)
        try await until { s.flock.duck("duck")?.live.control.armed == false }
        drive.set(.zero, from: "stick"); drive.set(.init(x: 1), from: "stick")
        try await until { !drive.active }
        #expect(drive.trouble == "Switch motion on first." && s.socket.packets("drive").isEmpty)
    }
    @Test func onlyTheDucksThatCanWalkAreDriven() async throws {
        let s = try await ScriptedFlock(["a": ScriptedFlock.duck(), "b": ScriptedFlock.duck(seat: true)]); defer { s.stop() }
        let drive = Drive(s.flock)
        drive.set(.init(turn: 1), from: "stick")
        try await until { s.socket.packets("drive").count >= 1 }
        #expect(Array(s.socket.packets("drive")[0]["to"].object!.keys) == ["a"])
        drive.release()
        try await until { s.socket.packets("release").count == 1 }
        #expect(s.socket.packets("release")[0]["to"].object?.count == 2)
    }
    @Test func drivingByCameraEndsWithThePicture() async throws {
        let s = try await ScriptedFlock(); defer { s.stop() }
        let (api, video) = scriptedAPI { $0.onSend = { socket, _ in socket.say(.data(picture())) } }
        let feed = VideoFeed("duck", api: api, timing: .init(stale: 0.15, answer: 5, tick: 0.02))
        let view = Task { await feed.hold() }; defer { view.cancel() }
        let drive = Drive(s.flock)
        drive.camera = true; drive.feeds = [feed]
        // Not before there is a picture.
        drive.set(.init(x: 1), from: "stick")
        #expect(!drive.active && drive.trouble != nil)
        drive.set(.zero, from: "stick")
        try await until { feed.state == .fresh }
        drive.set(.init(x: 1), from: "stick")
        try await until { s.socket.packets("drive").count >= 2 }
        #expect(s.socket.packets("drive").last!["camera"].bool == true)
        video.sockets.last!.onSend = nil
        try await until { !drive.active }
        #expect(drive.trouble?.contains("camera") == true)
        // The picture comes back: the held stick still has to rest first.
        drive.set(.init(x: 1), from: "stick")
        #expect(!drive.active)
    }
}

@Suite struct GamepadTests {
    @Test func restsFirst() {
        var gate = GamepadGate()
        let push = Drive.Input(x: 1)
        #expect(gate.pass(push, enabled: true).isZero, "held when it was plugged in")
        #expect(gate.pass(.zero, enabled: true).isZero)
        #expect(gate.pass(push, enabled: true) == push)
        #expect(gate.pass(push, enabled: false).isZero, "a sheet opened")
        #expect(gate.pass(push, enabled: true).isZero, "and closed with the stick still held")
        _ = gate.pass(.zero, enabled: true)
        #expect(gate.pass(push, enabled: true) == push)
        var stop = GamepadPress()
        #expect([true, true, false, true].map { stop($0) } == [true, false, false, true])
    }
    @Test func keys() {
        #expect(GamepadKey.input([.forward, .turnLeft]) == .init(x: 1, turn: 1))
        #expect(GamepadKey.input([.forward, .back]).isZero)
        #expect(GamepadKey.input([.stepRight, .back]) == .init(x: -1, y: -1))
    }
    @Test func stick() {
        let stick = GamepadStick()
        #expect(stick.shape(right: 0.1, up: 0.1) == (0, 0))
        #expect(stick.shape(right: 0, up: 1) == (0, 1))
        #expect(stick.shape(right: 0.12, up: 0.95) == (0, stick.shape(right: 0, up: hypot(0.12, 0.95)).up), "almost straight is straight")
        let corner = stick.shape(right: 1, up: -1)
        #expect(abs(hypot(corner.right, corner.up) - 1) < 0.01 && corner.up < 0)
        #expect(stick.shape(0.5) > 0 && stick.shape(0.5) < 0.5 && stick.shape(-1) == -1 && stick.shape(0.1) == 0)
        #expect(stick.shape(right: .nan, up: 0) == (0, 0))
    }
    @Test func look() {
        let reach = Reach.usual
        var look = DriveLook([0, 0.1745, -0.3491, 0], within: reach)
        #expect(look.pitch == 10 && look.yaw == -20)
        look.move(right: 1, up: 1, seconds: 0.1, within: reach)
        #expect(look.yaw < -20 && look.pitch < 10, "right and up")
        look.move(right: -1, up: -1, seconds: 100, within: reach)
        #expect(look.yaw == 170 && look.pitch == 90)
        #expect(look.params()["alpha"] == nil && look.params(alpha: 0.4)["alpha"] == 0.4 && look.params()["yaw"] == 170)
        #expect(DriveLook(nil, within: reach) == DriveLook())
    }
}

/// A clock that only moves when a test moves it, so a slow Mac changes nothing.
@MainActor private final class DriveHandClock {
    private(set) var now = Duration.zero
    private var sleepers: [(at: Duration, wake: CheckedContinuation<Void, Never>)] = []
    func sleep(_ time: Duration) async {
        let at = now + time
        await withCheckedContinuation { sleepers.append((at, $0)) }
    }
    func pass(_ time: Duration) async {
        let end = now + time
        await settle()
        while let next = sleepers.indices.min(by: { sleepers[$0].at < sleepers[$1].at }), sleepers[next].at <= end {
            let sleeper = sleepers.remove(at: next)
            now = sleeper.at
            sleeper.wake.resume()
            await settle()
        }
        now = end
    }
    /// Lets everything that can run now run on the main actor.
    private func settle() async { for _ in 0..<30 { await Task.yield() } }
    func finish() async { await pass(.seconds(60)) }
}

@MainActor @Suite struct DialTests {
    @Test func atMostOneIn70MillisecondsAndAlwaysTheLast() async {
        let clock = DriveHandClock()
        var got: [(value: Int, at: Duration)] = [], together = 0
        let dial = DriveDial<Int>(linger: .milliseconds(120), send: {
            together += 1; #expect(together == 1)
            await clock.sleep(.milliseconds(10))
            got.append(($0, clock.now)); together -= 1
        })
        dial.wait = clock.sleep
        for i in 1...40 { dial.change(i); await clock.pass(.milliseconds(5)) }
        #expect(dial.held == 40)
        await clock.pass(.milliseconds(60))
        // 10 ms on the way and 70 ms of rest: every 80 ms one, and the last value although nothing followed it.
        #expect(got.map(\.at) == [10, 90, 170, 250].map(Duration.milliseconds))
        #expect(got.first?.value == 1 && got.last?.value == 40)
        #expect(dial.held == 40)
        await clock.pass(.milliseconds(60))
        #expect(dial.held == nil)
        // It starts again after a pause.
        await clock.pass(.milliseconds(200))
        dial.change(7)
        await clock.pass(.milliseconds(20))
        #expect(got.count == 5 && got.last?.value == 7)
        await clock.finish()
    }
    @Test func aRefusalIsSaidOnce() async {
        let clock = DriveHandClock()
        var said = 0, tries = 0
        let dial = DriveDial<Int>(send: { _ in tries += 1; throw QuackError.refused("no") }, failed: { _ in said += 1 })
        dial.wait = clock.sleep
        dial.change(1); dial.change(2)
        await clock.pass(.milliseconds(200))
        #expect(said == 1 && tries == 1 && dial.held == nil)
        dial.change(3)
        await clock.pass(.milliseconds(200))
        #expect(said == 2 && tries == 2)
        dial.change(4); dial.drop()
        await clock.pass(.milliseconds(200))
        #expect(tries == 2 && dial.held == nil)
        await clock.finish()
    }
}

@Suite struct DriveGridTests {
    @Test func everyDuckIsInSight() {
        // An upright phone, the room between the bar at the top and a notice; a phone held sideways; an iPad.
        for room in [CGSize(width: 362, height: 208), CGSize(width: 362, height: 270), CGSize(width: 404, height: 170), CGSize(width: 992, height: 700)] {
            for count in 1...6 {
                let grid = DriveGrid.fit(count, in: room), rows = CGFloat((count + grid.columns - 1) / grid.columns)
                #expect(!grid.scrolls && grid.tile.width >= 96)
                #expect(grid.tile.width * CGFloat(grid.columns) + 8 * CGFloat(grid.columns - 1) <= room.width + 0.01)
                #expect(grid.tile.height * rows + 8 * (rows - 1) <= room.height + 0.01)
            }
        }
        #expect(DriveGrid.fit(2, in: CGSize(width: 362, height: 208)).columns == 2)
        #expect(DriveGrid.fit(2, in: CGSize(width: 300, height: 600)).columns == 1)
        #expect(DriveGrid.fit(3, in: CGSize(width: 362, height: 208)).columns == 3, "one row, though two would be a little bigger")
    }
    @Test func manyDucksScroll() {
        let grid = DriveGrid.fit(12, in: CGSize(width: 362, height: 208))
        #expect(grid.scrolls && grid.columns == 3 && grid.tile.width >= 96)
        #expect(DriveGrid.fit(3, in: .zero).tile.width > 0)
    }
}

@Suite struct NoticeTests {
    func duck(_ id: String = "a", real: Bool = true, motion: Bool = true, _ change: (inout Live) -> Void) -> Duck {
        var live = Live(); live.online = true; live.control = Control()
        live.safety = Safety(fallen: false, pickedUp: false, limp: false, gravity: nil); live.readiness = Readiness(homed: true, enabled: true, sitting: false)
        change(&live)
        return Duck(about: About(id: id, name: id.uppercased(), mode: real ? .robot : .sim, allowMotion: motion), live: live)
    }
    func only(_ ducks: Duck...) -> DriveNotice? { let all = DriveNotice.all(ducks); #expect(all.count == 1); return all.first }

    @Test func eachReasonHasItsWayOut() {
        #expect(DriveNotice.all([duck { $0.control.armed = true }]).isEmpty)
        let off = only(duck { _ in })
        #expect(off?.reason == "Motion is off" && off?.way == .enable && off?.asksFirst == true)
        #expect(only(duck { $0.control.paused = true; $0.control.pauseReason = "Motion is off" })?.detail == "", "said once")
        let paused = only(duck(real: false) { $0.control.paused = true; $0.control.pauseReason = "operator pressed Stop" })
        #expect(paused?.reason == "Motion is off" && paused?.detail == "operator pressed Stop" && paused?.asksFirst == false)
        #expect(only(duck { $0.control.busy = true })?.way == .takeOver)
        let friend = only(duck { $0.control.busy = true; $0.control.guest = true; $0.control.holder = "Ada" })
        #expect(friend?.way == .takeBack && friend?.reason == "Ada has control")
        #expect(only(duck { $0.control.blocked = "It has fallen over"; $0.safety?.fallen = true })?.way == .getUp)
        #expect(only(duck { $0.control.blocked = "Press Start"; $0.readiness.homed = false })?.way == .start)
        #expect(only(duck { $0.control.blocked = "Start it on its Care page."; $0.readiness.enabled = false })?.way == .openCare)
        #expect(only(duck { $0.control.blocked = "Wander is running. End it first."; $0.games = [.solo] })?.way == .endGame)
        #expect(only(duck { $0.online = false; $0.control.blocked = "The robot is off"; $0.control.busy = true })?.way == nil)
        #expect(only(duck(motion: false) { $0.control.blocked = "Monitoring only. Motion is off for this duck."; $0.safety?.fallen = true })?.way == nil)
    }
    /// A dashboard where motion is one switch for everybody says who else moves the duck, even when nobody does.
    @Test func onlyOlderDashboardsHaveSomethingToTakeOver() throws {
        func control(_ text: String) throws -> Control { try JSONDecoder().decode(Control.self, from: Data(text.utf8)) }
        let now = try control(#"{"armed": true, "paused": false, "holding": true, "keep": true, "busy": false, "holder": null, "by": null}"#)
        #expect(now.shared && now.armed && now.keep)
        #expect(try control(#"{"armed": false, "busy": true, "holder": "Ada", "guest": true}"#).shared == false)
        #expect(duck { $0.control.paused = true }.mood.text == "Motion off")
    }
    @Test func sameReasonIsSaidOnce() {
        let all = DriveNotice.all([duck("a") { _ in }, duck("b") { $0.control.busy = true }, duck("c") { _ in }, duck("d") { $0.control.armed = true }])
        #expect(all.map { $0.ducks.map(\.id) } == [["a", "c"], ["b"]])
    }
}

@Suite struct GameTests {
    @Test func news() {
        var live = Live(); live.games = [.ball, .solo]
        live.play = ["ball": ["alone": true, "phase": "approach", "at": .null, "target": [3, 4], "kicks": 1], "solo": [:]]
        let duck = Duck(about: About(id: "a", name: "A"), live: live)
        #expect(DriveGame.news(duck).map(\.detail) == ["Approach · 5.00 m away · 1 kick", ""])
        #expect(DriveGame.all.filter { $0.runs(on: duck) }.map(\.label) == ["Play ball", "Wander"])
        #expect(DriveGame.all.allSatisfy { !$0.canStart(on: duck) }, "motion is off")
    }
}

@MainActor @Suite struct ShelfTests {
    @Test func combo() {
        var c = DriveCombo(steps: ["a", "b", "c", "d"], times: 3)
        c.move(from: [0], to: 3)
        #expect(c.steps == ["b", "c", "a", "d"] && c.all.count == 12)
        c.move(from: [3], to: 0)
        #expect(c.steps == ["d", "b", "c", "a"])
        c.add("  "); #expect(c.steps.count == 4)
        for _ in 0..<100 { c.add("wait 1") }
        #expect(c.steps.count == DriveCombo.most && c.times == 1 && c.all.count == DriveCombo.most)
    }
    @Test func pinsAndCombosStay() {
        let store = UserDefaults(suiteName: "quack-shelf-test")!
        store.removePersistentDomain(forName: "quack-shelf-test")
        let shelf = DriveShelf(store), shown = DriveShelf.usual(faces: ["f1", "f2"], moves: ["m1"], sounds: ["s1"])
        #expect(shelf.pins == nil && shelf.isPinned(.init(.face, "f1"), among: shown))
        shelf.toggle(.init(.face, "f1"), among: shown)
        #expect(shelf.pins?.map(\.name) == ["f2", "s1", "m1"])
        let combo = DriveCombo(name: "Hello", steps: ["f1", "s1"])
        shelf.save(combo); shelf.save(DriveCombo(name: "hello", steps: ["s1"]))
        #expect(shelf.combos.count == 1 && shelf.combos[0].steps == ["s1"])
        shelf.toggle(.init(.combo, "hello", steps: ["s1"]), among: shown)
        let again = DriveShelf(store)
        #expect(again.combos == shelf.combos && again.pins?.count == 4)
        again.remove(again.combos[0])
        #expect(again.combos.isEmpty && again.pins?.count == 3)
        store.removePersistentDomain(forName: "quack-shelf-test")
    }
}
