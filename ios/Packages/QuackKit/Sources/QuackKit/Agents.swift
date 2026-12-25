import Foundation

public enum Channel: String, Codable, Sendable, CaseIterable { case chat, voice, telegram, thinker }

/// A picture in a message: `key` is served by `/api/chat/images/{key}` for about 15 minutes.
public struct Picture: Codable, Hashable, Sendable, Identifiable {
    public var key, label: String
    public var id: String { key }
}

/// A piece of a message, and at the same time an event of the running answer.
public enum Part: Codable, Hashable, Sendable {
    public struct Tool: Codable, Hashable, Sendable {
        public var id: String?
        public var name: String
        public var input: String?
        public var images: [Picture]
        public var ms: Double?
        /// Nil while it still runs.
        public var ok: Bool?
        public var text: String
        enum CodingKeys: String, CodingKey { case id, name, input, images, ms, ok, text }
        public init(id: String? = nil, name: String, input: String? = nil, images: [Picture] = [], ms: Double? = nil, ok: Bool? = nil, text: String = "") {
            self.id = id; self.name = name; self.input = input; self.images = images; self.ms = ms; self.ok = ok; self.text = text
        }
        public init(from decoder: Decoder) throws {
            let c = try decoder.container(keyedBy: CodingKeys.self)
            id = c.get(.id); name = c.get(.name, "tool"); input = c.get(.input); images = c.get(.images, [])
            ms = c.get(.ms); ok = c.get(.ok); text = c.get(.text, "")
        }
    }
    case text(String)
    /// Why it does what comes next, when the model shares that.
    case reasoning(String)
    case tool(Tool)
    case pictures([Picture])
    case busy, done
    case failed(String)
    case unknown(String)

    enum CodingKeys: String, CodingKey { case type, text, images }
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        switch try c.decode(String.self, forKey: .type) {
        case "text": self = .text(c.get(.text, ""))
        case "reasoning": self = .reasoning(c.get(.text, ""))
        case "tool", "tool_start": self = .tool(try Tool(from: decoder))
        case "frames": self = .pictures(c.get(.images, []))
        case "busy": self = .busy
        case "done": self = .done
        case "error": self = .failed(c.get(.text, "Something went wrong"))
        case let other: self = .unknown(other)
        }
    }
    public func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        switch self {
        case .text(let v): try c.encode("text", forKey: .type); try c.encode(v, forKey: .text)
        case .reasoning(let v): try c.encode("reasoning", forKey: .type); try c.encode(v, forKey: .text)
        case .tool(let v): try c.encode(v.ok == nil ? "tool_start" : "tool", forKey: .type); try v.encode(to: encoder)
        case .pictures(let v): try c.encode("frames", forKey: .type); try c.encode(v, forKey: .images)
        case .busy: try c.encode("busy", forKey: .type)
        case .done: try c.encode("done", forKey: .type)
        case .failed(let v): try c.encode("error", forKey: .type); try c.encode(v, forKey: .text)
        case .unknown(let v): try c.encode(v, forKey: .type)
        }
    }
    /// Folds a new event into the parts so far: text grows, and a finished tool replaces its running card.
    public static func add(_ part: Part, to parts: inout [Part]) {
        switch part {
        case .text(let more):
            if case .text(let old)? = parts.last { parts[parts.count - 1] = .text(old + more) } else { parts.append(part) }
        case .tool(let tool):
            let running = parts.lastIndex {
                if case .tool(let t) = $0 { return t.ok == nil && t.id == tool.id && t.name == tool.name }
                return false
            }
            if tool.ok != nil, let running { parts[running] = part } else { parts.append(part) }
        case .pictures, .reasoning: parts.append(part)
        default: break
        }
    }
}

/// One line of the shared timeline: chat, voice, Telegram, the Thinker and what people did.
public struct Row: Codable, Hashable, Sendable, Identifiable {
    public var id: Int
    public var ts: Double
    public var kind, actor, text, channel, duck: String
    public var parts: [Part]
    public var date: Date { Date(timeIntervalSince1970: ts) }
    enum CodingKeys: String, CodingKey { case id, ts, kind, actor, text, channel, duck, parts }
    public init(id: Int, ts: Double, kind: String, actor: String, text: String, channel: String = "chat", duck: String = "", parts: [Part] = []) {
        self.id = id; self.ts = ts; self.kind = kind; self.actor = actor; self.text = text
        self.channel = channel; self.duck = duck; self.parts = parts
    }
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(Int.self, forKey: .id); ts = c.get(.ts, 0); kind = c.get(.kind, ""); actor = c.get(.actor, "")
        text = c.get(.text, ""); channel = c.get(.channel, ""); duck = c.get(.duck, ""); parts = c.get(.parts, [])
    }
    /// Said by a person.
    public var isPerson: Bool { kind == "user" }
}

