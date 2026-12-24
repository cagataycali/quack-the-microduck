import Foundation
import Testing
@testable import QuackKit

/// A dashboard made of the recorded messages: it streams states, remembers what it was sent and can fall silent.
final class WristBoard: Transport, @unchecked Sendable {
    let lock = NSLock()
    private var _sent: [JSON] = []
    private var _asked: [(path: String, body: JSON)] = []
    var down = false, status = 200, socketDown = false
    var change: (inout [String: JSON]) -> Void = { _ in }
    var sent: [JSON] { lock.withLock { _sent } }
    var asked: [(path: String, body: JSON)] { lock.withLock { _asked } }
    func sent(_ action: String) -> [JSON] { sent.filter { $0["action"].string == action } }
    func note(_ json: JSON) { lock.withLock { _sent.append(json) } }

    func live() -> JSON {
        var state = try! JSONDecoder().decode(JSON.self, from: fixture("state.json")).object!
        var duck = state["ducks"]!["duck"].object!
        var control = duck["control"]!.object!
        control["stamp"] = .number(ProcessInfo.processInfo.systemUptime)
        duck["control"] = .object(control)
        change(&duck)
        state["ducks"] = .object(["duck": .object(duck)])
        return .object(state)
    }
    func data(for request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        let path = request.url!.path
        lock.withLock { _asked.append((path, (try? JSONDecoder().decode(JSON.self, from: request.httpBody ?? Data())) ?? .null)) }
        if down { throw QuackError.unreachable }
        let body: Data
        switch path {
        case "/api/ducks": body = try fixture("ducks.json")
        case "/api/agents", "/api/agents/thinker/duck": body = try fixture("agents.json")
        case "/api/config": body = try fixture("config.json")
        case "/api/state":
            let flock = try JSONDecoder().decode(JSON.self, from: fixture("flock.json"))
            body = Data(JSON.object(flock["ducks"][0].object!.merging(live()["ducks"]["duck"].object!) { $1 }).line.utf8)
        case "/api/control/stop": body = Data(#"{"ok":true,"message":"Drive stopped","results":[]}"#.utf8)
        default: body = Data("{}".utf8)
        }
        return (body, HTTPURLResponse(url: request.url!, statusCode: status, httpVersion: nil, headerFields: nil)!)
    }
    func lines(for request: URLRequest) -> AsyncThrowingStream<String, Error> {
        lock.withLock { _asked.append((request.url!.path, (try? JSONDecoder().decode(JSON.self, from: request.httpBody ?? Data())) ?? .null)) }
        return AsyncThrowingStream { out in
            if self.down { return out.finish(throwing: QuackError.unreachable) }
            for line in String(decoding: (try? fixture("chat-stream.ndjson")) ?? Data(), as: UTF8.self).split(separator: "\n") { out.yield(String(line)) }
            out.finish()
        }
    }
    func socket(for request: URLRequest) -> any Socket { WristFakeSocket(self) }
}
final class WristFakeSocket: Socket, @unchecked Sendable {
    let board: WristBoard
    private var waiting: [String]
    private var closed = false
    init(_ board: WristBoard) { self.board = board; waiting = [String(decoding: try! fixture("flock.json"), as: UTF8.self)] }
    func send(_ frame: SocketFrame) async throws {
        guard case .text(let text) = frame, let json = try? JSONDecoder().decode(JSON.self, from: Data(text.utf8)) else { return }
        board.note(json)
        if let id = json["id"].string, !id.isEmpty {
            board.lock.withLock { waiting.append(#"{"type":"ack","id":"\#(id)","message":"Done \#(json["action"].string ?? "")"}"#) }
        }
    }
    func receive() async throws -> SocketFrame {
        if closed || board.socketDown { throw SocketClosed(code: 1006) }
        if let next = board.lock.withLock({ waiting.isEmpty ? nil : waiting.removeFirst() }) { return .text(next) }
        try await Task.sleep(for: .milliseconds(40))
        if closed || board.socketDown { throw SocketClosed(code: 1006) }
        return .text(board.live().line)
    }
    func close() { closed = true }
}

/// The two devices side by side.
@MainActor final class WristFakePipe: WristPipe {
    var reachable = true
    /// Messages vanish without an error, as they do when the phone goes out of range in the middle.
    var mute = false
    let relay: WristRelay
    init(_ relay: WristRelay) { self.relay = relay }
    func ask(_ ask: WristAsk, within seconds: Double) async throws -> WristAnswer {
        if mute { try await Task.sleep(for: .seconds(seconds)); throw QuackError.unreachable }
        // What travels is data, so everything must survive the trip.
        let asked: WristAsk = try #require(WristWire.open(WristAsk.self, WristWire.pack(ask)))
        return try #require(WristWire.open(WristAnswer.self, WristWire.pack(await relay.answer(asked))))
    }
    func tell(_ ask: WristAsk, failed: @escaping @MainActor () -> Void) {
        if mute { return }
        if case .drive(let m) = ask { relay.drive(m) }
    }
}

@MainActor final class TwoDevices {
    let board = WristBoard()
    let flock: Flock, drive: Drive, relay: WristRelay, pipe: WristFakePipe, watch: WristModel
    var saved: Dashboard?
    static let dashboard = Dashboard(url: URL(string: "https://duck.example.com")!, token: "secret", id: "1", name: "Phone", dashboard: "Home")
    /// `had`: what the watch was paired with before.
    init(paired: Bool = true, had: Dashboard? = nil) {
        let defaults = UserDefaults(suiteName: "wrist-tests")!
        defaults.removePersistentDomain(forName: "wrist-tests")
        flock = Flock(API(Self.dashboard, transport: board), open: "duck")
        drive = Drive(flock)
        let flock = flock, drive = drive
        let settings: Settings? = try? read("config.json")
        relay = WristRelay(.init(flock: { flock }, drive: { drive }, settings: { settings }, choose: { flock.show($0) }))
        pipe = WristFakePipe(relay)
        var keep: Dashboard? = paired ? had ?? Self.dashboard : nil
        var store: (Dashboard?) -> Void = { keep = $0 }
        watch = WristModel(store: .init(load: { keep }, save: { store($0) }, defaults: defaults), transport: board)
        saved = keep
        store = { [weak self] in self?.saved = $0 }
        watch.pipe = pipe
    }
    func start() async throws {
        flock.start()
        try await wait { self.flock.connection == .open && !self.flock.about.isEmpty }
        await watch.refresh()
    }
    func end() { watch.close(); flock.stop(); Glance.clear() }
    func wait(_ seconds: Double = 3, _ what: @MainActor () -> Bool) async throws {
        let limit = ContinuousClock.now + .seconds(seconds)
        while !what() {
            if ContinuousClock.now > limit { Issue.record("waited in vain"); return }
            try await Task.sleep(for: .milliseconds(10))
        }
    }
}

@Suite struct WristPartsTests {
    @Test func gateRefusesWhatIsLate() {
        var gate = WristGate()
        func admits(_ m: WristDrive, now: Double) -> Bool { gate.admits(m, now: now) }
        func m(_ at: Double, hold: Int = 1, _ x: Double = 1) -> WristDrive { WristDrive(duck: "d", hold: hold, at: at, input: .init(x: x)) }
        // The watch's clock is five seconds behind; only the difference between messages counts.
        #expect(admits(m(100), now: 105.05))
        #expect(admits(m(100.1), now: 105.2))
        // Held up for a second on the way, then all at once.
        #expect(!admits(m(100.2), now: 106.2))
        #expect(!admits(m(100.6), now: 106.2))
        #expect(admits(m(101.1), now: 106.2))
        // Letting go always counts, and nothing of that press afterwards.
        #expect(admits(m(100.5, 0), now: 106.3))
        #expect(!admits(m(101.2), now: 106.3))
        #expect(admits(m(101.3, hold: 2), now: 106.4))
        // A clock that was set anew after a pause does not lock the watch out.
        #expect(admits(m(120, hold: 3), now: 200))
    }
    @Test func pad() {
        #expect(WristPad.input(dx: 3, dy: -5, radius: 50).isZero)
        let ahead = WristPad.input(dx: 5, dy: -50, radius: 50)
        #expect(ahead.x == 1 && ahead.y == 0)
        #expect(WristPad.input(dx: 0, dy: 50, radius: 50).x == -1)
        // Right of the middle steps to the right, which is negative y.
        #expect(WristPad.input(dx: 90, dy: 0, radius: 50) == Drive.Input(x: 0, y: -1))
        let slow = WristPad.input(dx: 0, dy: -10, radius: 50).x
        #expect(slow > 0.3 && slow < 0.5)
        let across = WristPad.input(dx: -40, dy: -40, radius: 50)
        #expect(abs(across.x - across.y) < 0.001 && across.x > 0.6)
    }
    @Test func crownTurnsOnlyWhileItMoves() {
        var crown = WristCrown()
        #expect(crown.turn(at: 0) == 0)
        crown.moved(by: 0.01, at: 1); #expect(crown.turn(at: 1.01) >= 0.4)
        for i in 1...10 { crown.moved(by: 0.08, at: 1 + Double(i) * 0.05) }
        #expect(crown.turn(at: 1.6) == 1)
        #expect(crown.turn(at: 1.9) == 0)
        crown.moved(by: -0.05, at: 2); #expect(crown.turn(at: 2.1) < 0)
        crown.stop(); #expect(crown.turn(at: 2.1) == 0)
    }
    @Test func obstacles() throws {
        guard case .flock(let about)? = Packet.parse(try fixture("flock.json")) else { Issue.record("no flock"); return }
        func duck(real: Bool, _ change: (inout Live) -> Void) -> WristDuck {
            var who = about[0]; who.mode = real ? .robot : .sim; who.allowMotion = true
            var live = Live(); live.online = true; live.control.blocked = nil
            change(&live)
            return WristDuck(Duck(about: who, live: live))
        }
        #expect(duck(real: false) { $0.control.armed = true }.why == "")
        #expect(duck(real: true) { _ in }.way == .enable && duck(real: false) { $0.control.paused = true }.way == .resume)
        let visited = duck(real: true) { $0.control.busy = true; $0.control.guest = true; $0.control.holder = "Ada" }
        #expect(visited.why == "Ada has control" && visited.way == .takeBack)
        #expect(duck(real: true) { $0.control.blocked = "It has fallen over" }.way == .getUp)
        #expect(duck(real: true) { $0.control.blocked = "Not started"; $0.readiness.enabled = false }.way == .care)
        #expect(duck(real: true) { $0.control.blocked = "Picked up"; $0.games = [.ball] }.way == .endGame)
        #expect(duck(real: true) { $0.online = false; $0.error = "No route" }.why == "No route")
        #expect(duck(real: true) { $0.head = [0, 0.5, -.pi / 2, 0] }.yaw == -90)
    }
    @Test func actionsComeFromTheDashboard() throws {
        guard case .flock(let about)? = Packet.parse(try fixture("flock.json")) else { Issue.record("no flock"); return }
        let settings: Settings = try read("config.json")
        var live = Live(); live.online = true; live.control.blocked = nil; live.control.armed = true; live.seat = false
        let all = WristAction.all(for: Duck(about: about[0], live: live), settings)
        #expect(all.filter { $0.group == .face }.count == about[0].expressions.count)
        #expect(all.filter { $0.group == .move }.count == about[0].moves.count && all.filter { $0.group == .sound }.count == settings.sounds.count)
        #expect(all.contains { $0.label == "Sit down" } && !all.contains { $0.label == "End game" })
        #expect(Set(all.map(\.id)).count == all.count)
        #expect(all.filter { $0.group == .face && $0.question != nil }.count == settings.withPosture.count)
        // A simulated duck may play on any floor.
        #expect(!all.contains { $0.group == .game && $0.question != nil })
        var real = about[0]; real.mode = .robot
        let asked = WristAction.all(for: Duck(about: real, live: live), settings).filter { $0.group == .game && $0.question == nil }
        #expect(asked.map(\.label) == DriveGame.all.filter { !$0.walks }.map(\.label))
        live.games = [.ball]
        let playing = Duck(about: about[0], live: live), wrist = WristDuck(playing)
        #expect(WristAction.all(for: playing, settings).filter { $0.group == .game }.map(\.label) == ["End game"])
        let still = all.filter { $0.fits(wrist) && !$0.duringGames }
        #expect(still.isEmpty)
    }
}

@MainActor @Suite(.serialized) struct WristTests {
    @Test func walksWhileHeldAndStopsWithTheFinger() async throws {
        let both = TwoDevices(); defer { both.end() }
        try await both.start()
        #expect(both.watch.route == .phone && both.watch.canWalk)
        both.watch.hold.pad(.init(x: 1))
        try await both.wait { both.board.sent("drive").count > 3 }
        #expect(both.board.sent("drive").last?["x"].double == 1 && both.board.sent("release").isEmpty)
        both.watch.hold.pad(nil)
        try await both.wait(0.2) { !both.drive.active }
        #expect(!both.watch.hold.active)
        try await both.wait { both.board.sent("release").count == 1 }
    }
    /// The new key was lost on its way, and the phone already sends the new ducks. Stop would go to the old dashboard.
    @Test func asksForTheRightKeyWhenItsOwnIsForAnotherDashboard() async throws {
        let both = TwoDevices(had: .demo); defer { both.end() }
        try await both.start()
        #expect(both.saved == TwoDevices.dashboard)
        #expect(both.watch.route == .phone && both.watch.duck != nil)
    }
    @Test func letsGoWhenTheWatchFallsSilent() async throws {
        let both = TwoDevices(); defer { both.end() }
        try await both.start()
        both.watch.hold.pad(.init(x: 1))
        try await both.wait { both.drive.active }
        both.pipe.mute = true
        let since = ContinuousClock.now
        try await both.wait(1) { !both.drive.active }
        let took = ContinuousClock.now - since
        #expect(took < .milliseconds(450))
        // Only held up: the same press goes on.
        both.pipe.mute = false
        try await both.wait(1) { both.drive.active }
        both.pipe.reachable = false
        try await both.wait(1) { !both.watch.hold.active && !both.drive.active }
        #expect(both.watch.hold.trouble == "Your iPhone is out of reach.")
    }
    @Test func stopEndsThePressEvenWhileTheFingerRests() async throws {
        let both = TwoDevices(); defer { both.end() }
        try await both.start()
        both.watch.hold.pad(.init(x: 1))
        try await both.wait { both.drive.active }
        // Stop on the phone while the watch holds.
        _ = await both.flock.halt()
        try await Task.sleep(for: .milliseconds(250))
        #expect(!both.drive.active)
        await both.watch.refresh()
        #expect(!both.watch.hold.active && both.watch.hold.trouble != nil)
        both.watch.hold.pad(.init(x: 1))
        try await Task.sleep(for: .milliseconds(150))
        #expect(!both.drive.active)
        both.watch.hold.pad(nil); both.watch.hold.pad(.init(x: 1))
        try await both.wait(1) { both.drive.active }
        // Stop on the watch goes both ways at once.
        await both.watch.stop()
        #expect(!both.drive.active && both.watch.notice?.text == "Drive stopped")
        #expect(both.board.asked.contains { $0.path == "/api/control/stop" })
    }
    @Test func stopDoesNotWaitForASilentPhone() async throws {
        let both = TwoDevices(); defer { both.end() }
        try await both.start()
        both.pipe.mute = true
        let since = ContinuousClock.now
        await both.watch.stop()
        #expect(both.watch.notice?.bad == false)
        let took = ContinuousClock.now - since
        #expect(took < .seconds(1))
        both.pipe.reachable = false; both.board.down = true
        await both.watch.stop()
        #expect(both.watch.notice?.bad == true)
    }
    @Test func saysWhyADuckCannotWalk() async throws {
        let both = TwoDevices(); defer { both.end() }
        both.board.change = { duck in
            var c = duck["control"]!.object!; c["armed"] = false; c["paused"] = true; duck["control"] = .object(c)
        }
        try await both.start()
        #expect(!both.watch.canWalk && both.watch.obstacle == "Controls paused" && both.watch.way == .resume)
        both.watch.hold.pad(.init(x: 1))
        #expect(!both.watch.hold.active && both.board.sent("drive").isEmpty)
        await both.watch.enable(keep: false)
        #expect(both.board.sent("arm").count == 1)
    }
    @Test func actionsAndLooking() async throws {
        let both = TwoDevices(); defer { both.end() }
        try await both.start()
        try await both.wait { !both.watch.actions.isEmpty }
        let chirp = try #require(both.watch.actions.first { $0.group == .sound })
        await both.watch.run(chirp)
        #expect(both.board.sent("sound").count == 1 && both.watch.favourites == [chirp])
        #expect(both.watch.notice?.text == "Done sound")
        for yaw in stride(from: 0.0, through: 400, by: 10) { both.watch.look(yaw: yaw) }
        try await both.wait { both.board.sent("head").last?["yaw"].double == 170 }
        // Wishes that were overtaken never travelled.
        #expect(both.board.sent("head").count < 5)
    }
    @Test func aloneWithoutThePhone() async throws {
        let both = TwoDevices(); defer { both.end() }
        both.pipe.reachable = false
        await both.watch.refresh()
        #expect(both.watch.route == .alone && both.watch.duck?.bird.battery == 86 && !both.watch.canWalk)
        both.watch.tell("How are you?")
        try await both.wait { !both.watch.asking }
        #expect(both.watch.talk.last?.text == "Finished look left, chirp")
        #expect(both.board.asked.last { $0.path == "/api/chat/stream" }?.body["peer"].string == "")
        both.board.down = true
        await both.watch.refresh()
        #expect(both.watch.route == .offline)
        both.board.down = false; both.board.status = 401
        await both.watch.refresh()
        #expect(both.watch.route == .signedOut)
    }
    @Test func theAgentMovesTheDuckThroughThePhone() async throws {
        let both = TwoDevices(); defer { both.end() }
        try await both.start()
        both.watch.tell("  Look left  ")
        #expect(both.watch.asking && both.watch.talk.last?.question == "Look left")
        try await both.wait { !both.watch.asking }
        #expect(both.board.asked.last { $0.path == "/api/chat/stream" }?.body["peer"].string == both.flock.peer)
        #expect(!both.flock.peer.isEmpty)
    }
    @Test func theKeyComesFromThePhoneAndGoesWithIt() async throws {
        let both = TwoDevices(paired: false); defer { both.end() }
        #expect(both.watch.route == .unpaired)
        try await both.start()
        #expect(both.saved == TwoDevices.dashboard && both.watch.route == .phone && both.watch.dashboardName == "Home")
        #expect(Glance.saved()?.birds.first?.battery == 86)
        var cleared = false
        both.watch.onGlance = { cleared = $0.birds.isEmpty }
        // The system hands over an old context again at the next start. It must not undo what came after it.
        both.watch.paired(WristPairing(dashboard: nil, date: .now - 3600))
        #expect(both.saved == TwoDevices.dashboard)
        both.watch.paired(WristPairing(dashboard: nil))
        both.watch.paired(WristPairing(dashboard: TwoDevices.dashboard, date: .now - 3600))
        #expect(both.saved == nil && both.watch.route == .unpaired && both.watch.ducks.isEmpty && Glance.saved() == nil && cleared)
    }
    @Test func intentsOnTheWatchGoThroughThePhone() async throws {
        let both = TwoDevices(); defer { both.end(); Remote.phone = nil }
        try await both.start()
        Remote.phone = both.pipe
        both.pipe.reachable = false; both.pipe.mute = true
        // Without the phone a step cannot be done, and it says so instead of trying a link the watch may not have.
        await #expect(throws: QuackError.self) { try await Remote.run(["look left"], within: 0.1) }
        #expect(both.board.sent("combo").isEmpty)
    }
}

/// The watch and the phone against a real dashboard with a simulated duck.
@MainActor @Suite(.serialized, .enabled(if: ProcessInfo.processInfo.environment["QUACK_TEST_URL"] != nil))
struct WristLiveTests {
    @Test func wholeWay() async throws {
        let both = try await Self.pair()
        let (watch, pipe, flock) = (both.watch, both.pipe, both.flock)
        defer { both.end() }
        func wait(_ what: () -> Bool) async throws {
            for _ in 0..<400 where !what() { try await Task.sleep(for: .milliseconds(10)) }
            #expect(what())
        }
        await watch.refresh()
        #expect(watch.route == .phone)
        if watch.way == .resume { await watch.enable(keep: false) }
        try await wait { watch.canWalk && !watch.actions.isEmpty }
        // Walk with the finger, then let go.
        watch.hold.pad(.init(x: 1))
        try await wait { flock.duck("duck")?.live.control.driving == true }
        #expect(watch.hold.active)
        watch.hold.pad(nil)
        try await wait { flock.duck("duck")?.live.control.driving == false }
        // The head follows the crown.
        try await wait { flock.duck("duck")?.canWalk == true }
        watch.look(yaw: 40)
        try await wait { abs((watch.duck.map { _ in WristDuck(flock.duck("duck")!).yaw } ?? 0) - 40) < 3 }
        await watch.lookAhead()
        // The agent moves the duck for the watch, with the phone and without it.
        // The dashboard wants a moment between two commands.
        try await Task.sleep(for: .seconds(1))
        watch.tell("look left")
        for _ in 0..<1000 where watch.asking { try await Task.sleep(for: .milliseconds(10)) }
        #expect(watch.talk.last?.trouble == nil && watch.talk.last?.text.contains("Finished") == true, "\(watch.talk.last?.trouble ?? "") \(watch.talk.last?.text ?? "")")
        pipe.reachable = false
        try await Task.sleep(for: .seconds(5.2))
        await watch.refresh()
        #expect(watch.route == .alone && watch.duck?.id == "duck" && watch.obstacle != nil)
        watch.tell("look right")
        for _ in 0..<1000 where watch.asking { try await Task.sleep(for: .milliseconds(10)) }
        #expect(watch.talk.last?.text.contains("Finished") == true, "\(watch.talk.last?.trouble ?? "") \(watch.talk.last?.text ?? "")")
        await watch.stop()
        #expect(watch.notice?.bad == false)
        try await wait { flock.duck("duck")?.ready == true }
    }

    /// The relay on the phone's link, and the watch in front of it.
    struct Pair {
        var watch: WristModel, pipe: WristFakePipe, flock: Flock, relay: WristRelay
        @MainActor func end() { watch.close(); flock.stop(); Glance.clear(); Remote.shared = nil }
    }
    static func pair() async throws -> Pair {
        let url = URL(string: ProcessInfo.processInfo.environment["QUACK_TEST_URL"] ?? "http://127.0.0.1:1")!
        let dashboard = Dashboard(url: url, token: "", id: "local")
        let flock = Flock(API(dashboard), open: "duck"), drive = Drive(flock)
        let settings = try await flock.api.settings()
        let relay = WristRelay(.init(flock: { flock }, drive: { drive }, settings: { settings }, choose: { flock.show($0) }))
        let pipe = WristFakePipe(relay), defaults = UserDefaults(suiteName: "wrist-tests")!
        defaults.removePersistentDomain(forName: "wrist-tests")
        let watch = WristModel(store: .init(load: { dashboard }, save: { _ in }, defaults: defaults))
        watch.pipe = pipe
        Remote.shared = flock
        flock.start()
        for _ in 0..<400 where flock.connection != .open || flock.about.isEmpty { try await Task.sleep(for: .milliseconds(10)) }
        return Pair(watch: watch, pipe: pipe, flock: flock, relay: relay)
    }

    /// Every message the watch can send, answered by the phone from the real dashboard.
    @Test func everyMessage() async throws {
        let both = try await Self.pair(), relay = both.relay, flock = both.flock
        defer { both.end() }
        /// Two commands need a moment between them, and a duck that does something is busy until it is done.
        func calm() async throws {
            try await Task.sleep(for: .milliseconds(700))
            for _ in 0..<1200 where flock.duck("duck")?.ready != true { try await Task.sleep(for: .milliseconds(10)) }
        }
        /// "Wait for the current action to finish" also comes while a simulated duck settles, which its state does not
        /// show. A person presses again, and so does this.
        func words(_ ask: WristAsk) async -> String {
            var said = await once(ask)
            for _ in 0..<20 where said.contains("Wait ") { try? await Task.sleep(for: .milliseconds(500)); said = await once(ask) }
            return said
        }
        func once(_ ask: WristAsk) async -> String {
            switch await relay.answer(ask) {
            case .done(let text): return text
            case .errand(_, let text, let finished): return finished ? text : "unfinished: \(text)"
            case .failed(let why): return "failed: \(why)"
            default: return "other"
            }
        }
        #expect(!(await words(.enable(duck: "duck", keep: nil))).hasPrefix("failed"))
        try await calm()
        guard case .pairing(let pairing) = await relay.answer(.pairing) else { Issue.record("no pairing"); return }
        #expect(pairing.dashboard == flock.api.dashboard && pairing.chosen == "duck")
        guard case .state(let state) = await relay.answer(.choose(duck: "duck")) else { Issue.record("no state"); return }
        #expect(state.link == .open && state.chosen == "duck" && !state.peer.isEmpty)
        guard case .actions(let all, _, let reach) = await relay.answer(.actions(duck: "duck")) else { Issue.record("no actions"); return }
        #expect(reach.head("yaw").upperBound > 0)
        // One of each kind, as the dashboard lists them.
        for group in WristAction.Group.allCases where group != .game {
            guard let action = all.first(where: { $0.group == group }) else { continue }
            let said = await words(.act(duck: "duck", action: action.action, params: action.params))
            #expect(!said.hasPrefix("failed"), "\(action.label): \(said)")
            try await calm()
            // The body's action has a way back, such as Stand up after Sit down.
            if group == .body, let duck = flock.duck("duck"), let back = WristAction.all(for: duck, nil).first(where: { $0.group == .body }), back.id != action.id {
                #expect(!(await words(.act(duck: "duck", action: back.action, params: back.params))).hasPrefix("failed"))
                try await calm()
            }
        }
        let aimed = await words(.aim(duck: "duck", x: 0.2, y: 0, aspect: 16 / 9))
        #expect(!aimed.hasPrefix("failed"), "\(aimed)")
        try await calm()
        let looked = await words(.look(duck: "duck", yaw: 0, pitch: 0))
        #expect(!looked.hasPrefix("failed"), "\(looked)")
        try await calm()
        let done = await words(.perform(duck: "duck", steps: ["look left"], sure: nil))
        #expect(!done.hasPrefix("failed") && !done.hasPrefix("unfinished"), "\(done)")
        try await calm()
        let told = await words(.tell("look right", duck: "duck"))
        #expect(!told.isEmpty && !told.hasPrefix("failed"), "\(told)")
        #expect(!(await words(.stop)).hasPrefix("failed"))
        try await calm()
        #expect(flock.duck("duck")?.ready == true, "Stop leaves the motion switched on")
    }

    /// What Siri and the watch do over HTTPS, with the phone only lending its name.
    @Test func siriAndTheWatchAlone() async throws {
        let both = try await Self.pair(), pipe = both.pipe, watch = both.watch
        defer { both.end() }
        #expect(!(try await Remote.act("head", ["yaw": 10, "pitch": 0, "roll": 0, "neck": 0], duck: "duck", through: pipe)).isEmpty)
        try await Task.sleep(for: .seconds(1))
        #expect(try await Remote.run(["look left"], duck: "duck", sure: false, through: pipe, within: 15).finished)
        await watch.loadAgents()
        // A dashboard for trying things out keeps its agents locked, and the watch says so.
        #expect(watch.agents?.locked == true && watch.thinkerObstacle == "Not on this dashboard")
        let api = both.flock.api
        #expect(!(try await Glance.load(api)).birds.isEmpty)
        // A simulated duck has no camera, and only a real one can fall. Both must be said in words.
        do { _ = try await api.snapshot("duck"); Issue.record("A picture from a simulated duck?") } catch { #expect(!error.localizedDescription.isEmpty) }
        #expect(!(try await api.stop(["duck"], release: true).message).isEmpty)
        await both.flock.nextState()
        try await both.flock.enable(ids: ["duck"])
    }
}
