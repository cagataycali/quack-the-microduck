import Foundation
import Observation

/// One voice call over `/ws/voice`, from dialling to the reason it ended. The app gives `line` its sound.
/// A lost connection is dialled again: the dashboard remembers the conversation.
@MainActor @Observable
public final class VoiceCall {
    public enum State: Equatable, Sendable { case connecting, on, reconnecting, ended(String) }
    /// What to do when it is time to dial.
    public enum Dial {
        /// `peer` is this phone's name on the live link; the call only lives as long as that link.
        case call(peer: String, socket: any Socket)
        /// The live link is not up yet.
        case wait
        case give(up: String)
    }
    /// Seconds. The dashboard itself gives the voice model 15 to answer.
    public struct Patience: Sendable {
        public var ready = 22.0, again = 30.0, pause = 0.5, link = 3.0
        public init() {}
    }

    public private(set) var state = State.connecting
    public private(set) var captions = VoiceCaptions()
    public let line: VoiceLine
    /// Called for every event, after it was taken in.
    @ObservationIgnored public var onEvent: ((VoiceEvent) -> Void)?

    @ObservationIgnored private let patience: Patience
    @ObservationIgnored private let dial: () -> Dial
    @ObservationIgnored private let alive: (String) -> Bool
    @ObservationIgnored private var socket: (any Socket)?
    @ObservationIgnored private var hurry: Task<Void, Never>?

    /// `alive` says whether a peer is still this phone's name on the live link.
    public init(line: VoiceLine = VoiceLine(), patience: Patience = Patience(), alive: @escaping (String) -> Bool = { _ in true }, dial: @escaping () -> Dial) {
        self.line = line; self.patience = patience; self.alive = alive; self.dial = dial
    }

    public var isOver: Bool { if case .ended = state { return true }; return false }

    /// Ends the call. The first reason counts.
    public func end(_ reason: String = "") {
        guard !isOver else { return }
        state = .ended(reason)
        captions.settle()
        line.close()
        line.speaker.flush()
        socket?.close(); socket = nil
        hurry?.cancel()
    }

    private enum Ending: Sendable { case said(String), closed(Int), silent, refused(String) }

    /// Runs the call until it is over.
    public func run() async {
        var limit = ContinuousClock.now + .seconds(patience.ready)
        var met = false, refusal = "", losses: [ContinuousClock.Instant] = []
        while !isOver {
            guard !Task.isCancelled else { return end() }
            switch dial() {
            case .give(let reason): return end(reason)
            case .wait:
                if .now > limit { return end(refusal.isEmpty ? QuackError.unreachable.errorDescription! : refusal) }
                await rest(0.2)
            case .call(let peer, let socket):
                let ending = await talk(peer, socket)
                guard !isOver else { return }
                let wasOn = state == .on
                if wasOn {
                    met = true; refusal = ""
                    limit = .now + .seconds(patience.again)
                    losses = losses.filter { .now - $0 < .seconds(60) } + [.now]
                }
                switch ending {
                case .silent: return end("The dashboard did not start the call. Try again.")
                case .refused(let why): return end(why)
                case .closed(4401): return end(QuackError.signedOut.errorDescription!)
                case .closed:
                    if refusal.isEmpty { refusal = met ? "The connection was lost. Call again when you are back online." : "Could not start the call. Check your connection and try again." }
                case .said(let text):
                    // The dashboard ends a call when this phone's link was renewed. It is still the same person calling.
                    let renewed = !alive(peer) || text.contains("reconnected")
                    // After a loss the old call can take a few seconds to let go of the voice.
                    guard renewed || met && !wasOn else { return end(text.isEmpty ? "The call ended." : text) }
                    refusal = text
                }
                if .now > limit { return end(refusal) }
                if losses.count > 3 { return end("The connection keeps breaking off. Try again on a better network.") }
                if met { state = .reconnecting }
                await rest(patience.pause)
            }
        }
    }
    private func rest(_ seconds: Double) async {
        let sleep = Task { _ = try? await Task.sleep(for: .seconds(seconds)) }
        hurry = sleep
        await sleep.value
    }

    private func talk(_ peer: String, _ socket: any Socket) async -> Ending {
        self.socket = socket
        let outbox = AudioOutbox()
        let sender = Task.detached(priority: .userInitiated) {
            do { try await socket.send(.text(peer)) } catch { socket.close(); return }
            await outbox.drain(into: socket)
        }
        var late = false, answered = false
        let watch = Task { [patience, alive] in
            let start = ContinuousClock.now
            var gone: ContinuousClock.Instant?
            while !Task.isCancelled {
                try? await Task.sleep(for: .milliseconds(200))
                if Task.isCancelled { return }
                if !answered, .now - start > .seconds(patience.ready) { late = true; socket.close(); return }
                // This socket is quiet while nobody speaks, so the live link has to notice a dead network for it.
                if alive(peer) { gone = nil } else if gone == nil { gone = .now }
                if let gone, .now - gone > .seconds(patience.link) { socket.close(); return }
            }
        }
        defer {
            watch.cancel(); outbox.close(); sender.cancel(); line.close(); socket.close()
            if self.socket === socket { self.socket = nil }
        }
        // Sound goes straight to the speaker, without waiting for a busy screen.
        let line = line
        do {
            while true {
                guard let event = try await Self.next(socket, line, outbox) else { continue }
                if isOver { return .closed(1000) }
                if case .end(let text) = event { return .said(text) }
                if case .ready = event { answered = true; state = .on }
                captions.take(event)
                onEvent?(event)
            }
        } catch let first as QuackError where first.asksFirst { return .refused(first.localizedDescription) } catch {
            return late ? .silent : .closed((error as? SocketClosed)?.code ?? 1006)
        }
    }
    /// Plays sound until something is said that the screen must know.
    nonisolated private static func next(_ socket: any Socket, _ line: VoiceLine, _ outbox: AudioOutbox) async throws -> VoiceEvent? {
        while true {
            switch try await socket.receive() {
            case .data(let sound): line.play(sound)
            case .text(let text):
                guard let event = VoiceEvent(text) else { return nil }
                if case .ready(let input, let output) = event { line.open(input: input, output: output, into: outbox) } else { line.take(event) }
                return event
            }
        }
    }
}