public struct VoiceOption: Codable, Hashable, Sendable, Identifiable {
    public var id, label, model, voice: String
    public var voices: [String]
    public var key, hasKey: Bool
    enum CodingKeys: String, CodingKey { case id, label, model, voice, voices, key; case hasKey = "has_key" }
}
/// A real duck's own microphone and speaker.
public struct DuckAudio: Codable, Hashable, Sendable, Identifiable {
    public var slug, name: String
    public var paired, listening, recording, connected, active: Bool
    public var error: String
    public var id: String { slug }
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        slug = try c.decode(String.self, forKey: .slug); name = c.get(.name, slug); paired = c.get(.paired, false)
        listening = c.get(.listening, false); recording = c.get(.recording, false); connected = c.get(.connected, false)
        active = c.get(.active, false); error = c.get(.error, "")
    }
}
public struct VoiceInfo: Codable, Hashable, Sendable {
    public var provider: String
    public var active: Bool
    public var error: String
    /// A provider with a key is set up, so a call can start.
    public var ready: Bool
    public var devices: [DuckAudio]
    public var options: [VoiceOption]
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        provider = c.get(.provider, ""); active = c.get(.active, false); error = c.get(.error, "")
        ready = c.get(.ready, false); devices = c.get(.devices, []); options = c.get(.options, [])
    }
}
public struct TelegramInfo: Codable, Hashable, Sendable {
    /// Telegram's ids have outgrown 32 bits, which is all an `Int` has on older watches.
    public struct Person: Codable, Hashable, Sendable, Identifiable { public var id: Int64; public var name: String }
    public var on: Bool
    public var state, error: String
    public var hasToken: Bool
    public var username: String
    public var people: [Person]
    enum CodingKeys: String, CodingKey { case on, state, error, username, people; case hasToken = "has_token" }
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        on = c.get(.on, false); state = c.get(.state, "off"); error = c.get(.error, "")
        hasToken = c.get(.hasToken, false); username = c.get(.username, ""); people = c.get(.people, [])
    }
}
public struct ThinkerInfo: Codable, Hashable, Sendable {
    public var on: Bool
    public var state, error: String
    /// Minutes between checks; 0 is continuous.
    public var minutes: Int
    public var gestures, telegram, photos, senses, speak: Bool
    public var listening, thinking, video: Bool
    public var live: String
    public var next, lastAt: Double
    public var last: String
    public var thoughts: [Row]
    enum CodingKeys: String, CodingKey {
        case on, state, error, minutes, gestures, telegram, photos, senses, speak, listening, thinking, video, live, next
        case last, thoughts, lastAt = "last_at"
    }
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        on = c.get(.on, false); state = c.get(.state, "off"); error = c.get(.error, ""); minutes = c.get(.minutes, 0)
        gestures = c.get(.gestures, false); telegram = c.get(.telegram, false); photos = c.get(.photos, false)
        senses = c.get(.senses, false); speak = c.get(.speak, true); listening = c.get(.listening, false)
        thinking = c.get(.thinking, false); video = c.get(.video, false); live = c.get(.live, "")
        next = c.get(.next, 0); lastAt = c.get(.lastAt, 0); last = c.get(.last, ""); thoughts = c.get(.thoughts, [])
    }
    public var settings: ThinkerSettings {
        ThinkerSettings(on: on, minutes: minutes, gestures: gestures, telegram: telegram, photos: photos, senses: senses, speak: speak)
    }
}
public struct ThinkerSettings: Codable, Hashable, Sendable {
    public static let paces = [0, 5, 15, 60, 240]
    public var on: Bool
    public var minutes: Int
    public var gestures, telegram, photos, senses, speak: Bool
    public init(on: Bool, minutes: Int, gestures: Bool, telegram: Bool, photos: Bool, senses: Bool, speak: Bool) {
        self.on = on; self.minutes = minutes; self.gestures = gestures; self.telegram = telegram
        self.photos = photos; self.senses = senses; self.speak = speak
    }
}
public struct Note: Codable, Hashable, Sendable, Identifiable {
    public var id: Int
    public var ts: Double
    public var text: String
}
public struct AgentsInfo: Codable, Hashable, Sendable {
    /// A model provider is set up.
    public var model: Bool
    public var voice: VoiceInfo
    public var telegram: TelegramInfo
    public var thinkers: [String: ThinkerInfo]
    public var notes: [Note]
    public var maxNotes: Int
    enum CodingKeys: String, CodingKey { case model, voice, telegram, thinkers, notes; case maxNotes = "max_notes" }
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        model = c.get(.model, false)
        voice = try c.decode(VoiceInfo.self, forKey: .voice); telegram = try c.decode(TelegramInfo.self, forKey: .telegram)
        thinkers = c.get(.thinkers, [:]); notes = c.get(.notes, []); maxNotes = c.get(.maxNotes, 300)
    }
}
