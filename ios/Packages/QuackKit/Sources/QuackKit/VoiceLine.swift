import Foundation

/// The sound of a call, between the hardware and the dashboard. There is no hardware in it, so tests can talk to it.
/// `hear` runs on the microphone's thread, `speaker.pull` on the speaker's, the rest wherever the socket is read.
public final class VoiceLine: @unchecked Sendable {
    /// The largest piece of sound the dashboard accepts.
    public static let frame = 4096
    /// Words kept while the call is not up yet.
    static let early = 3.0
    /// Without echo cancellation: sound held back before it is clear that a person speaks. Their first word is in it.
    static let held = 0.4
    /// More than this waiting means the network cannot follow.
    static let most = 200_000

    public let speaker = AudioPlayout(rate: 48000)

    private let lock = NSLock()
    private var outbox: AudioOutbox?
    private var input = 0.0
    private var up: AudioResampler?, down: AudioResampler?
    private var echo = EchoGuard()
    private var before: [(samples: [Float], rate: Double)] = []
    private var missed: [Data] = []
    private var deaf: ContinuousClock.Instant?
    private var silent = false
    private var loudness: Float = 0

    public init() {}

    /// The phone takes the duck's voice out of the microphone itself, so everything heard goes to the dashboard.
    public var cancelsEcho: Bool {
        get { lock.withLock { echo.cancelled } }
        set { lock.withLock { if echo.cancelled != newValue { echo = EchoGuard(cancelled: newValue) } } }
    }
    /// The dashboard then receives silence, which keeps its sense of when a sentence ended.
    public var muted: Bool {
        get { lock.withLock { silent } }
        set { lock.withLock { silent = newValue; if newValue { missed = []; before = [] } } }
    }
    /// How loud the microphone is now, 0…1. Zero while muted.
    public var level: Float { lock.withLock { loudness } }

    /// The call is up. What was said since the microphone opened goes out first.
    func open(input: Double, output: Double, into outbox: AudioOutbox) {
        lock.withLock {
            self.outbox = outbox; self.input = input
            up = nil; down = AudioResampler(from: output, to: speaker.rate)
            deaf = nil; missed = []
            let waiting = before
            before = []
            for piece in waiting { convert(piece.samples, piece.rate).map(pass) }
        }
    }
    /// The connection is gone. What was already received plays on, and new words wait for the next one.
    func close() { lock.withLock { outbox = nil; input = 0; deaf = nil; missed = [] } }

    public func hear(_ heard: [Float], rate: Double) {
        guard !heard.isEmpty, rate > 0 else { return }
        let duck = speaker.speaking
        lock.withLock {
            let samples = silent ? [Float](repeating: 0, count: heard.count) : heard
            loudness = AudioPCM.level(samples)
            guard outbox != nil else {
                guard !silent else { return }
                before.append((samples, rate))
                var kept = before.reduce(0) { $0 + Double($1.samples.count) / $1.rate }
                while kept > Self.early, before.count > 1 { let old = before.removeFirst(); kept -= Double(old.samples.count) / old.rate }
                return
            }
            guard let pcm = convert(samples, rate) else { return }
            switch echo.check(level: loudness, seconds: Double(samples.count) / rate, speaking: duck) {
            case .open: missed = []; pass(pcm)
            case .echo:
                missed.append(pcm)
                while missed.reduce(0, { $0 + $1.count }) > Int(input * Self.held) * 2, missed.count > 1 { missed.removeFirst() }
                pass(Data(count: pcm.count))
            case .interrupt:
                cut()
                missed.forEach(pass)
                missed = []
                pass(pcm)
            }
        }
    }
    /// Stops the duck in the middle of its reply, as talking over it does.
    public func interrupt() { lock.withLock { if outbox != nil, speaker.unplayed > 0 { cut() } } }

    /// Sound of the reply.
    func play(_ data: Data) {
        lock.withLock {
            if let deaf, ContinuousClock.now < deaf { return }
            guard let sound = down?(AudioPCM.samples(data)) else { return }
            speaker.push(sound)
        }
    }
    func take(_ event: VoiceEvent) {
        switch event {
        case .flush: speaker.flush(); lock.withLock { deaf = nil }
        case .reply: lock.withLock { deaf = nil }
        default: break
        }
    }

    // MARK: With the lock held

    private func convert(_ samples: [Float], _ rate: Double) -> Data? {
        // Headphones that come or go bring another rate.
        if up?.from != rate { up = AudioResampler(from: rate, to: input) }
        let pcm = AudioPCM.data(up!(samples))
        return pcm.isEmpty ? nil : pcm
    }
    private func pass(_ pcm: Data) {
        guard let outbox, outbox.bytes < Self.most else { return }
        AudioPCM.split(pcm, limit: Self.frame).forEach { outbox.put(.data($0)) }
    }
    private func cut() {
        let unheard = speaker.flush()
        // The rest of this reply is still on its way. It ends with `flush`, or with the next `reply`.
        deaf = .now + .seconds(4)
        // The dashboard keeps only what was heard of the reply in the conversation.
        outbox?.put(VoiceEvent.barge(unheard: unheard), urgent: true)
    }
}
