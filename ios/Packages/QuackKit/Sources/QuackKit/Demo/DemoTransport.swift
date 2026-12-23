import Foundation

/// The demo flock: a pretend dashboard inside the app that answers the same requests as a real one.
/// It lets people try Quack without a robot, and gives App Review, screenshots and tests something to show.
/// Everything happens in `DemoWorld`; this only carries requests to it and answers back.
public final class DemoTransport: Transport, @unchecked Sendable {
    public static let shared = DemoTransport()
    let world: DemoWorld

    /// `scenes` puts ducks into states that are hard to reach by hand, for screenshots and tests: see `DemoWorld.Scene`.
    /// In debug builds the launch argument `-demoScene fallen,low` does the same.
    public init(seed: UInt64 = 7, scenes: [String]? = nil) {
        var wanted = scenes ?? []
        #if DEBUG
        if scenes == nil { wanted = UserDefaults.standard.string(forKey: "demoScene")?.split(separator: ",").map(String.init) ?? [] }
        #endif
        world = DemoWorld(seed: seed, scenes: Set(wanted.compactMap(DemoWorld.Scene.init)))
    }

    public func data(for request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        try Task.checkCancellation()
        let answer = await world.answer(DemoRequest(request))
        try Task.checkCancellation()
        let response = HTTPURLResponse(url: request.url ?? Dashboard.demo.url, statusCode: answer.status, httpVersion: "HTTP/1.1",
                                       headerFields: ["Content-Type": answer.type])!
        return (answer.body, response)
    }
    public func lines(for request: URLRequest) -> AsyncThrowingStream<String, Error> {
        AsyncThrowingStream { out in
            let job = Task {
                do {
                    try await world.chat(DemoRequest(request)) { out.yield($0.compact) }
                    out.finish()
                } catch let refused as DemoRefused { out.finish(throwing: QuackError.refused(refused.text)) } catch { out.finish(throwing: error) }
            }
            out.onTermination = { _ in job.cancel() }
        }
    }
    public func socket(for request: URLRequest) -> any Socket {
        let line = DemoLine()
        Task { [world] in await world.serve(line, DemoRequest(request)) }
        return DemoSocket(line)
    }
}

/// Why the demo dashboard will not do something, in the real dashboard's words.
struct DemoRefused: Error { var text: String; var status = 409; init(_ text: String, status: Int = 409) { self.text = text; self.status = status } }

struct DemoRequest: Sendable {
    var method: String
    /// "/api/ducks/plum" is ["ducks", "plum"].
    var path: [String]
    var query: [String: String] = [:]
    var body: JSON = .null
    var whole: String

    init(_ request: URLRequest) {
        let parts = request.url.flatMap { URLComponents(url: $0, resolvingAgainstBaseURL: false) }
        method = request.httpMethod ?? "GET"
        whole = parts?.path ?? "/"
        path = whole.split(separator: "/").map(String.init)
        if path.first == "api" { path.removeFirst() }
        for item in parts?.queryItems ?? [] { query[item.name] = item.value }
        if let data = request.httpBody { body = JSON(parsing: data) ?? .null }
    }
}
struct DemoAnswer: Sendable {
    var status = 200
    var type = "application/json"
    var body: Data
    init(_ json: JSON, status: Int = 200) { body = Data(json.compact.utf8); self.status = status }
    init(_ data: Data, type: String) { body = data; self.type = type }
}

/// The app's end of a socket. It hangs up when nobody holds it any more, so a forgotten screen cannot keep the demo running.
final class DemoSocket: Socket, @unchecked Sendable {
    let line: DemoLine
    init(_ line: DemoLine) { self.line = line }
    deinit { line.end(1001) }
    func send(_ frame: SocketFrame) async throws { guard line.inbox.put(frame) else { throw SocketClosed(code: line.outbox.code ?? 1006) } }
    func receive() async throws -> SocketFrame {
        guard let frame = await line.outbox.next() else { throw SocketClosed(code: line.outbox.code ?? 1006) }
        return frame
    }
    func close() { line.end(1000) }
}
/// The world's end: it reads `inbox` and answers with `tell`.
final class DemoLine: @unchecked Sendable {
    let inbox = DemoMailbox(), outbox = DemoMailbox()
    var isOpen: Bool { outbox.code == nil }
    func tell(_ json: JSON) { outbox.put(.text(json.compact)) }
    func tell(_ data: Data) { outbox.put(.data(data)) }
    /// How everything is now. It takes the place of an older one that nobody has read yet, so a slow reader never acts on the past.
    func tell(state json: JSON) { outbox.put(.text(json.compact), state: true) }
    /// Whoever has not read what was sent before still gets it.
    func end(_ code: Int) { inbox.close(code); outbox.close(code) }
}

/// A queue with one reader. A reader that stopped reading loses the oldest messages, as it would lose the link on a network.
final class DemoMailbox: @unchecked Sendable {
    private let lock = NSLock()
    private var waiting: [(frame: SocketFrame, state: Bool)] = []
    private var reader: CheckedContinuation<SocketFrame?, Never>?
    private var ended: Int?
    static let most = 400

    var code: Int? { lock.withLock { ended } }

    @discardableResult
    func put(_ frame: SocketFrame, state: Bool = false) -> Bool {
        let (open, reader): (Bool, CheckedContinuation<SocketFrame?, Never>?) = lock.withLock {
            guard ended == nil else { return (false, nil) }
            if let reader = self.reader { self.reader = nil; return (true, reader) }
            if state { waiting.removeAll { $0.state } }
            waiting.append((frame, state))
            if waiting.count > Self.most { waiting.removeFirst(waiting.count - Self.most) }
            return (true, nil)
        }
        reader?.resume(returning: frame)
        return open
    }
    func close(_ code: Int) {
        let reader: CheckedContinuation<SocketFrame?, Never>? = lock.withLock {
            if ended == nil { ended = code }
            defer { self.reader = nil }
            return self.reader
        }
        reader?.resume(returning: nil)
    }
    /// The next message, or nil when the other side has ended or this task was cancelled.
    func next() async -> SocketFrame? {
        await withTaskCancellationHandler {
            await withCheckedContinuation { (c: CheckedContinuation<SocketFrame?, Never>) in
                let now: SocketFrame?? = lock.withLock {
                    if !waiting.isEmpty { return .some(waiting.removeFirst().frame) }
                    if ended != nil || Task.isCancelled { return .some(nil) }
                    reader?.resume(returning: nil)
                    reader = c
                    return .none
                }
                if case .some(let frame) = now { c.resume(returning: frame) }
            }
        } onCancel: {
            let reader: CheckedContinuation<SocketFrame?, Never>? = lock.withLock { defer { self.reader = nil }; return self.reader }
            reader?.resume(returning: nil)
        }
    }
    /// Waits at most `seconds`; nil also when nothing came.
    func next(within seconds: Double) async -> SocketFrame? {
        await withTaskGroup(of: SocketFrame?.self) { group in
            group.addTask { await self.next() }
            group.addTask { try? await Task.sleep(for: .seconds(seconds)); return nil }
            defer { group.cancelAll() }
            return await group.next() ?? nil
        }
    }
}
