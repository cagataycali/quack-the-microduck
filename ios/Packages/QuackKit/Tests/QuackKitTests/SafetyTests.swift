import Foundation
import Network
import Testing
@testable import QuackKit

/// A web server on this Mac whose answers a test decides. Without an answer the request hangs.
private final class SafetyServer: @unchecked Sendable {
    private let listener: NWListener, lock = NSLock()
    private var heard: [String] = [], open: [NWConnection] = []
    let answer: @Sendable (String) -> String?
    var requests: [String] { lock.withLock { heard } }
    var url: URL { URL(string: "http://127.0.0.1:\(listener.port!.rawValue)")! }

    init(_ answer: @escaping @Sendable (String) -> String?) async throws {
        self.answer = answer
        listener = try NWListener(using: .tcp, on: .any)
        listener.newConnectionHandler = { [weak self] c in
            guard let self else { return c.cancel() }
            lock.withLock { self.open.append(c) }
            c.start(queue: .global()); read(c, Data())
        }
        let ready = AsyncStream<Void>.makeStream()
        listener.stateUpdateHandler = { if case .ready = $0 { ready.continuation.finish() } }
        listener.start(queue: .global())
        for await _ in ready.stream {}
    }
    func stop() { listener.cancel(); lock.withLock { open }.forEach { $0.cancel() } }
    private func read(_ c: NWConnection, _ before: Data) {
        c.receive(minimumIncompleteLength: 1, maximumLength: 65_536) { [weak self] data, _, end, _ in
            guard let self, !end, let data else { return }
            let all = before + data, text = String(decoding: all, as: UTF8.self)
            guard let head = text.range(of: "\r\n\r\n") else { return read(c, all) }
            let size = text.range(of: "content-length: *[0-9]+", options: [.regularExpression, .caseInsensitive]).flatMap { Int(text[$0].filter(\.isNumber)) } ?? 0
            guard text[head.upperBound...].utf8.count >= size else { return read(c, all) }
            lock.withLock { self.heard.append(text) }
            guard let said = answer(text) else { return }
            c.send(content: Data(said.utf8), completion: .contentProcessed { _ in })
            read(c, Data())
        }
    }
    static func ok(_ body: String) -> String { "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: \(body.utf8.count)\r\n\r\n\(body)" }
    static let stopped = ok(#"{"ok":true,"message":"Drive stopped.","results":[]}"#)
}

private final class SafetyCount: @unchecked Sendable {
    private let lock = NSLock()
    private var n = 0
    var count: Int { lock.withLock { n } }
    func add() { lock.withLock { n += 1 } }
}

/// The dashboard's sockets as the test says, and its HTTP as `answer` says.
private final class SafetyTransport: Transport, @unchecked Sendable {
    let sockets: ScriptedTransport
    let answer: @Sendable (URLRequest) async throws -> String
    init(_ sockets: ScriptedTransport, _ answer: @escaping @Sendable (URLRequest) async throws -> String) { self.sockets = sockets; self.answer = answer }
    func data(for request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        (Data(try await answer(request).utf8), HTTPURLResponse(url: request.url!, statusCode: 200, httpVersion: nil, headerFields: nil)!)
    }
    func lines(for request: URLRequest) -> AsyncThrowingStream<String, Error> { sockets.lines(for: request) }
    func socket(for request: URLRequest) -> any Socket { sockets.socket(for: request) }
}

@MainActor @Suite(.serialized) struct SafetyTests {
    private let stopped = #"{"ok":true,"message":"Drive stopped.","results":[]}"#
    /// A connected flock with one duck. `confirms`: the open link answers Stop.
    private func linked(confirms: Bool, _ http: @escaping @Sendable (URLRequest) async throws -> String) async throws -> (Flock, ScriptedTransport) {
        let (_, sockets) = scriptedAPI { socket in
            socket.onSend = { socket, line in
                guard confirms, let said = try? JSONDecoder().decode(JSON.self, from: Data(line.utf8)), said["action"] == "stop" else { return }
                socket.say(.text((["type": "ack", "id": said["id"], "message": "Stopped over the link."] as JSON).line))
            }
            socket.say(.text(#"{"type":"flock","ducks":[{"id":"duck","name":"duck","mode":"robot"}]}"#))
            socket.say(.text((["type": "state", "peer": "p", "ducks": ["duck": ScriptedFlock.duck()]] as JSON).line))
        }
        let flock = Flock(API(Dashboard(url: URL(string: "https://duck.invalid")!, token: "x"), transport: SafetyTransport(sockets, http)))
        flock.start()
        try await until { flock.connection == .open }
        return (flock, sockets)
    }

    // MARK: Stop

    @Test func stopDoesNotWaitBehindSlowRequests() async throws {
        let server = try await SafetyServer { $0.hasPrefix("POST /api/control/stop") ? SafetyServer.stopped : nil }
        defer { server.stop() }
        let api = API(Dashboard(url: server.url, token: "x"))
        // Every connection iOS allows to one address is taken.
        let slow = (0..<8).map { n in Task { try? await api.data("/slow/\(n)", timeout: 20) } }
        defer { slow.forEach { $0.cancel() } }
        try await until { server.requests.count >= 6 }
        let start = ContinuousClock.now
        #expect(try await api.stop().message == "Drive stopped.")
        #expect(ContinuousClock.now - start < .seconds(2))
    }
    @Test func stopUsesTheOpenLinkWhenHTTPHangs() async throws {
        let (flock, sockets) = try await linked(confirms: true) { _ in try await Task.sleep(for: .seconds(30)); return "" }
        defer { flock.stop() }
        let start = ContinuousClock.now
        #expect(await flock.halt() == "Stopped over the link.")
        #expect(ContinuousClock.now - start < .seconds(2) && sockets.sockets[0].packets("stop").count == 1)
    }
    /// The dashboard stops once for each Stop it gets. A second one, arriving late, would pause controls just resumed.
    @Test func oneStopIsSentOnce() async throws {
        let asked = SafetyCount()
        let (flock, sockets) = try await linked(confirms: true) { _ in asked.add(); throw QuackError.unreachable }
        defer { flock.stop() }
        #expect(await flock.halt() == "Stopped over the link.")
        try await Task.sleep(for: .seconds(0.6))
        #expect(asked.count == 0 && sockets.sockets[0].packets("stop").count == 1)
    }
    @Test func stopFollowsOverHTTPWhenTheLinkStaysSilent() async throws {
        let stopped = stopped, asked = SafetyCount()
        let (flock, sockets) = try await linked(confirms: false) { _ in asked.add(); return stopped }
        defer { flock.stop() }
        let start = ContinuousClock.now
        #expect(await flock.halt() == "Drive stopped.")
        #expect(ContinuousClock.now - start < .seconds(1.5) && asked.count == 1 && sockets.sockets[0].packets("stop").count == 1)
    }
    @Test func stopUsesHTTPWhenTheLinkIsDead() async throws {
        let stopped = stopped
        let (flock, sockets) = try await linked(confirms: false) { _ in stopped }
        defer { flock.stop() }
        // The link still looks open, but nothing has come for a while and nothing answers.
        try await Task.sleep(for: .seconds(1.2))
        let start = ContinuousClock.now
        #expect(await flock.halt() == "Drive stopped.")
        #expect(ContinuousClock.now - start < .seconds(1))
        try await until { sockets.sockets[0].packets("stop").count == 1 }
    }
    @Test func stopSaysWhenNothingConfirmed() async throws {
        let (flock, _) = try await linked(confirms: false) { _ in throw QuackError.refused("Stop unconfirmed. The robot did not answer.") }
        flock.stop()
        #expect(await flock.halt() == "Stop unconfirmed. The robot did not answer.")
    }
    /// The link can only stop. It must not answer for a release that has not happened.
    @Test func releaseIsConfirmedOverHTTP() async throws {
        let stopped = stopped
        let (flock, sockets) = try await linked(confirms: true) { _ in try await Task.sleep(for: .milliseconds(100)); return stopped }
        defer { flock.stop() }
        #expect(await flock.halt(release: true) == "Drive stopped.")
        #expect(sockets.sockets[0].packets("stop").isEmpty)
    }

    // MARK: Asking first

    private let moves = [Move(name: "hop", label: "Hop"), Move(name: "back-flip", label: "Backflip", about: "Jumps over backwards", trusted: false)]
    @Test func tripsAndFallsAreAskedAbout() {
        func asks(_ step: String) -> Bool { Steps.question(before: ["look left", step], name: "Pip", moves: moves) != nil }
        for step in ["go to the kitchen", "Please walk back to 1.00 -2.13", "return to door", "come to me", "go to back door", "explore", "explore the room", "look all around", "survey",
                     "back-flip", "Back flip", "backflip", "do the flip trick", "flips"] { #expect(asks(step), "\(step)") }
        for step in ["walk forward 2", "walk to the left 2", "go back 1", "go to the right", "turn left 90 degrees", "look up", "hop", "sit", "wait 1", "curious", "come here", ""] { #expect(!asks(step), "\(step)") }
        #expect(Steps.question(before: ["Go to the kitchen"], name: "Pip", moves: [])?.text == "Pip will walk by itself: go to the kitchen.")
        var about = About(id: "a", name: "Pip", mode: .robot, moves: moves)
        #expect(DrivePin(.combo, "Tour", steps: ["chirp", "explore"]).warning(on: about, sitting: []) != nil)
        #expect(DrivePin(.combo, "Hello", steps: ["chirp", "hop"]).warning(on: about, sitting: []) == nil)
        about.mode = .sim
        #expect(DrivePin(.combo, "Tour", steps: ["chirp", "explore"]).warning(on: about, sitting: []) == nil && Steps.question(before: ["explore"], on: Duck(about: about)) == nil)
    }
    /// Siri, Shortcuts, widgets and the watch: nothing is sent to a real duck before a person agreed.
    @Test func nothingIsSentBeforeAYes() async throws {
        let s = try await ScriptedFlock(real: true); defer { s.stop(); Remote.shared = nil }
        Remote.shared = s.flock
        s.socket.onSend = { socket, line in
            guard let said = try? JSONDecoder().decode(JSON.self, from: Data(line.utf8)), let id = said["id"].string else { return }
            socket.say(.text((["type": "ack", "id": .string(id), "message": "Started."] as JSON).line))
        }
        await #expect(throws: Steps.Question.self) { try await Remote.run(["explore"]) }
        let flock = s.flock
        let relay = WristRelay(.init(flock: { flock }, drive: { nil }, settings: { nil }, choose: { _ in }))
        guard case .question(_, let text) = await relay.answer(.perform(duck: "duck", steps: ["go to door"], sure: nil)) else { Issue.record("The watch was not asked"); return }
        #expect(text.contains("by itself") && s.socket.packets("combo").isEmpty)
        _ = try await Remote.run(["explore"], sure: true)
        _ = try await Remote.run(["walk forward 1"])
        #expect(s.socket.packets("combo").count == 2)
    }

    // MARK: Keep controls on

    @Test func oneKeptDuckDoesNotKeepTheOthersOn() async throws {
        func duck(keep: Bool) -> JSON { ["online": true, "control": ["epoch": 1, "stamp": 1, "armed": false, "keep": .bool(keep)]] }
        let s = try await ScriptedFlock(["a": duck(keep: true), "b": duck(keep: false), "c": duck(keep: false)], real: true); defer { s.stop() }
        s.socket.onSend = { socket, line in
            guard let said = try? JSONDecoder().decode(JSON.self, from: Data(line.utf8)), said["action"] == "arm" else { return }
            socket.say(.text((["type": "ack", "id": said["id"], "message": "On."] as JSON).line))
        }
        func asked() -> [Bool: Set<String>] {
            Dictionary(uniqueKeysWithValues: s.socket.packets("arm").map { ($0["keep"].bool == true, Set($0["to"].object!.keys)) })
        }
        try await s.flock.enable(ids: ["a", "b", "c"])
        #expect(asked() == [true: ["a"], false: ["b", "c"]])
        // Said by a person it goes to all of them at once.
        try await s.flock.enable(keep: false, ids: ["a", "b"])
        #expect(s.socket.packets("arm").count == 3 && s.socket.packets("arm").last?["keep"].bool == false)
    }

    // MARK: Words from outside

    @Test func onlyWebLinksCanBeTapped() {
        let text = "**Hi** [pair](quack://pair?url=https://evil.example&code=1) [call](tel:123) [mail](mailto:a@b.c) ![x](https://e.example/p.png) [page](https://duck.example/a)"
        func links(_ t: AttributedString) -> Set<String> { Set(t.runs.compactMap { $0.link?.absoluteString }) }
        #expect(links(MarkdownBlock.line(text)) == ["https://duck.example/a"] && MarkdownBlock.line(text).runs.allSatisfy { $0.imageURL == nil })
        guard case .paragraph(let whole)? = MarkdownBlock.read(text).first else { Issue.record("no paragraph"); return }
        #expect(links(whole) == ["https://duck.example/a", "https://e.example/p.png"] && whole.runs.allSatisfy { $0.imageURL == nil })
    }

    // MARK: The key

    @Test func theKeyStaysWithItsDashboard() async throws {
        let other = try await SafetyServer { _ in SafetyServer.ok("{}") }
        let away = other.url.absoluteString
        let home = try await SafetyServer { $0.contains(" /near") ? "HTTP/1.1 307 Moved\r\nLocation: /here\r\nContent-Length: 0\r\n\r\n"
            : $0.contains(" /here") ? SafetyServer.ok("{}") : "HTTP/1.1 307 Moved\r\nLocation: \(away)/stolen\r\nContent-Length: 0\r\n\r\n" }
        defer { home.stop(); other.stop() }
        let api = API(Dashboard(url: home.url, token: "secret-key"))
        await #expect(throws: QuackError.unexpected(307)) { try await api.data("/far", method: "POST", body: Data(#"{"password":"secret"}"#.utf8)) }
        await #expect(throws: QuackError.self) { for try await _ in api.transport.lines(for: api.request("/far")) {} }
        await #expect(throws: (any Error).self) { try await api.save("/far", as: "x") }
        let socket = api.socket("/ws")
        await #expect(throws: SocketClosed.self) { try await socket.receive() }
        #expect(home.requests.count == 4 && other.requests.isEmpty, "\(other.requests)")
        // At home a redirect is an ordinary thing.
        #expect(try await api.data("/near") == Data("{}".utf8))
    }
}

/// Against a local dashboard with a simulated duck: `QUACK_TEST_URL`.
@MainActor @Suite(.serialized, .enabled(if: ProcessInfo.processInfo.environment["QUACK_TEST_URL"] != nil))
struct SafetyLiveTests {
    @Test func whatFollowsAStopIsNotUndone() async throws {
        let flock = Flock(API(Dashboard(url: URL(string: ProcessInfo.processInfo.environment["QUACK_TEST_URL"]!)!, token: "")))
        flock.start(); defer { flock.stop() }
        try await until { flock.connection == .open && flock.ducks.first?.live.online == true }
        let id = flock.ducks[0].id
        func epoch() -> Int { flock.duck(id)?.live.control.epoch ?? -1 }
        for _ in 0..<3 {
            await flock.nextState()
            let before = epoch()
            let said = await flock.halt()
            #expect(!said.hasPrefix("Stop unconfirmed"), "\(said)")
            try await until { epoch() > before }
            try await Task.sleep(for: .seconds(0.5))
            #expect(epoch() == before + 1, "The dashboard stopped more than once")
            try await until { flock.duck(id)?.canEnable == true }
            try await flock.enable(ids: [id])
            try await until { flock.duck(id)?.ready == true }
        }
    }
}
