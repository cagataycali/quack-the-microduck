import CoreGraphics
import Foundation
import ImageIO
@testable import QuackKit

/// A socket the test plays the dashboard for.
final class ScriptedSocket: Socket, @unchecked Sendable {
    let path: String
    private let lock = NSLock()
    private var inbox: [SocketFrame] = [], waiting: CheckedContinuation<SocketFrame, Error>?, ended: Int?
    private var out: [String] = []
    /// Called with everything the app sends.
    var onSend: (@Sendable (ScriptedSocket, String) -> Void)?
    init(_ path: String) { self.path = path }

    var sent: [String] { lock.withLock { out } }
    var isClosed: Bool { lock.withLock { ended != nil } }
    func packets(_ action: String) -> [JSON] {
        sent.compactMap { try? JSONDecoder().decode(JSON.self, from: Data($0.utf8)) }.filter { $0["action"].string == action }
    }
    func say(_ frame: SocketFrame) {
        let c: CheckedContinuation<SocketFrame, Error>? = lock.withLock {
            if let c = waiting { waiting = nil; return c }
            inbox.append(frame); return nil
        }
        c?.resume(returning: frame)
    }
    func end(_ code: Int) {
        let c: CheckedContinuation<SocketFrame, Error>? = lock.withLock {
            guard ended == nil else { return nil }
            ended = code; defer { waiting = nil }; return waiting
        }
        c?.resume(throwing: SocketClosed(code: code))
    }
    func send(_ frame: SocketFrame) async throws {
        guard case .text(let text) = frame else { return }
        let closed = lock.withLock { () -> Int? in if ended == nil { out.append(text) }; return ended }
        if let closed { throw SocketClosed(code: closed) }
        onSend?(self, text)
    }
    func receive() async throws -> SocketFrame {
        try await withCheckedThrowingContinuation { c in
            let now: Result<SocketFrame, Error>? = lock.withLock {
                if !inbox.isEmpty { return .success(inbox.removeFirst()) }
                if let ended { return .failure(SocketClosed(code: ended)) }
                waiting = c; return nil
            }
            if let now { c.resume(with: now) }
        }
    }
    func close() { end(1000) }
}

final class ScriptedTransport: Transport, @unchecked Sendable {
    private let lock = NSLock()
    private var all: [ScriptedSocket] = []
    let onOpen: @Sendable (ScriptedSocket) -> Void
    init(_ onOpen: @escaping @Sendable (ScriptedSocket) -> Void) { self.onOpen = onOpen }
    var sockets: [ScriptedSocket] { lock.withLock { all } }
    func data(for request: URLRequest) async throws -> (Data, HTTPURLResponse) { throw QuackError.unreachable }
    func lines(for request: URLRequest) -> AsyncThrowingStream<String, Error> { AsyncThrowingStream { $0.finish() } }
    func socket(for request: URLRequest) -> any Socket {
        let s = ScriptedSocket(request.url!.path + (request.url!.query.map { "?" + $0 } ?? ""))
        lock.withLock { all.append(s) }
        onOpen(s)
        return s
    }
}
func scriptedAPI(_ onOpen: @escaping @Sendable (ScriptedSocket) -> Void) -> (API, ScriptedTransport) {
    let t = ScriptedTransport(onOpen)
    return (API(Dashboard(url: URL(string: "https://duck.invalid")!, token: "x", id: UUID().uuidString), transport: t), t)
}

/// A flock whose state the test decides. It repeats the state as a dashboard does.
@MainActor final class ScriptedFlock {
    let flock: Flock, transport: ScriptedTransport
    private let real: Bool
    var ducks: [String: JSON] { didSet { if ducks.keys != oldValue.keys { socket.say(.text(Self.about(ducks, real))) }; tell() } }
    private var beat: Task<Void, Never>?
    var socket: ScriptedSocket { transport.sockets.last { $0.path == "/ws" }! }

    nonisolated static func duck(epoch: Int = 1, armed: Bool = true, seat: Bool = false, blocked: String? = nil) -> JSON {
        ["online": true, "seat": .bool(seat), "games": [], "readiness": ["sitting": .bool(seat)],
         "control": ["epoch": .number(Double(epoch)), "stamp": 1, "armed": .bool(armed), "blocked": blocked.map(JSON.string) ?? .null]]
    }
    init(_ ducks: [String: JSON] = ["duck": ScriptedFlock.duck()], real: Bool = false) async throws {
        self.ducks = ducks; self.real = real
        let about = Self.about(ducks, real), (api, transport) = scriptedAPI { $0.say(.text(about)) }
        self.transport = transport
        flock = Flock(api)
        flock.start()
        beat = Task { [weak self] in while !Task.isCancelled { self?.tell(); try? await Task.sleep(for: .milliseconds(50)) } }
        try await until { self.flock.connection == .open && !self.flock.targets.isEmpty }
    }
    private static func about(_ ducks: [String: JSON], _ real: Bool) -> String {
        (["type": "flock", "ducks": .array(ducks.keys.sorted().map { ["id": .string($0), "name": .string($0), "mode": real ? "robot" : "sim"] })] as JSON).line
    }
    func tell() { transport.sockets.last { $0.path == "/ws" }?.say(.text((["type": "state", "peer": "p", "ducks": .object(ducks)] as JSON).line)) }
    func stop() { beat?.cancel(); flock.stop() }
}

struct TooLate: Error {}
@MainActor func until(_ seconds: Double = 10, _ met: @MainActor () -> Bool) async throws {
    let limit = ContinuousClock.now + .seconds(seconds)
    while !met() {
        if ContinuousClock.now > limit { throw TooLate() }
        try await Task.sleep(for: .milliseconds(5))
    }
}

func picture(_ width: Int = 64, _ height: Int = 48) -> Data {
    let c = CGContext(data: nil, width: width, height: height, bitsPerComponent: 8, bytesPerRow: 0, space: CGColorSpaceCreateDeviceRGB(),
                      bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)!
    c.setFillColor(red: 0.9, green: 0.6, blue: 0.1, alpha: 1); c.fill(CGRect(x: 0, y: 0, width: width, height: height))
    let data = NSMutableData(), to = CGImageDestinationCreateWithData(data, "public.jpeg" as CFString, 1, nil)!
    CGImageDestinationAddImage(to, c.makeImage()!, nil); CGImageDestinationFinalize(to)
    return data as Data
}
