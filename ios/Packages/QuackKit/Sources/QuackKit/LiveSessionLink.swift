import Foundation
import Observation

/// One live session with the Thinker over `/ws/thinker`: sound and pictures go out, gestures and lines come back.
/// It is never dialled again by itself, because every turn costs money and moves the duck.
@MainActor @Observable
public final class LiveSessionLink {
    public enum State: Equatable, Sendable { case connecting, on, ended(String) }
    public enum Doing: Equatable, Sendable { case watching, thinking, waiting(until: Date), late }
    /// The newest picture of the phone's camera as a JPEG of at most so many bytes. Nil when there is none.
    public typealias Picture = @Sendable (_ limit: Int) -> Data?

    public private(set) var state = State.connecting
    public private(set) var doing = Doing.watching
    /// The newest last.
    public private(set) var reactions: [LiveSessionReaction] = []
    public private(set) var turn = 0
    /// The duck listens through its own microphone. Nil until the dashboard said so.
    public private(set) var duckListens: Bool?

    @ObservationIgnored private let ears = Ears()
    @ObservationIgnored private let picture: Picture?
    @ObservationIgnored private var socket: (any Socket)?
    /// Opens this phone's microphone, once the dashboard asks for it. Throws with the reason when it cannot.
    @ObservationIgnored public var openMicrophone: (() async throws -> Void)?
    /// Whether this phone may still say that a person is there.
    @ObservationIgnored public var isPresent: () -> Bool = { true }
    static let patience = 15.0
    /// More than this waiting means the network cannot follow.
    static let most = 512 << 10

    /// `picture` is for a simulated duck, which sees through this phone.
    public init(picture: Picture? = nil) { self.picture = picture }

    public var isOver: Bool { if case .ended = state { return true }; return false }
    public var reaction: LiveSessionReaction? { reactions.last }
    /// How loud the phone's microphone is, 0…1.
    public var level: Float { ears.level }

    /// Ends the session. The first reason counts.
    public func end(_ reason: String = "") {
        guard !isOver else { return }
        state = .ended(reason)
        ears.close()
        socket?.close(); socket = nil
    }
    /// Sound of this phone's microphone, from any thread.
    nonisolated public func hear(_ samples: [Float], rate: Double) { ears.hear(samples, rate) }

    /// Runs the session until it is over.
    public func run(_ start: LiveSessionStart, over socket: any Socket) async {
        guard !isOver else { return socket.close() }
        self.socket = socket
        let outbox = AudioOutbox(), ears = ears, picture = picture
        let sender = Task.detached(priority: .userInitiated) { await outbox.drain(into: socket) }
        if let hello = try? JSONEncoder().encode(start) { outbox.put(.text(String(decoding: hello, as: UTF8.self))) }
        var jobs: [Task<Void, Never>] = [Task { [weak self] in
            try? await Task.sleep(for: .seconds(Self.patience))
            guard !Task.isCancelled, let self, self.state == .connecting else { return }
            self.end(self.duckListens == false && !ears.heard ? "No sound arrives from the microphone. Try again." : "Could not connect to the dashboard. Start the live session again.")
        }]
        defer { jobs.forEach { $0.cancel() }; outbox.close(); sender.cancel(); ears.close(); socket.close() }
        do {
            while !isOver {
                guard case .text(let text) = try await socket.receive(), let event = LiveSessionEvent(text), !isOver else { continue }
                switch event {
                case .ready(let ready):
                    duckListens = ready.duckListens
                    let packets = ears.open(ready)
                    jobs.append(Task.detached(priority: .userInitiated) { [weak self] in
                        for await sound in packets {
                            let jpeg = picture?(ready.picture)
                            // Without a picture the simulated duck saw nothing: skip it, as when the encoder is late.
                            if picture != nil, jpeg == nil { continue }
                            LiveSessionPacker.messages(sound: sound, picture: jpeg ?? Data(), chunk: ready.chunk).forEach { outbox.put(.data($0)) }
                            if outbox.bytes > Self.most { await self?.end("The connection is too slow for a live session."); return }
                        }
                    })
                    if ready.duckListens {
                        // The dashboard takes its pace from these packets, even when the sound in them is not used.
                        let silence = Data(count: ready.soundBytes)
                        jobs.append(Task.detached {
                            while !Task.isCancelled { ears.put(silence); try? await Task.sleep(for: .seconds(1 / Double(ready.fps))) }
                        })
                    } else { try await openMicrophone?() }
                    if !isOver { state = .on }
                case .thinking(let number): turn = number; doing = .thinking
                case .confirm(let id): if isPresent() { outbox.put(.text(id), urgent: true) }
                case .reaction(let reaction):
                    reactions.append(reaction)
                    if reactions.count > 50 { reactions.removeFirst() }
                    doing = reaction.analyzing ? .thinking : .watching
                case .retry(let seconds): doing = .waiting(until: .now + seconds)
                case .stale: doing = .late
                case .end(let text): end(text.isEmpty ? "The live session ended." : text)
                case .other: break
                }
            }
        } catch let closed as SocketClosed {
            switch closed.code {
            case 4401: end(QuackError.signedOut.errorDescription!)
            case 1009: end("The picture or sound was too large for the dashboard. Try again.")
            default: end(state == .on ? "The live session broke off. Check your connection and start again." : "Could not start the live session. Check your connection and try again.")
            }
        } catch { end(error.localizedDescription) }
    }

    /// The part that belongs to the microphone's thread.
    private final class Ears: @unchecked Sendable {
        private let lock = NSLock()
        private var packer: LiveSessionPacker?
        private var out: AsyncStream<Data>.Continuation?
        private var loudness: Float = 0
        private var any = false
        var level: Float { lock.withLock { loudness } }
        var heard: Bool { lock.withLock { any } }
        func open(_ ready: LiveSessionEvent.Ready) -> AsyncStream<Data> {
            // One packet at a time: when a picture takes longer than its turn, the next packet is skipped.
            let (stream, out) = AsyncStream.makeStream(of: Data.self, bufferingPolicy: .bufferingNewest(1))
            lock.withLock { packer = LiveSessionPacker(ready); self.out = out }
            return stream
        }
        func hear(_ samples: [Float], _ rate: Double) {
            guard !samples.isEmpty, rate > 0 else { return }
            lock.withLock {
                any = true
                loudness = AudioPCM.level(samples)
                packer?.add(samples, rate: rate).forEach { out?.yield($0) }
            }
        }
        func put(_ sound: Data) { _ = lock.withLock { out?.yield(sound) } }
        func close() { lock.withLock { out?.finish(); out = nil; packer = nil; loudness = 0 } }
    }
}
