import Foundation

/// What still has to go out over one socket, in order. Sound arrives on the hardware's thread, the network takes its time.
public final class AudioOutbox: @unchecked Sendable {
    private let lock = NSLock()
    private var frames: [SocketFrame] = []
    private var size = 0
    private var closed = false
    private var waiting: CheckedContinuation<Void, Never>?
    public init() {}

    /// Bytes that wait. The caller decides how much is too much.
    public var bytes: Int { lock.withLock { size } }

    /// `urgent` goes ahead of everything that waits.
    public func put(_ frame: SocketFrame, urgent: Bool = false) {
        let wake = lock.withLock { () -> CheckedContinuation<Void, Never>? in
            guard !closed else { return nil }
            if urgent { frames.insert(frame, at: 0) } else { frames.append(frame) }
            size += frame.bytes
            defer { waiting = nil }
            return waiting
        }
        wake?.resume()
    }
    /// The next frame, or nil once it is closed. For one reader.
    public func next() async -> SocketFrame? {
        while true {
            let (frame, over) = lock.withLock { () -> (SocketFrame?, Bool) in
                guard !closed, !frames.isEmpty else { return (nil, closed) }
                let frame = frames.removeFirst()
                size -= frame.bytes
                return (frame, false)
            }
            if frame != nil || over { return frame }
            await withCheckedContinuation { (c: CheckedContinuation<Void, Never>) in
                let now = lock.withLock { () -> Bool in
                    if closed || !frames.isEmpty { return true }
                    waiting = c
                    return false
                }
                if now { c.resume() }
            }
        }
    }
    public func close() {
        let wake = lock.withLock { () -> CheckedContinuation<Void, Never>? in
            closed = true; frames = []; size = 0
            defer { waiting = nil }
            return waiting
        }
        wake?.resume()
    }
    /// Sends everything over the socket until one of them closes.
    func drain(into socket: any Socket) async {
        while let frame = await next() {
            do { try await socket.send(frame) } catch { socket.close(); return }
        }
    }
}

extension SocketFrame {
    var bytes: Int { switch self { case .text(let t): t.utf8.count; case .data(let d): d.count } }
}
