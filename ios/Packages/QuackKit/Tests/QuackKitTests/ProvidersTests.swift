import Foundation
import Testing
@testable import QuackKit

@Suite struct ProvidersTests {
    static func provider(_ json: String) throws -> Provider { try JSONDecoder().decode(Provider.self, from: Data(json.utf8)) }
    static func openai() throws -> Provider {
        try provider(#"{"id":"openai","label":"OpenAI","model":"big","key":"required","has_key":true,"url":null,"region":null,"generation":{"levels":["low","high","max"],"output":128000,"can_set_verbosity":true,"fast_supported":true,"tier":"auto","effort":"auto","verbosity":"default"}}"#)
    }
    static func server() throws -> Provider {
        try provider(#"{"id":"compatible","label":"OpenAI-compatible","model":"m","key":"optional","has_key":true,"url":"http://a.local/v1","region":null,"generation":{"levels":[],"output":null,"can_set_verbosity":false,"fast_supported":false,"tier":"auto","effort":"auto","verbosity":"default"}}"#)
    }

    @Test func keepsWhatIsSaved() throws {
        let draft = ModelDraft(try Self.openai())
        #expect(draft.problem == nil && draft.generation?.output == 128_000 && draft.lookup == nil)
        #expect(draft.efforts.map(\.label) == ["Highest supported · Max", "Provider default", "Low", "High", "Max"])
        #expect(draft.tiers.last?.label == "Fast · 2× token price")
        let sent = String(decoding: try JSONEncoder().encode(draft.choice), as: UTF8.self)
        #expect(!sent.contains("api_key") && !sent.contains("effort"))
    }
    @Test func anotherModelForgetsTheTuning() throws {
        var draft = ModelDraft(try Self.openai())
        draft.effort = "low"; draft.tier = "fast"
        draft.model = "small"
        #expect(draft.effort == nil && draft.tier == nil && draft.generation == nil && draft.efforts.isEmpty)
        #expect(draft.lookup == ModelChoice(provider: "openai", model: "small"))
        draft.found = draft.saved.generation
        #expect(draft.tiers.count == 3)
        draft.model = " "
        #expect(draft.problem == "Choose a model" && draft.lookup == nil)
    }
    @Test func keys() throws {
        var draft = ModelDraft(try Self.openai())
        draft.key = .remove
        #expect(draft.choice.api_key == "" && draft.problem == "Add an API key for OpenAI")
        draft.key = .new("  sk-1\n")
        #expect(draft.choice.api_key == "sk-1" && draft.problem == nil)
        // The dashboard drops the key when the address changes, so the app says it is not saved.
        var other = ModelDraft(try Self.server())
        #expect(other.hasSavedKey)
        other.url = "http://b.local/v1"
        #expect(!other.hasSavedKey && other.problem == nil)
        other.url = ""
        #expect(other.problem == "Enter the server's base URL")
    }
    @Test func changes() throws {
        let agent: QuackKit.Settings.Agent = try JSONDecoder().decode(QuackKit.Settings.Agent.self, from: Data(#"{"provider":"openai","locked":false,"options":[]}"#.utf8))
        var draft = ModelDraft(try Self.openai())
        #expect(!draft.differs(from: agent))
        draft.effort = "auto"
        #expect(!draft.differs(from: agent))
        draft.effort = "low"
        #expect(draft.differs(from: agent))
        #expect(ModelDraft(try Self.server()).differs(from: agent))
        #expect(ModelDraft(agent) == nil)
    }
    @Test func finder() {
        #expect(Finder.score("set", title: "Settings") == 1)
        #expect(Finder.score("wifi care", title: "Care", keywords: "health wifi") == 4)
        #expect(Finder.score("kick right", title: "Kick right")! < Finder.score("right", title: "Kick right")!)
        #expect(Finder.score("çağ", title: "Cagatay") == 1)
        #expect(Finder.score("moon", title: "Moves") == nil && Finder.score("  ", title: "Moves") == nil)
    }
}

@Suite struct DuckFormTests {
    func book(bluetooth: Bool = false) throws -> DuckBook {
        try JSONDecoder().decode(DuckBook.self, from: Data(#"""
        {"bluetooth":\#(bluetooth),"ducks":[
        {"id":"duck","name":"Pip","color":"cream","mode":"sim","host":"","robot_id":"","has_setup":false,"allow_motion":false,"locked":false},
        {"id":"rex","name":"Rex","color":"sky","mode":"robot","host":"rex.local","robot_id":"r1","has_setup":true,"allow_motion":true,"locked":false}]}
        """#.utf8))
    }
    let code = "md1:duck-7:" + String(repeating: "aB", count: 32)

    @Test func setupCode() {
        #expect(SetupCode.find(in: "https://x.example/#s:" + code + "\n") == code)
        #expect(SetupCode.find(in: code + "0") == nil && SetupCode.find(in: "md1:duck:12") == nil)
    }
    @Test func realDucks() throws {
        let book = try book()
        var form = DuckForm(name: "Kit", mode: .robot)
        #expect(form.problem(in: book)?.contains("IP address") == true)
        #expect(form.problem(in: try self.book(bluetooth: true))?.contains("setup code") == true)
        form.host = "192.0.2.4"
        #expect(form.problem(in: book)?.contains("setup code") == true)
        form.setup = code
        #expect(form.problem(in: book) == nil)
        form.host = "a..b"
        #expect(form.problem(in: book) != nil)
        // Changing one keeps the saved code, and its own name is no clash.
        #expect(DuckForm(book.ducks[1]).problem(in: book, id: "rex") == nil)
    }
    @Test func names() throws {
        let book = try book()
        #expect(DuckForm(name: " pip ").problem(in: book) == "Another duck is already called pip")
        #expect(DuckForm(name: "  ").problem(in: book) != nil && DuckForm(name: "Kit").problem(in: book) == nil)
        let next = DuckForm.suggested(beside: book.ducks)
        #expect(next.name == "Sunny" && next.color == .lavender && next.mode == .sim)
    }
    @MainActor @Test func choosing() async throws {
        let flock = Flock(API(Dashboard(url: URL(string: "http://127.0.0.1:1")!, token: ""), transport: ThreeDucks()), open: "a")
        flock.start(); defer { flock.stop() }
        for _ in 0..<200 where flock.connection != .open { try await Task.sleep(for: .milliseconds(5)) }
        #expect(flock.targets.map(\.id) == ["a"])
        flock.mean(["a", "c"])
        #expect(flock.open == nil && flock.targets.map(\.id) == ["a", "c"])
        flock.mean(["b"])
        #expect(flock.focus?.id == "b" && flock.targets.map(\.id) == ["b"])
        flock.mean(["a", "b", "c"])
        #expect(flock.targets.count == 3)
        flock.mean([])
        #expect(flock.targets.isEmpty)
    }
}

/// Says hello with three ducks and then stays quiet.
private final class ThreeDucks: Transport {
    func data(for request: URLRequest) async throws -> (Data, HTTPURLResponse) { throw QuackError.unreachable }
    func lines(for request: URLRequest) -> AsyncThrowingStream<String, Error> { AsyncThrowingStream { $0.finish() } }
    func socket(for request: URLRequest) -> any Socket { Hello() }
    final class Hello: Socket, @unchecked Sendable {
        var said = 0
        func send(_ frame: SocketFrame) async throws {}
        func receive() async throws -> SocketFrame {
            said += 1
            switch said {
            case 1: return .text(#"{"type":"flock","ducks":[{"id":"a"},{"id":"b"},{"id":"c"}]}"#)
            case 2: return .text(#"{"type":"state","peer":"p","chat":0,"ducks":{"a":{},"b":{},"c":{}}}"#)
            default: try await Task.sleep(for: .seconds(60)); throw SocketClosed(code: 1006)
            }
        }
        func close() {}
    }
}
