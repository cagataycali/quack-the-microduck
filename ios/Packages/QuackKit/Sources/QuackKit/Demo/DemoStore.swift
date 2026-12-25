import Foundation

/// What the demo dashboard remembers while the app runs: the activity of everyone, and notes.
final class DemoStore {
    private(set) var rows: [Row] = []
    private(set) var lastChat = 0
    var notes: [Note] = []
    /// Pictures shown in chat, by key.
    var pictures: [String: Data] = [:]
    /// Pictures of the past are drawn when somebody looks at them.
    var scenes: [String: (x: Double, y: Double, yaw: Double)] = [:]
    static let most = 5000

    @discardableResult
    func add(_ actor: String, _ kind: String, _ text: String, _ channel: String = "chat", _ duck: String = "", parts: [Part] = [], at ts: Double = Date().timeIntervalSince1970) -> Row {
        let row = Row(id: (rows.last?.id ?? 0) + 1, ts: ts, kind: kind, actor: actor, text: text, channel: channel, duck: duck, parts: parts)
        rows.append(row)
        if kind == "user" || kind == "reply" || !parts.isEmpty { lastChat = row.id }
        if rows.count > Self.most { rows.removeFirst(500) }
        return row
    }
    func conversation(before: Int, after: Int) -> [Row] {
        Array(rows.filter { $0.id > after && $0.id < (before > 0 ? before : .max) && ($0.kind == "user" || $0.kind == "reply" || !$0.parts.isEmpty) }.suffix(40))
    }
    func recent(after: Int) -> [Row] { Array(rows.filter { $0.id > after }.suffix(80)) }
    func thoughts(_ duck: String) -> [Row] { Array(rows.reversed().filter { $0.kind == "thought" && $0.duck == duck }.prefix(5)) }

    static func json(_ row: Row) -> JSON {
        var o: [String: JSON] = ["id": .number(Double(row.id)), "ts": .number(row.ts), "actor": .string(row.actor), "kind": .string(row.kind), "text": .string(row.text), "channel": .string(row.channel), "duck": .string(row.duck)]
        if !row.parts.isEmpty { o["parts"] = .array(row.parts.map(json)) }
        return .object(o)
    }
    /// A row of the log, which is without the pieces of an answer.
    static func line(_ row: Row) -> JSON { var plain = row; plain.parts = []; return json(plain) }
    static func json(_ part: Part) -> JSON {
        func pictures(_ all: [Picture]) -> JSON { .array(all.map { ["key": .string($0.key), "label": .string($0.label)] }) }
        switch part {
        case .text(let v): return ["type": "text", "text": .string(v)]
        case .reasoning(let v): return ["type": "reasoning", "text": .string(v)]
        case .tool(let t):
            var o: [String: JSON] = ["type": t.ok == nil ? "tool_start" : "tool", "id": .maybe(t.id), "name": .string(t.name), "input": .string(t.input ?? ""), "images": pictures(t.images)]
            if let ok = t.ok { o["ok"] = .bool(ok); o["text"] = .string(t.text); o["ms"] = .number(t.ms ?? 0) }
            return .object(o)
        case .pictures(let v): return ["type": "frames", "images": pictures(v)]
        case .busy: return ["type": "busy"]
        case .done: return ["type": "done"]
        case .failed(let v): return ["type": "error", "text": .string(v)]
        case .unknown(let v): return ["type": .string(v)]
        }
    }
}

/// The invented content of the demo, from Resources/demo.json.
struct DemoContent {
    let json: JSON
    let faces: [String: DemoTrack]
    /// Moves a library offers. `lead` ones are known by every duck from the start.
    let library: [JSON]

    static let shared = DemoContent()
    init() {
        json = Bundle.module.url(forResource: "demo", withExtension: "json").flatMap { try? Data(contentsOf: $0) }.flatMap(JSON.init(parsing:)) ?? [:]
        faces = (json["expressions"].object ?? [:]).mapValues(DemoTrack.init)
        library = json["moves"].array ?? []
    }
    func move(_ json: JSON) -> DemoMove {
        let track = DemoTrack(json)
        return DemoMove(move: Move(name: json["name"].string ?? "", label: json["label"].string ?? "", seconds: json["seconds"].double ?? track.seconds, about: json["about"].string ?? "",
                                   source: "\(json["id"].string ?? "")@\(json["sha"].string ?? "")", trusted: json["ok"].bool ?? true, travel: json["travel"].double ?? 0, height: json["height"].double ?? 0),
                        track: track, seated: json["seated"].bool ?? false)
    }
}
