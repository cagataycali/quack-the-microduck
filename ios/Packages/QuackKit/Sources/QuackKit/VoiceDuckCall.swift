import Foundation
import Observation

/// A call through a real duck's own microphone and speaker. The dashboard runs it; this phone starts it, watches it and
/// must stay connected. What was said comes from the shared conversation.
@MainActor @Observable
public final class VoiceDuckCall {
    public private(set) var state = VoiceCall.State.connecting
    public private(set) var captions = VoiceCaptions()
    public let duck: String
    @ObservationIgnored private let flock: Flock
    @ObservationIgnored private var since = 0
    @ObservationIgnored private var peer = ""

    public init(_ duck: String, on flock: Flock) { self.duck = duck; self.flock = flock }

    public var isOver: Bool { if case .ended = state { return true }; return false }

    /// Hangs up. The dashboard also ends the call by itself when this phone leaves.
    public func end(_ reason: String = "") {
        guard !isOver else { return }
        let asked = !peer.isEmpty
        state = .ended(reason)
        if asked { let api = flock.api, duck = duck; Task { _ = try? await api.stopDuckCall(duck) } }
    }
    public func run(every pause: Double = 1) async {
        do {
            since = flock.lastChat
            try await start()
            var lost = 0
            while !isOver {
                try await Task.sleep(for: .seconds(pause))
                if isOver { return }
                await read()
                guard flock.connection == .open, let info = try? await flock.api.agents() else { state = isOver ? state : .reconnecting; continue }
                if isOver { return }
                guard let device = info.voice.devices.first(where: { $0.slug == duck }) else { return finish("This duck has no microphone of its own any more.") }
                if device.active { state = device.connected ? .on : .reconnecting; continue }
                await read()
                // The live link was renewed and the dashboard hung up for it.
                guard flock.peer != peer, !flock.peer.isEmpty, lost < 3 else { return finish(device.error.isEmpty ? "The call ended." : device.error) }
                lost += 1
                state = .reconnecting
                try await start()
            }
        } catch is CancellationError { end() } catch { finish(error.localizedDescription) }
    }
    private func start() async throws {
        let name = flock.peer
        guard !name.isEmpty else { throw QuackError.unreachable }
        let info = try await flock.api.startDuckCall(duck, peer: name)
        peer = name
        // Hung up while the dashboard was still starting it.
        if isOver { _ = try? await flock.api.stopDuckCall(duck); return }
        if info.voice.devices.first(where: { $0.slug == duck })?.active == true { state = .on }
    }
    private func finish(_ reason: String) { peer = ""; if !isOver { state = .ended(reason) } }
    /// Loads what was said since the last look.
    private func read() async {
        guard flock.lastChat > since, let rows = try? await flock.api.history(after: since) else { return }
        since = max(since, rows.last?.id ?? flock.lastChat)
        let name = flock.duck(duck)?.name ?? duck
        captions.take(rows.filter { $0.duck == name })
    }
}
