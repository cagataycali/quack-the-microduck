import Foundation
import Testing
@testable import QuackKit

/// What an answer looks like without its values: which keys, and which kind of thing under each.
/// Several answers of one kind are laid over each other, so a list says what any of its rows can hold.
indirect enum DemoShape: Equatable, Sendable {
    /// Null, or a list with nothing in it: nothing can be said about it.
    case unknown
    case bool, number, text
    case list(DemoShape), object([String: DemoShape])
    /// Different kinds in the same place, such as an effect that is a word or a number.
    case mixed

    init(_ json: JSON) {
        switch json {
        case .null: self = .unknown
        case .bool: self = .bool
        case .number: self = .number
        case .string: self = .text
        case .array(let all): self = .list(all.map(DemoShape.init).reduce(.unknown, +))
        case .object(let all): self = .object(all.mapValues(DemoShape.init))
        }
    }
    static func + (a: DemoShape, b: DemoShape) -> DemoShape {
        switch (a, b) {
        case (.unknown, _): b
        case (_, .unknown): a
        case (.list(let x), .list(let y)): .list(x + y)
        case (.object(let x), .object(let y)): .object(x.merging(y, uniquingKeysWith: +))
        default: a == b ? a : .mixed
        }
    }
    private var kind: String {
        switch self { case .unknown: "nothing"; case .bool: "a yes or no"; case .number: "a number"; case .text: "text"; case .list: "a list"; case .object: "an object"; case .mixed: "different kinds" }
    }
    /// Objects whose keys are ids or names instead of fields. Only what they hold is compared.
    static let named: Set<String> = ["ducks", "thinkers", "names", "previews", "skills", "tallies"]

    /// Everything in which the demo is unlike the real dashboard. Empty when they agree.
    static func differences(real: DemoShape, demo: DemoShape, at path: String = "") -> [String] {
        let here = path.isEmpty ? "the answer" : path
        switch (real, demo) {
        case (.unknown, _), (_, .unknown): return []
        case (.list(let a), .list(let b)): return differences(real: a, demo: b, at: path + "[]")
        case (.object(let a), .object(let b)):
            if named.contains(path.split(separator: ".").last.map(String.init) ?? "") {
                return differences(real: a.values.reduce(.unknown, +), demo: b.values.reduce(.unknown, +), at: path + ".*")
            }
            return Set(a.keys).union(b.keys).sorted().flatMap { key -> [String] in
                let at = path.isEmpty ? key : path + "." + key
                guard let x = a[key] else { return ["\(at): only the demo has it"] }
                guard let y = b[key] else { return ["\(at): the demo lacks it"] }
                return differences(real: x, demo: y, at: at)
            }
        default: return real == demo ? [] : ["\(here): \(real.kind) in the real one, \(demo.kind) in the demo"]
        }
    }
}

/// One of the two dashboards, asked in exactly the same way as the other.
@MainActor final class DemoSide {
    let api: API
    /// A simulated duck, because that is what a local dashboard has.
    let duck: String, name: String
    init(_ api: API, duck: String?) async throws {
        self.api = api
        let all = try await api.duckRecords()
        let one = all.first { $0.id == duck } ?? all[0]
        self.duck = one.id; name = one.name
    }

