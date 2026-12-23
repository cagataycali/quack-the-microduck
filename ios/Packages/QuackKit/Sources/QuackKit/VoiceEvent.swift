import Foundation

/// What the dashboard says over `/ws/voice`, beside the sound.
public enum VoiceEvent: Sendable, Equatable {
    /// The call is up. Sample rates of the microphone and of the reply.
    case ready(input: Double, output: Double)
    /// A new reply begins.
    case reply
    /// Drop everything not played yet: the person interrupted.
    case flush
    case transcript(person: Bool, id: String, text: String, final: Bool)
    case tool(Part.Tool)
    case end(String)
    case other(String)

    public init?(_ text: String) {
        guard let j = try? JSONDecoder().decode(JSON.self, from: Data(text.utf8)), let type = j["type"].string else { return nil }
        switch type {
        case "ready":
            guard let input = j["input"].double, let output = j["output"].double, (4000...96000).contains(input), (4000...96000).contains(output) else { return nil }
            self = .ready(input: input, output: output)
        case "reply": self = .reply
        case "flush": self = .flush
        case "transcript":
            self = .transcript(person: j["role"].string == "user", id: j["id"].string ?? "", text: j["text"].string ?? "", final: j["final"].bool ?? false)
        case "tool":
            guard let tool: Part.Tool = try? j.decode() else { return nil }
            self = .tool(tool)
        case "end": self = .end(j["text"].string ?? "")
        default: self = .other(type)
        }
    }
    static func barge(unheard seconds: Double) -> SocketFrame {
        .text(JSON.object(["type": "barge", "dropped_ms": .number(min(3_600_000, max(0, (seconds * 1000).rounded())))]).line)
    }
}

/// What was said and done in a call, in the order it began.
public struct VoiceCaptions: Sendable, Equatable {
    public enum Content: Sendable, Equatable {
        /// `final` turns true when the words will not change any more.
        case said(person: Bool, text: String, final: Bool)
        case tool(Part.Tool)
    }
    public struct Line: Sendable, Equatable, Identifiable { public var id: String; public var content: Content }
    public private(set) var lines: [Line] = []
    /// Counts the times the call was dialled: another session may use the same ids for other words.
    private var round = 0
    private var tools = 0
    private static let most = 200
    public init() {}

    public mutating func take(_ event: VoiceEvent) {
        switch event {
        case .ready: settle(); round += 1
        case .transcript(let person, let id, let text, let final):
            let key = "\(round)-\(person ? "you" : "duck")-\(id)"
            if let at = lines.lastIndex(where: { $0.id == key }), case .said(_, let before, _) = lines[at].content {
                lines[at].content = .said(person: person, text: final ? (text.isEmpty ? before : text) : before + text, final: final)
            } else { add(key, .said(person: person, text: text, final: final)) }
        case .tool(let tool):
            tools += 1
            add("tool-\(tools)", .tool(tool))
        case .end: settle()
        case .reply, .flush, .other: break
        }
    }
    /// Lines of the shared conversation, for a call through the duck's own microphone. Rows seen before are skipped.
    public mutating func take(_ rows: [Row]) {
        for row in rows where row.channel == Channel.voice.rawValue && !lines.contains(where: { $0.id == "row-\(row.id)" }) {
            switch row.kind {
            case "user", "reply": add("row-\(row.id)", .said(person: row.isPerson, text: row.text, final: true))
            case "tool":
                for part in row.parts { if case .tool(let tool) = part { add("row-\(row.id)", .tool(tool)) } }
            default: break
            }
        }
    }
    /// Words cut off by the end of a session never finish. A line that still waits for its first words goes.
    public mutating func settle() {
        lines = lines.compactMap {
            guard case .said(let person, let text, false) = $0.content else { return $0 }
            return text.isEmpty ? nil : Line(id: $0.id, content: .said(person: person, text: text, final: true))
        }
    }
    private mutating func add(_ id: String, _ content: Content) {
        lines.append(Line(id: id, content: content))
        if lines.count > Self.most { lines.removeFirst(lines.count - Self.most) }
    }
    /// The newest words of either side, for the Lock Screen and the status bar.
    public var last: String {
        for line in lines.reversed() { if case .said(_, let text, _) = line.content, !text.isEmpty { return text } }
        return ""
    }
}
