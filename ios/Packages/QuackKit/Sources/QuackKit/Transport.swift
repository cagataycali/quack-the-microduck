import Foundation

public enum SocketFrame: Sendable, Equatable { case text(String), data(Data) }

/// The socket ended. 4401 means this phone's key no longer works.
public struct SocketClosed: Error, Sendable { public var code: Int; public init(code: Int) { self.code = code } }

public protocol Socket: AnyObject, Sendable {
    func send(_ frame: SocketFrame) async throws
    func receive() async throws -> SocketFrame
    func close()
}

/// How the app reaches a dashboard: the network, or the demo flock inside the app.
public protocol Transport: Sendable {
    func data(for request: URLRequest) async throws -> (Data, HTTPURLResponse)
    /// The lines of a streamed answer. Throws `QuackError` when the status is not 200.
    func lines(for request: URLRequest) -> AsyncThrowingStream<String, Error>
    func socket(for request: URLRequest) -> any Socket
}

public enum QuackError: LocalizedError, Equatable, Sendable {
    /// The dashboard's own words.
    case refused(String)
    case signedOut
    case unreachable
    case unexpected(Int)
    /// This would go to an AI service, and the person has not said yes to that yet. The app asks and does it again.
    case askFirst(Sharing)
    var asksFirst: Bool { if case .askFirst = self { return true }; return false }
    var isForPhone: Bool { asksFirst || self == .unreachable }
    public var errorDescription: String? {
        switch self {
        case .refused(let text): return text
        case .signedOut: return "This phone is no longer paired. Scan a new code from the dashboard."
        case .unreachable: return "The dashboard cannot be reached. Check your connection."
        case .unexpected(let status): return "The dashboard answered with an error (\(status))."
        case .askFirst(let sharing):
            #if os(watchOS)
            return sharing.refusal(open: "Quack on your iPhone")
            #else
            return sharing.refusal()
            #endif
        }
    }
}

public final class NetworkTransport: Transport {
    let session: URLSession
    public init() {
        let c = URLSessionConfiguration.default
        c.waitsForConnectivity = false
        c.httpCookieStorage = nil
        c.httpShouldSetCookies = false
        c.urlCache = nil
        c.requestCachePolicy = .reloadIgnoringLocalCacheData
        c.timeoutIntervalForRequest = 60
        session = URLSession(configuration: c, delegate: SameAddress(), delegateQueue: nil)
    }
    public func data(for request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        do {
            let (data, response) = try await session.data(for: request)
            guard let http = response as? HTTPURLResponse else { throw QuackError.unreachable }
            return (data, http)
        } catch let error as URLError {
            throw error.code == .cancelled ? CancellationError() : QuackError.unreachable
        }
    }
    public func lines(for request: URLRequest) -> AsyncThrowingStream<String, Error> {
        AsyncThrowingStream { out in
            let job = Task {
                do {
                    let (bytes, response) = try await session.bytes(for: request)
                    let status = (response as? HTTPURLResponse)?.statusCode ?? 0
                    guard status == 200 else {
                        var body = Data()
                        for try await byte in bytes.prefix(65_536) { body.append(byte) }
                        throw API.failure(status, body)
                    }
                    for try await line in bytes.lines { out.yield(line) }
                    out.finish()
                } catch let error as URLError {
                    out.finish(throwing: error.code == .cancelled ? CancellationError() : QuackError.unreachable)
                } catch { out.finish(throwing: error) }
            }
            out.onTermination = { _ in job.cancel() }
        }
    }
    public func socket(for request: URLRequest) -> any Socket { NetworkSocket(session.webSocketTask(with: request)) }
}

/// The key, the messages and the passwords people type are for this dashboard. When it sends a request on to another
/// address, nothing follows; the answer is then the redirect itself.
final class SameAddress: NSObject, URLSessionTaskDelegate {
    func urlSession(_: URLSession, task: URLSessionTask, willPerformHTTPRedirection _: HTTPURLResponse, newRequest request: URLRequest) async -> URLRequest? {
        Self.allows(from: task.originalRequest?.url, to: request.url) ? request : nil
    }
    static func allows(from: URL?, to: URL?) -> Bool {
        guard let from, let to else { return false }
        return from.scheme == to.scheme && from.host?.lowercased() == to.host?.lowercased() && from.port == to.port
    }
}

final class NetworkSocket: Socket {
    let task: URLSessionWebSocketTask
    init(_ task: URLSessionWebSocketTask) {
        self.task = task
        task.maximumMessageSize = 16 << 20
        task.resume()
    }
    func send(_ frame: SocketFrame) async throws {
        do {
            switch frame {
            case .text(let v): try await task.send(.string(v))
            case .data(let v): try await task.send(.data(v))
            }
        } catch { throw closed(error) }
    }
    func receive() async throws -> SocketFrame {
        do {
            switch try await task.receive() {
            case .string(let v): return .text(v)
            case .data(let v): return .data(v)
            @unknown default: throw SocketClosed(code: 1003)
            }
        } catch { throw closed(error) }
    }
    func close() { task.cancel(with: .normalClosure, reason: nil) }
    private func closed(_ error: Error) -> Error {
        if let error = error as? SocketClosed { return error }
        // A refused handshake arrives as an HTTP status, not as a close code.
        if let status = (task.response as? HTTPURLResponse)?.statusCode, [401, 403].contains(status) { return SocketClosed(code: 4401) }
        // Apple's client reports a code it has no name for, such as the dashboard's 4401 and 1013, as "no code",
        // and leaves its two bytes in the reason.
        if task.closeCode == .noStatusReceived, let raw = task.closeReason, raw.count >= 2 { return SocketClosed(code: raw.prefix(2).reduce(0) { $0 << 8 | Int($1) }) }
        return SocketClosed(code: task.closeCode == .invalid ? 1006 : task.closeCode.rawValue)
    }
}