    struct Answer { var status: Int; var body: JSON; var type: String }
    func ask(_ method: String, _ path: String, _ query: [String: String] = [:], _ body: JSON? = nil) async throws -> Answer {
        let request = api.request(filled(path), query: query.mapValues(filled), method: method, body: try body.map { try JSONEncoder().encode($0) }, timeout: 60)
        let (data, response) = try await api.transport.data(for: request)
        return Answer(status: response.statusCode, body: (try? JSONDecoder().decode(JSON.self, from: data)) ?? .null, type: response.mimeType ?? "")
    }
    /// What `{run}` and `{take}` in a path stand for on this side.
    var known: [String: String] = [:]
    func filled(_ text: String) -> String { known.reduce(text.replacingOccurrences(of: "{duck}", with: duck)) { $0.replacingOccurrences(of: "{\($1.key)}", with: $1.value) } }
    /// Walks a step, and waits until the run of it can be read.
    func makeRun() async throws {
        _ = try await talk([("arm", [:], 0.4), ("combo", ["steps": ["walk forward 1", "look left"]], 3.5)])
        for _ in 0..<100 {
            let list = try await ask("GET", "/api/runs", ["duck": duck]).body
            if list["active"].array?.isEmpty == true, let run = list["runs"].array?.first(where: { $0["title"].text.hasPrefix("walk forward 1") }), let id = run["id"].string { known["run"] = id; return }
            try await Task.sleep(for: .milliseconds(100))
        }
        Issue.record("No run of the walk on \(name)")
    }
    func findTake() async throws { known["take"] = try await ask("GET", "/api/recordings", ["duck": duck]).body["takes"][0]["id"].string ?? "missing" }
    /// The two ducks have different names and know different moves, which must not count as a difference.
    func plain(_ text: String) -> String { text.replacingOccurrences(of: name, with: "The duck").replacingOccurrences(of: "Its moves are [^.]*\\.", with: "Its moves are these.", options: .regularExpression) }

    /// Sends commands over the live link, one after another, and keeps everything that comes back.
    func talk(_ script: [(action: String, fields: JSON, wait: Double)]) async throws -> (shapes: [String: DemoShape], replies: [String]) {
        let socket = api.socket("/ws")
        defer { socket.close() }
        var shapes: [String: DemoShape] = [:], replies: [String] = [], latest = JSON.null
        func next() async throws -> JSON {
            guard case .text(let text) = try await socket.receive() else { return .null }
            let packet = try JSONDecoder().decode(JSON.self, from: Data(text.utf8)), type = packet["type"].string ?? "?"
            var seen = packet
            // The other ducks of the demo include one that is shown as a real one.
            if type == "flock" { seen = ["type": "flock", "ducks": .array(packet["ducks"].array?.filter { $0["id"].string == duck } ?? [])] }
            if type == "state" { latest = packet["ducks"][duck]; seen = packet.with(["ducks": [duck: latest]]) }
            shapes[type] = (shapes[type] ?? .unknown) + DemoShape(seen)
            return packet
        }
        func watch(for seconds: Double) async throws {
            let end = ProcessInfo.processInfo.systemUptime + seconds
            while ProcessInfo.processInfo.systemUptime < end { _ = try await next() }
        }
        while latest.isNull { _ = try await next() }
        try await socket.send(.text(JSON.object(["select": [.string(duck)]]).compact))
        try await socket.send(.text(JSON.object(["watch": .array(Sense.allCases.map { .string($0.rawValue) })]).compact))
        try await watch(for: 0.6)
        for (n, step) in script.enumerated() {
            var packet = step.fields.object ?? [:]
            packet["action"] = .string(step.action); packet["id"] = .string("\(n)")
            if packet["to"] == nil { packet["to"] = [duck: [latest["control"]["epoch"], latest["control"]["stamp"]]] }
            try await socket.send(.text(JSON.object(packet).compact))
            let end = ProcessInfo.processInfo.systemUptime + 8
            var reply = JSON.null
            while reply.isNull, ProcessInfo.processInfo.systemUptime < end {
                let packet = try await next()
                if packet["id"].string == "\(n)" || packet["type"].string == "error" { reply = packet }
            }
            replies.append("\(step.action) \(step.fields.compact) → \(reply["type"].string ?? "no answer"): \(plain(reply["message"].string ?? ""))")
            try await watch(for: step.wait)
        }
        return (shapes, replies)
    }
    /// The first message on another socket after saying `hello`, or the code it closed with.
    func greet(_ path: String, _ hello: String) async -> String {
        let socket = api.socket(path, query: ["duck": duck])
        defer { socket.close() }
        do {
            try await socket.send(.text(hello))
            if case .text(let text) = try await socket.receive() { return plain(try JSONDecoder().decode(JSON.self, from: Data(text.utf8)).text) }
            return "bytes"
        } catch let closed as SocketClosed { return "closed \(closed.code)" } catch { return "\(error)" }
    }
}
