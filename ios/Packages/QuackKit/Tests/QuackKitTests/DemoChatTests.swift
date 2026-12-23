import Foundation
import Testing
@testable import QuackKit

/// The demo's agent: what it understands, and what a person sees it do.
@MainActor @Suite(.serialized) struct DemoChatTests {
    /// Every sentence here is one that a person who opens the demo might type.
    @Test func understands() {
        let content = DemoContent.shared, moves = content.library.map(content.move)
        func wish(_ text: String) -> DemoMind { DemoMind(text, flock: ["Biscuit", "Puddle", "Plum"], faces: content.faces, words: content.json["words"], moves: moves.map(\.move.label)) { DemoStep.find($0, in: moves) != nil } }
        let all: [(String, DemoMind.Wish)] = [
            ("Battery?", .status(warm: false)), ("How are you?", .status(warm: false)), ("Hello, how are you all?", .status(warm: false)), ("Are your motors hot?", .status(warm: true)),
            ("What do you see?", .look("")), ("Take a look around", .look("")), ("Do you see the cat?", .look("cat")), ("Can you see anyone?", .look("person")), ("Is the cat home?", .look("cat")), ("Who is there?", .look("")),
            ("Where is the cat?", .seen("cat")), ("Have you seen my bag?", .seen("backpack")), ("Where are you?", .places),
            ("Look left, then chirp", .steps(["look left", "chirp"])), ("Look left and chirp", .steps(["look left", "chirp"])), ("walk forward", .steps(["walk forward"])), ("Walk forward 2", .steps(["walk forward 2"])),
            ("Please walk two steps forward, then turn right", .steps(["walk forward 2", "turn right"])), ("Can you take a step back?", .steps(["walk back 1"])), ("Turn around", .steps(["turn around"])), ("turn left 90 degrees", .steps(["turn left 90 degrees"])),
            ("sit down", .steps(["sit down"])), ("nod", .steps(["yes"])), ("Shake your head", .steps(["no"])), ("red light", .steps(["red light"])), ("turn on the light", .steps(["white light"])), ("do the little bow", .steps(["little bow"])), ("be curious", .steps(["curious"])),
            ("Go to the kitchen", .go("kitchen")), ("Can you walk to the sofa?", .go("sofa")), ("go to kitchen and look left", .steps(["go to kitchen", "look left"])), ("explore", .explore), ("Explore the flat", .explore),
            ("Dance!", .trick), ("Show me a trick", .trick), ("Surprise me", .trick), ("Play with the ball", .play(.ball)), ("chase the laser", .play(.laser)), ("wander around", .play(.solo)), ("Follow me", .play(.follow)), ("stop playing", .play(nil)),
            ("Stop!", .stop), ("stop", .stop), ("Take a photo", .photo), ("volume 40%", .volume(40)), ("Be quiet", .volume(35)), ("How far have you walked?", .lifetime),
            ("Remember that Robin likes tea", .remember("Robin likes tea")), ("What do you remember?", .recall("")), ("What do you know about the cat?", .recall("cat")), ("Forget the note about Robin", .forgetNote("robin")),
            ("Find moves hop", .find("hop")), ("Learn puddle hop", .learn("puddle_hop")), ("Teach Puddle a new trick", .learn("")), ("Hello", .talk("hello")), ("Thank you!", .talk("thanks")), ("Are you real?", .talk("who")), ("What can you do?", .talk("help")),
            ("Tell me about quantum gravity", .lost), ("", .talk("hello")),
        ]
        for (text, wanted) in all { let got = wish(text).wish; #expect(got == wanted, "“\(text)” became \(got)") }
        #expect(wish("Biscuit, look left").ducks == ["Biscuit"])
        #expect(wish("Puddle and Plum, sit down").ducks == ["Puddle", "Plum"] && wish("Puddle and Plum, sit down").wish == .steps(["sit down"]))
        #expect(wish("Everyone dance").everyone && wish("everyone, look all around").wish == .steps(["look all around"]))
    }

    struct Turn { var parts: [Part] = []; var text: String { parts.compactMap { if case .text(let v) = $0 { v } else { nil } }.joined() }
        var tools: [Part.Tool] { parts.compactMap { if case .tool(let t) = $0, t.ok != nil { t } else { nil } } } }
    /// Says something with a live link that shows `ducks`, as the app does.
    func ask(_ text: String, _ ducks: [String], scenes: [String] = [], transport: DemoTransport? = nil) async throws -> Turn {
        let api = API(.demo, transport: transport ?? DemoTransport(scenes: scenes)), link = api.socket("/ws")
        defer { link.close() }
        var peer = ""
        while peer.isEmpty { if case .text(let hello) = try await link.receive(), let j = JSON(parsing: Data(hello.utf8)) { peer = j["peer"].string ?? "" } }
        try await link.send(.text(JSON.object(["select": .array(ducks.map(JSON.string))]).compact))
        let reader = Task { while true { _ = try await link.receive() } }
        defer { reader.cancel() }
        var turn = Turn()
        for try await part in api.ask(text, peer: peer) { Part.add(part, to: &turn.parts) }
        return turn
    }
    @Test func looksAndSays() async throws {
        let turn = try await ask("What do you see?", ["biscuit"])
        let tool = try #require(turn.tools.first)
        #expect(tool.name == "camera" && tool.ok == true && tool.images.count == 1)
        #expect(turn.text.hasPrefix("I see "), "\(turn.text)")
    }
    @Test func aSimulatedDuckBorrowsTheCamera() async throws {
        let turn = try await ask("What do you see?", ["puddle"])
        #expect(turn.text.contains("Puddle is simulated and has no camera, so I looked through Biscuit's."), "\(turn.text)")
    }
    @Test func movesAndIsRemembered() async throws {
        let demo = DemoTransport(scenes: [])
        let turn = try await ask("Look left and chirp", ["puddle"], transport: demo)
        #expect(turn.text.contains("Puddle looked left and chirped."), "\(turn.text)")
        #expect(turn.tools.first?.name == "perform" && turn.tools.first?.ok == true, "\(turn.tools)")
        let api = API(.demo, transport: demo), rows = try await api.history()
        #expect(rows.suffix(2).map(\.kind) == ["user", "reply"] && rows.last?.parts.isEmpty == false)
        let runs: Runs = try await api.get("/api/runs")
        #expect(runs.runs.first?.source == "chat" && runs.runs.first?.prompt == "Look left and chirp" && runs.runs.first?.reply.contains("looked left") == true, "\(String(describing: runs.runs.first))")
    }
    /// The real duck moves only after a person has enabled its controls. The answer says so.
    @Test func asksForTheControls() async throws {
        let turn = try await ask("Look left", ["biscuit"])
        #expect(turn.text.contains("enable the controls first"), "\(turn.text)")
        let armed = try await ask("Go to the bookshelf", ["biscuit"], scenes: ["armed"])
        #expect(armed.text.contains("walked to the bookshelf"), "\(armed.text)")
    }
    @Test func everythingElseHasAnAnswer() async throws {
        let demo = DemoTransport(scenes: ["armed"])
        // DEMO_TALK=<file> asks more and writes everything down, to read how it sounds.
        let file = ProcessInfo.processInfo.environment["DEMO_TALK"], more = file == nil ? [] : ["Do you see the cat?", "Do you see a book?", "Dance!", "Go to the kitchen", "Go to the cat", "explore", "Play with the ball", "stop playing", "Take a photo", "Learn puddle hop", "do the puddle hop",
            "forget the puddle hop", "Learn heron stand", "everyone, look left and chirp", "Puddle, go to the kitchen", "Puddle and Plum, sit down", "Are you real?", "Are your motors hot?", "Tell me a joke", "wave", "red light", "walk to the moon"]
        var transcript = ""
        defer { if let file { try? transcript.write(toFile: file, atomically: true, encoding: .utf8) } }
        for text in ["Battery?", "Where is the cat?", "How far have you walked?", "Remember that tea is at four", "What do you remember?", "Forget the note about tea", "Find moves hop", "Hello", "What can you do?", "volume 40", "Where are you?", "Tell me about physics", "Stop"] + more {
            let turn = try await ask(text, ["biscuit"], transport: demo)
            transcript += "> \(text)\n" + turn.tools.map { "   [\($0.name) \($0.ok == true ? "ok" : "no") \($0.ms ?? 0) ms] \($0.text)\n" }.joined() + turn.text + "\n\n"
            #expect(turn.text.count > 5 && !turn.text.contains("{"), "\(text): \(turn.text)")
            #expect(file != nil || turn.tools.allSatisfy { $0.ok == true }, "\(text): \(turn.tools)")
        }
    }
}
