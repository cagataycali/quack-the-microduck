import Foundation
import Testing
@testable import QuackKit

/// Who gets what, and what the person is asked before it goes there.
struct SharingTests {
    static let home = Dashboard(url: URL(string: "https://home.example.com")!, token: "t", id: "p1")
    static func store() -> Consent { Consent(UserDefaults(suiteName: "sharing-" + UUID().uuidString)!) }
    /// A phone on which the person said yes to everything.
    static func open(_ dashboard: Dashboard) -> API {
        let consent = store()
        for kind in SharedKind.allCases { for one in [AIService.openAI, .anthropic, .google, .amazon] { consent.allow(Sharing(kind: kind, service: one), at: dashboard) } }
        return API(dashboard, consent: consent)
    }
    static func settings(_ provider: String, _ more: [String: JSON] = [:], keys: [String] = [], locked: Bool = false) throws -> Settings {
        let options: [JSON] = ["local", "anthropic", "openai", "gemini", "bedrock", "ollama", "compatible"].map { id in
            var one: [String: JSON] = ["id": .string(id), "label": .string(id.titled), "model": "m", "key": "", "has_key": .bool(keys.contains(id)), "generation": [:]]
            if id == provider { one.merge(more) { $1 } }
            return .object(one)
        }
        let all: JSON = ["agent": ["provider": .string(provider), "locked": .bool(locked), "options": .array(options)]]
        return try JSONDecoder().decode(Settings.self, from: JSONEncoder().encode(all))
    }
    static func voice(_ provider: String, ready: Bool = true) throws -> VoiceInfo { try JSONDecoder().decode(VoiceInfo.self, from: Data(#"{"provider":"\#(provider)","ready":\#(ready)}"#.utf8)) }

    @Test func theServiceIsNamed() throws {
        for (id, name) in ["anthropic": "Anthropic", "openai": "OpenAI", "gemini": "Google", "bedrock": "Amazon Web Services"] {
            let one = try #require(Sharing.made(.messages, Self.settings(id), nil))
            #expect(one.names == name && one.title == "Send your messages to \(name)?" && one.service?.page != nil)
            #expect(one.refusal() == "Open Quack first. It asks you once before your words go to \(name).")
        }
    }
    @Test func nothingToAskWhenNothingLeavesHome() throws {
        #expect(try Sharing.made(.messages, Self.settings("local", keys: ["openai"]), nil) == nil)
        #expect(try Sharing.made(.messages, Self.settings("anthropic", locked: true), nil) == nil)
        for url in ["http://127.0.0.1:11434", "http://192.168.7.2:1234/v1", "http://mac.local:1234", "http://ollama:11434", "http://box.lan/v1", "http://host.docker.internal:11434", "http://[::1]:11434"] {
            #expect(try Sharing.made(.messages, Self.settings("ollama", ["url": .string(url)]), nil) == nil, "\(url)")
            #expect(try Sharing.made(.thinker, Self.settings("compatible", ["url": .string(url)]), nil) == nil, "\(url)")
        }
    }
    @Test func aModelSomewhereElseIsNamedByItsAddress() throws {
        #expect(try Sharing.made(.messages, Self.settings("compatible", ["url": "https://models.example.com/v1"]), nil)?.names == "models.example.com")
        #expect(try Sharing.made(.messages, Self.settings("ollama", ["url": "http://8.8.8.8:11434"]), nil)?.names == "8.8.8.8")
        // Ollama runs its cloud models on its own servers, whatever the address says.
        #expect(try Sharing.made(.messages, Self.settings("ollama", ["url": "http://127.0.0.1:11434", "model": "glm:cloud"]), nil)?.names == "Ollama")
        // An answer that says nothing about the model must not pass as one that shares nothing.
        #expect(try Sharing.made(.messages, JSONDecoder().decode(Settings.self, from: Data("{}".utf8)), nil)?.names == "an AI service")
    }
    @Test func everybodyWhoGetsSomethingIsInTheQuestion() throws {
        // A film goes to OpenAI even when another service writes the answers.
        let chat = try #require(Sharing.made(.messages, Self.settings("anthropic", keys: ["openai"]), nil))
        #expect(chat.names == "Anthropic and OpenAI" && chat.points.contains("To OpenAI: short films an agent takes with the duck's camera"))
        let call = try #require(Sharing.made(.voice, Self.settings("anthropic", keys: ["openai"]), Self.voice("nova")))
        #expect(call.title == "Send your voice to Amazon Web Services?" && call.services.map(\.name) == ["Amazon Web Services", "Anthropic", "OpenAI"])
        // One service for all of it is named once.
        let same = try #require(Sharing.made(.voice, Self.settings("openai", keys: ["openai"]), Self.voice("openai")))
        #expect(same.services.count == 1 && same.looks == nil && same.films == nil)
        // The model at home writes, but films still go out.
        let films = try #require(Sharing.made(.messages, Self.settings("ollama", ["url": "http://127.0.0.1:11434"], keys: ["openai"]), nil))
        #expect(films.service == nil && films.title == "Send films from the duck's camera to OpenAI?" && films.points.count == 1)
        #expect(try Sharing.made(.voice, Self.settings("anthropic"), Self.voice("openai", ready: false)) == nil)
        #expect(try Sharing.made(.live, Self.settings("openai"), nil)?.names == "OpenAI")
    }

    @Test func anAnswerCountsForItsDashboardKindAndServices() throws {
        let book = Self.store(), other = Dashboard(url: URL(string: "https://friend.example.com")!, token: "u", id: "p2")
        let chat = try #require(Sharing.made(.messages, Self.settings("anthropic"), nil)), eye = try #require(Sharing.made(.thinker, Self.settings("anthropic"), nil))
        #expect(!book.allows(chat, at: Self.home))
        book.allow(chat, at: Self.home)
        #expect(book.allows(chat, at: Self.home) && !book.allows(eye, at: Self.home) && !book.allows(chat, at: other))
        // Somebody new gets something: that is a new question. The old answer stays good.
        let more = try #require(Sharing.made(.messages, Self.settings("anthropic", keys: ["openai"]), nil))
        #expect(!book.allows(more, at: Self.home))
        book.allow(more, at: Self.home)
        #expect(book.allows(more, at: Self.home) && book.allows(chat, at: Self.home))
        book.revoke(.messages, at: Self.home)
        #expect(!book.allows(chat, at: Self.home))
        // One dashboard at a time, like the key.
        book.allow(chat, at: Self.home); book.allow(chat, at: other)
        #expect(!book.allows(chat, at: Self.home) && book.allows(chat, at: other))
        book.forget()
        #expect(book.grants(at: other).isEmpty)
    }
    @Test func aQuestionFromSiriWaitsAWhile() throws {
        let book = Self.store(), chat = try #require(Sharing.made(.messages, Self.settings("gemini"), nil))
        book.want(.messages, now: .now - 30)
        #expect(book.wanted() == .messages && book.wanted(within: 10) == nil)
        book.allow(chat, at: Self.home)
        #expect(book.wanted() == nil)
        book.want(.voice, now: .now - 3600)
        #expect(book.wanted() == nil)
    }
    @Test func theDemoNeverAsks() async throws {
        let api = API(.demo, consent: Self.store())
        // It shows a model of OpenAI, as a part of the simulation.
        for kind in SharedKind.allCases { #expect(try await api.sharing(kind) == nil); try await api.permit(kind) }
    }
    @Test func nothingStandsInFrontOfAStop() {
        for text in ["Stop", "stop!", "Please stop now.", "STOP everything", "Halt", "freeze, all ducks"] { #expect(StopWords.isAll(text), "\(text)") }
        for text in ["", "please", "Stop and tell me what you see", "Don't stop", "Stop Sky", "stopwatch"] { #expect(!StopWords.isAll(text), "\(text)") }
        #expect(StopWords.isAll("Sky, stop", names: ["Sky", "Puddle Two"]) && StopWords.isAll("stop Puddle Two and Sky", names: ["Sky", "Puddle Two"]))
        #expect(!StopWords.isAll("Sky, look left", names: ["Sky"]) && !StopWords.isAll("Stop Waddles", names: ["Sky"]))
    }
    @Test func theWatchFollowsThePhone() throws {
        let phone = Self.store(), chat = try #require(Sharing.made(.messages, Self.settings("openai"), nil))
        phone.allow(chat, at: Self.home)
        let news = try #require(WristWire.open(WristPairing.self, WristWire.pack(WristPairing(dashboard: Self.home, grants: phone.grants(at: Self.home)))))
        let watch = Self.store()
        watch.set(news.grants ?? [:], at: news.dashboard)
        #expect(watch.allows(chat, at: Self.home))
        // Taken back on the phone, or no dashboard any more.
        watch.set([:], at: Self.home)
        #expect(!watch.allows(chat, at: Self.home))
        // A phone with an older Quack says nothing about it.
        #expect(try JSONDecoder().decode(WristPairing.self, from: Data(#"{"date":0}"#.utf8)).grants == nil)
    }
    @Test func aMessageCanBeTakenBack() {
        var talk = Conversation()
        talk.send("Hello", picture: true)
        let old = talk.takeBack()
        #expect(old?.text == "Hello" && old?.picture == true && talk.entries().isEmpty && !talk.isAnswering && talk.takeBack() == nil)
        talk.send("Hello"); talk.hear(.text("Hi"))
        #expect(talk.takeBack() == nil)
    }
}
