import Foundation
import Testing
@testable import QuackKit

/// Asks the real local dashboard and the demo the same things and compares what the answers look like: fields, kinds, status
/// and, where the words are fixed, the words. The real one is always right; when this fails, the demo has to change.
@MainActor @Suite(.serialized, .enabled(if: ProcessInfo.processInfo.environment["QUACK_TEST_URL"] != nil))
struct DemoShapeTests {
    func sides() async throws -> (real: DemoSide, demo: DemoSide) {
        let url = URL(string: ProcessInfo.processInfo.environment["QUACK_TEST_URL"]!)!
        return (try await DemoSide(SharingTests.open(Dashboard(url: url, token: "")), duck: nil),
                try await DemoSide(API(.demo, transport: DemoTransport(scenes: [])), duck: "puddle"))
    }
    /// A local preview refuses a few things that a deployed dashboard does. The demo stands for a deployed one, so there its
    /// answer has to look like `like`, which the real one does show.
    func compareWithPreview(_ s: (real: DemoSide, demo: DemoSide), _ method: String, _ path: String, _ body: JSON? = nil, like: String? = nil) async throws {
        let real = try await s.real.ask(method, path, [:], body), demo = try await s.demo.ask(method, path, [:], body)
        #expect(real.status == 409 && real.body["detail"].text.contains("local preview"), "\(method) \(path): the real one can answer this now, so compare it directly")
        guard let like else { #expect(demo.status == 409 && demo.body["detail"].string != nil, "\(method) \(path): \(demo.body.compact)"); return }
        #expect(demo.status == 200, "\(method) \(path): \(demo.body.compact)")
        report("\(method) \(path) as \(like)", DemoShape.differences(real: DemoShape(try await s.real.ask("GET", like).body), demo: DemoShape(demo.body)))
    }
    func compare(_ what: String, _ real: DemoSide.Answer, _ demo: DemoSide.Answer, words: Bool, _ sides: (real: DemoSide, demo: DemoSide)) {
        // A refusal and an answer have nothing in common that is worth listing.
        var wrong = real.status == demo.status ? DemoShape.differences(real: DemoShape(real.body), demo: DemoShape(demo.body)) : []
        if real.status != demo.status { wrong.append("status \(real.status) in the real one, \(demo.status) in the demo (\(real.body["detail"].text) / \(demo.body["detail"].text))") }
        if real.type != demo.type { wrong.append("\(real.type) in the real one, \(demo.type) in the demo") }
        for key in ["detail", "message"] where words && real.status == demo.status {
            let a = sides.real.plain(real.body[key].text), b = sides.demo.plain(demo.body[key].text)
            if a != b { wrong.append("\(key) “\(a)” in the real one, “\(b)” in the demo") }
        }
        report(what, wrong)
    }
    /// One line for each difference, so a long list stays readable in the test's output.
    func report(_ what: String, _ wrong: [String]) { for one in wrong { Issue.record("\(what) · \(one)") } }
    /// Asks both. `path` and `body` may depend on what the same dashboard said before.
    @discardableResult
    func both(_ sides: (real: DemoSide, demo: DemoSide), _ method: String, _ path: String, _ query: [String: String] = [:], _ body: JSON? = nil, words: Bool = true) async throws -> (real: JSON, demo: JSON) {
        let a = try await sides.real.ask(method, path, query, body), b = try await sides.demo.ask(method, path, query, body)
        compare(([method, path] + query.values.sorted() + [body?.compact ?? ""]).filter { !$0.isEmpty }.joined(separator: " "), a, b, words: words, sides)
        return (a.body, b.body)
    }

    @Test func reading() async throws {
        let s = try await sides()
        for path in ["/api/health", "/api/config", "/api/agents", "/api/ducks", "/api/guests", "/api/log", "/api/chat/history", "/api/runs", "/api/firmware/{duck}", "/api/nothing",
                     "/api/firmware/nobody", "/api/runs/none", "/api/chat/images/none", "/api/sounds/chirp/0"] { try await both(s, "GET", path) }
        for path in ["/api/state", "/api/recordings", "/api/camera/snapshot"] {
            try await both(s, "GET", path, ["duck": "{duck}"])
            try await both(s, "GET", path, ["duck": "nobody"])
        }
    }
    @Test func suggestions() async throws {
        let s = try await sides()
        // An older dashboard has none.
        guard try await s.real.ask("DELETE", "/api/chips").status == 200 else { return }
        for query in [[:], ["duck": "{duck}"], ["duck": "nobody"]] { try await both(s, "DELETE", "/api/chips", query) }
    }
    @Test func moves() async throws {
        let s = try await sides()
        try await both(s, "GET", "/api/moves", ["q": "", "slot": "", "mode": "walk", "skip": "0"])
        try await both(s, "GET", "/api/moves/gallery")
        try await both(s, "DELETE", "/api/moves/{duck}/nothing")
    }
    /// Only a duck with a camera and a finder can look for things, so what both can say here is no.
    @Test func looking() async throws {
        let s = try await sides()
        try await both(s, "PUT", "/api/look/{duck}", [:], ["words": ["sock"]])
        try await both(s, "PUT", "/api/look/nobody", [:], ["words": []])
        for bad in [["words": "sock"], ["words": [], "also": 1], [:]] as [JSON] { try await both(s, "PUT", "/api/look/{duck}", [:], bad) }
    }
    @Test func settings() async throws {
        let s = try await sides()
        var choice: JSON = ["personality": "Calm", "agent_gestures": true, "agent_moves": true, "agent_camera": true]
        try await both(s, "PUT", "/api/config", [:], choice)
        choice = ["personality": 4]
        try await both(s, "PUT", "/api/config", [:], choice)
        try await both(s, "POST", "/api/models/options", [:], ["provider": "nobody"])
        try await both(s, "GET", "/api/log")
    }
    @Test func ducks() async throws {
        let s = try await sides()
        let form = { (name: String, mode: String, host: String, setup: String) -> JSON in
            ["name": .string(name), "color": "sky", "mode": .string(mode), "host": .string(host), "setup": .string(setup), "allow_motion": false]
        }
        try await both(s, "POST", "/api/ducks", [:], form("Pepper", "sim", "", ""))
        for bad in [form("Pepper", "sim", "", ""), form("  ", "sim", "", ""), form("stop", "sim", "", "")] { try await both(s, "POST", "/api/ducks", [:], bad) }
        for bad in [form("Basil", "robot", "", ""), form("Basil", "robot", "no way/", ""), form("Basil", "robot", "basil.local", "hello")] { try await compareWithPreview(s, "POST", "/api/ducks", bad) }
        try await both(s, "PUT", "/api/ducks/pepper", [:], form("Thyme", "sim", "", ""))
        try await both(s, "PUT", "/api/ducks/nobody", [:], form("Thyme", "sim", "", ""))
        try await both(s, "DELETE", "/api/ducks/pepper")
        try await both(s, "DELETE", "/api/ducks/pepper")
    }
    @Test func friendsAndNotes() async throws {
        let s = try await sides()
        let visit = { (name: String, ducks: JSON) -> JSON in ["name": .string(name), "ducks": ducks, "control": true, "supervised": true, "hours": 24] }
        for bad in [visit("", ["nobody"]), visit("Ada", [])] { try await both(s, "POST", "/api/guests", [:], bad) }
        try await compareWithPreview(s, "POST", "/api/guests", visit("Ada", ["nobody"]))
        try await both(s, "DELETE", "/api/guests/99999")
        try await both(s, "POST", "/api/notes", [:], ["text": ""])
        var a = try await s.real.ask("POST", "/api/notes", [:], ["text": "The cat sleeps at noon"]), b = try await s.demo.ask("POST", "/api/notes", [:], ["text": "The cat sleeps at noon"])
        compare("a note", a, b, words: true, s)
        let id = { (one: DemoSide.Answer) in one.body["notes"].array?.first { $0["text"].string == "The cat sleeps at noon" }?["id"].int ?? 0 }
        a = try await s.real.ask("DELETE", "/api/notes/\(id(a))"); b = try await s.demo.ask("DELETE", "/api/notes/\(id(b))")
        compare("delete a note", a, b, words: true, s)
        try await both(s, "DELETE", "/api/notes/99999")
    }
    /// Nothing here switches an agent on, so no model is ever asked.
    @Test func agents() async throws {
        let s = try await sides()
        let off: JSON = ["on": false, "minutes": 5, "gestures": true, "telegram": false, "photos": false, "senses": false, "speak": true]
        try await both(s, "PUT", "/api/agents/thinker/{duck}", [:], off.with(["minutes": 4]))
        try await both(s, "POST", "/api/agents/device/{duck}/stop")
        try await both(s, "DELETE", "/api/agents/telegram/people/99999")
        try await compareWithPreview(s, "PUT", "/api/agents/thinker/{duck}", off, like: "/api/agents")
        try await compareWithPreview(s, "PUT", "/api/agents/thinker/nobody", off)
        try await compareWithPreview(s, "POST", "/api/agents/thinker/{duck}/now")
        try await compareWithPreview(s, "PUT", "/api/agents/voice", ["provider": "gemini", "model": "", "voice": ""], like: "/api/agents")
        try await compareWithPreview(s, "PUT", "/api/agents/voice", ["provider": "nobody", "model": "", "voice": ""])
        try await compareWithPreview(s, "PUT", "/api/agents/telegram", ["on": false], like: "/api/agents")
        try await compareWithPreview(s, "POST", "/api/agents/telegram/link")
    }
    /// What a simulated duck can be asked. The rest exists only on a real one, which a test never touches.
    @Test func firmware() async throws {
        let s = try await sides(), ask = { (call: String) -> JSON in ["call": .string(call), "params": [:], "peer": ""] }
        for call in ["robot.health", "robot.vetbook", "map.wipe", "robot.enable", "system.info", "photo.list", "nobody.knows"] { try await both(s, "POST", "/api/firmware/{duck}", [:], ask(call)) }
        try await both(s, "POST", "/api/firmware/{duck}/get-up", [:], ["peer": ""])
        try await both(s, "POST", "/api/firmware/{duck}/report")
        try await both(s, "GET", "/api/firmware/{duck}/jobs/none")
        try await both(s, "GET", "/api/firmware/{duck}/photos/none")
    }
    /// A short drive makes a run on both sides, which is then read, rated and deleted.
    @Test func runs() async throws {
        let s = try await sides()
        for side in [s.demo, s.real] { try await side.makeRun() }
        try await both(s, "GET", "/api/runs")
        try await both(s, "GET", "/api/runs/{run}")
        try await both(s, "POST", "/api/runs/{run}", [:], ["task": "Two steps", "outcome": "success", "note": "Well done"])
        try await both(s, "POST", "/api/runs/{run}", [:], ["task": "Two steps", "outcome": "great", "note": ""])
        try await both(s, "POST", "/api/runs/{run}", [:], ["task": " ", "outcome": "success", "note": ""])
        for path in ["/api/runs/none", "/api/runs/{run}/camera/90000", "/api/runs/{run}/video", "/api/runs/{run}/sound", "/api/runs/hub"] { try await both(s, "GET", path) }
        try await both(s, "POST", "/api/runs/settings", [:], ["enabled": true, "camera": true, "audio": true, "text": true])
        try await both(s, "POST", "/api/runs/settings", [:], ["enabled": true])
        try await both(s, "DELETE", "/api/runs/{run}")
        try await both(s, "DELETE", "/api/runs/none")
    }
    @Test func recordings() async throws {
        let s = try await sides()
        try await both(s, "POST", "/api/recordings/stop", ["duck": "{duck}"])
        try await both(s, "POST", "/api/recordings", ["duck": "{duck}"])
        try await both(s, "POST", "/api/recordings", ["duck": "{duck}"])
        try await Task.sleep(for: .seconds(1))
        try await both(s, "POST", "/api/recordings/stop", ["duck": "{duck}"])
        for side in [s.demo, s.real] { try await side.findTake() }
        try await both(s, "GET", "/api/recordings/{take}", ["duck": "{duck}"])
        try await both(s, "DELETE", "/api/recordings/{take}", ["duck": "{duck}"])
        try await both(s, "GET", "/api/recordings/none", ["duck": "{duck}"])
    }
    @Test func stopping() async throws {
        let s = try await sides()
        let all = { (ducks: JSON) -> JSON in ["ducks": ducks, "source": "button", "release": false] }
        let a = try await s.real.ask("POST", "/api/control/stop", [:], all([.string(s.real.duck)])), b = try await s.demo.ask("POST", "/api/control/stop", [:], all([.string(s.demo.duck)]))
        compare("stop", a, b, words: true, s)
        try await both(s, "POST", "/api/control/stop", [:], all(["nobody"]))
    }

    @Test func liveLink() async throws {
        let s = try await sides()
        let script: [(action: String, fields: JSON, wait: Double)] = [
            ("fly", [:], 0), ("head", ["to": ["nobody": [0, 0]]], 0), ("arm", [:], 0.2), ("head", ["yaw": 20, "pitch": 5, "roll": 0, "neck": 0], 0.3), ("head", ["yaw": 400], 0.1),
            ("mouth", ["level": 0.5], 0.2), ("mouth", ["level": 3], 0.1), ("pose", ["height": -10, "roll": 0, "pitch": 5], 0.3), ("aim", ["x": 0.2, "y": 0.1, "aspect": 1.33], 0.3), ("sound", ["name": "chirp"], 0.6), ("sound", ["name": "moo"], 0.1),
            ("light", ["on": true, "name": "red", "level": 0.5], 0.2), ("volume", ["level": 0.4], 0.2), ("photo", [:], 0.3), ("move", ["name": "nonexistent"], 0.1), ("express", ["name": "nonexistent"], 0.1),
            ("express", ["name": "yes"], 2.4), ("drive", ["x": 0.5, "speed": 0.2], 0.4), ("release", [:], 0.4),
            ("play", ["name": "solo", "on": true, "alone": true], 0.8), ("play", ["name": "solo", "on": false], 0.5), ("play", ["name": "ball", "on": true], 0.5), ("play", ["name": "ball", "on": false], 0.5), ("play", ["name": "chess", "on": true], 0.1),
            ("combo", ["steps": ["look left", "chirp"]], 2.5), ("combo", ["steps": ["fly to the moon"]], 0.1), ("combo", ["steps": []], 0.1), ("combo", ["steps": ["walk forward 1", "look right"]], 0.5),
            ("head", ["yaw": 0], 0.1), ("stop", [:], 0.4), ("head", ["yaw": 0], 0.1), ("arm", ["keep": true], 0.3), ("seat", ["on": true], 3), ("drive", ["x": 0.5], 0.2), ("seat", ["on": false], 3), ("stop", [:], 0.2),
        ]
        async let one = s.real.talk(script), two = s.demo.talk(script)
        let (real, demo) = try await (one, two)
        var types = Set(real.shapes.keys).union(demo.shapes.keys)
        // A dashboard from before the suggestions sends none, and it has no way to clear them either.
        if try await s.real.ask("DELETE", "/api/chips").status != 200 { #expect(real.shapes["chips"] == nil); types.remove("chips") }
        for type in types.sorted() {
            report(type, DemoShape.differences(real: real.shapes[type] ?? .unknown, demo: demo.shapes[type] ?? .unknown))
            #expect(real.shapes[type] != nil && demo.shapes[type] != nil, "\(type) comes from only one of them")
        }
        for (a, b) in zip(real.replies, demo.replies) where a != b { Issue.record("real: \(a) · demo: \(b.components(separatedBy: " → ").last ?? b)") }
    }
    @Test func otherSockets() async throws {
        let s = try await sides()
        for (path, hello) in [("/ws/voice", "nobody"), ("/ws/thinker", "{}"), ("/ws/video", "next"), ("/ws/video", "tags"), ("/ws/video", "hello")] {
            let a = await s.real.greet(path, hello), b = await s.demo.greet(path, hello)
            #expect(a == b, "\(path) after “\(hello)”, in the real one: \(a), in the demo: \(b)")
        }
    }
    @Test func chatting() async throws {
        let s = try await sides()
        // Without a model the dashboard understands simple requests by itself. With one, asking would cost money.
        try #require(try await s.real.api.settings().agent?.provider == "local")
        func lines(_ side: DemoSide, _ text: String) async throws -> [String: DemoShape] {
            let body = try JSONEncoder().encode(["message": .string(text), "peer": "", "picture": false] as JSON)
            var all: [String: DemoShape] = [:]
            for try await line in side.api.transport.lines(for: side.api.request("/api/chat/stream", method: "POST", body: body, timeout: 60)) where !line.isEmpty {
                let one = try JSONDecoder().decode(JSON.self, from: Data(line.utf8)), type = one["type"].string ?? "?"
                all[type] = (all[type] ?? .unknown) + DemoShape(one)
            }
            return all
        }
        for text in ["Battery?", "Look left then chirp"] {
            let a = try await lines(s.real, text), b = try await lines(s.demo, text)
            for type in Set(a.keys).intersection(b.keys).sorted() {
                report("\(type) after “\(text)”", DemoShape.differences(real: a[type]!, demo: b[type]!))
            }
            #expect(a["done"] != nil && b["done"] != nil && b["text"] != nil, "\(a.keys.sorted()) / \(b.keys.sorted())")
        }
        try await both(s, "GET", "/api/chat/history")
        for side in [s.real, s.demo] {
            await #expect(throws: QuackError.refused("Invalid request")) { _ = try await lines(side, "") }
        }
    }
}
