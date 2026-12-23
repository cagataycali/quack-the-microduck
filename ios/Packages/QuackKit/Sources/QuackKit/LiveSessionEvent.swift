import Foundation

/// The first message over `/ws/thinker`: who asks, which duck, and how often it may think.
public struct LiveSessionStart: Codable, Sendable, Equatable {
    /// Seconds between turns. The first one is as fast as it can.
    public static let paces = [4, 6, 15, 30, 60]
    public var peer, duck: String
    public var epoch, seconds: Int
    public init(peer: String, duck: String, epoch: Int, seconds: Int) { self.peer = peer; self.duck = duck; self.epoch = epoch; self.seconds = seconds }
    /// Turns a minute at most. Each one is paid.
    public static func turns(every seconds: Int) -> Int { 60 / max(1, seconds) }
}

/// What the Thinker did in one turn: a gesture of the duck and a line for the person.
public struct LiveSessionReaction: Sendable, Equatable, Identifiable {
    public var turn: Int
    public var expression, message: String
    public var frames: Int
    /// The processing speed the model was billed at, or "".
    public var tier: String
    /// Another turn is being thought about already.
    public var analyzing: Bool
    public var id: Int { turn }
    public init(turn: Int, expression: String, message: String, frames: Int = 0, tier: String = "", analyzing: Bool = false) {
        self.turn = turn; self.expression = expression; self.message = message; self.frames = frames; self.tier = tier; self.analyzing = analyzing
    }
}

public enum LiveSessionEvent: Sendable, Equatable {
    public struct Ready: Sendable, Equatable {
        /// Packets a second, and the sample rate of their sound.
        public var fps, rate: Int
        /// Largest message, and largest picture.
        public var chunk, picture: Int
        /// The duck hears through its own microphone, so this phone's stays off.
        public var duckListens: Bool
        /// Bytes of sound in every packet. The dashboard refuses any other length.
        public var soundBytes: Int { rate / fps * 2 }
    }
    case ready(Ready)
    case thinking(turn: Int)
    /// The dashboard asks whether this phone is still there before the duck moves.
    case confirm(id: String)
    case reaction(LiveSessionReaction)
    case retry(seconds: Double)
    case stale
    case end(String)
    case other(String)

    public init?(_ text: String) {
        guard let j = try? JSONDecoder().decode(JSON.self, from: Data(text.utf8)), let type = j["type"].string else { return nil }
        switch type {
        case "ready":
            guard let fps = j["fps"].int, let rate = j["rate"].int, (1...30).contains(fps), (8000...48000).contains(rate) else { return nil }
            self = .ready(Ready(fps: fps, rate: rate, chunk: max(1024, j["chunk_bytes"].int ?? 32768), picture: max(1024, j["jpeg_bytes"].int ?? 262_144),
                                duckListens: j["microphone"].string == "duck"))
        case "thinking": self = .thinking(turn: j["turn"].int ?? 0)
        case "confirm":
            guard let id = j["id"].string else { return nil }
            self = .confirm(id: id)
        case "reaction":
            self = .reaction(LiveSessionReaction(turn: j["turn"].int ?? 0, expression: j["expression"].string ?? "", message: j["message"].string ?? "",
                                                 frames: j["frames"].int ?? 0, tier: j["tier"].string ?? "", analyzing: j["analyzing"].bool ?? false))
        case "retry": self = .retry(seconds: j["seconds"].double ?? 0)
        case "stale": self = .stale
        case "end": self = .end(j["text"].string ?? "")
        default: self = .other(type)
        }
    }
}

/// Cuts sound into the packets the Thinker wants, each with a picture.
public struct LiveSessionPacker: Sendable {
    let ready: LiveSessionEvent.Ready
    private var convert: AudioResampler?
    private var waiting = Data()
    public init(_ ready: LiveSessionEvent.Ready) { self.ready = ready }

    /// Adds sound from the microphone and returns the full packets' sound.
    public mutating func add(_ samples: [Float], rate: Double) -> [Data] {
        if convert?.from != rate { convert = AudioResampler(from: rate, to: Double(ready.rate)) }
        waiting += AudioPCM.data(convert!(samples))
        var full: [Data] = []
        while waiting.count >= ready.soundBytes {
            full.append(Data(waiting.prefix(ready.soundBytes)))
            waiting = Data(waiting.dropFirst(ready.soundBytes))
        }
        return full
    }
    /// Length, sound and picture, in messages the dashboard accepts.
    public static func messages(sound: Data, picture: Data, chunk: Int) -> [Data] {
        var packet = Data()
        withUnsafeBytes(of: UInt32(sound.count + picture.count).bigEndian) { packet.append(contentsOf: $0) }
        packet += sound; packet += picture
        return stride(from: 0, to: packet.count, by: chunk).map { Data(packet[$0..<min($0 + chunk, packet.count)]) }
    }
}
