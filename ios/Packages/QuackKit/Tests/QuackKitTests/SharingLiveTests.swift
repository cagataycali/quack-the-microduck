#if os(macOS)
import Foundation
import Testing
@testable import QuackKit

/// The question before anything goes to an AI service, against the real server. The model is at an address that does not
/// exist (`.invalid`), so nothing here reaches a provider, also when the test says yes.
@MainActor @Suite(.serialized, .enabled(if: ProvidersDashboard.isThere))
struct SharingLiveTests {
    @Test func nothingLeavesBeforeAYes() async throws {
        let place = try await ProvidersDashboard(); defer { place.stop() }
        let phone = try await place.pair("Test phone"), consent = SharingTests.store()
        let api = API(phone, consent: consent)

        // A new dashboard has only its built-in commands: no question, and the answer comes.
        for kind in [SharedKind.messages, .voice, .thinker] { #expect(try await api.sharing(kind) == nil) }
        #expect(try await words(api, "status").isEmpty == false)

        // The owner chooses a model at home: still no question.
        try await choose(api, "http://127.0.0.1:9/v1")
        #expect(try await api.unasked(.messages) == nil)
        // And one somewhere else.
        try await choose(api, "https://models.invalid/v1")
        let sharing = try #require(try await api.unasked(.messages))
        #expect(sharing.names == "models.invalid")

        // Every way in says no before the dashboard hears a word.
        let before = try await api.history().count
        await #expect(throws: QuackError.askFirst(sharing)) { try await words(api, "Hello duck") }
        await #expect(throws: QuackError.askFirst(sharing)) { try await api.remember("I live in the kitchen") }
        let thinks = try #require(try await api.unasked(.thinker))
        await #expect(throws: QuackError.askFirst(thinks)) { try await api.thinkNow("duck") }
        var wish = try #require(try await api.agents().thinkers["duck"]?.settings)
        wish.on = true; wish.minutes = 240
        await #expect(throws: QuackError.askFirst(thinks)) { try await api.set(thinker: wish, for: "duck") }
        let now = try await api.agents()
        #expect(try await api.history().count == before && now.notes.isEmpty && now.thinkers["duck"]?.on == false)
        // What sends nothing needs no answer.
        wish.on = false; wish.gestures = false
        #expect(try await api.set(thinker: wish, for: "duck").thinkers["duck"]?.on == false)
        _ = try await api.stop()

        // A yes to messages is no yes to the Thinker.
        consent.allow(sharing, at: phone)
        #expect(try await api.remember("I live in the kitchen").notes.count == 1)
        await #expect(throws: QuackError.askFirst(thinks)) { try await api.thinkNow("duck") }
        // Now the message reaches the dashboard, which cannot reach that model.
        do { _ = try await words(api, "Hello duck") } catch QuackError.askFirst { Issue.record("Asked again after a yes") } catch {}
        #expect(try await api.history().contains { $0.text == "Hello duck" })

        // The owner changes to another service: a new question. Back to the first: none.
        try await choose(api, "https://other.invalid/v1")
        #expect(try await api.unasked(.messages)?.names == "other.invalid")
        try await choose(api, "https://models.invalid/v1")
        #expect(try await api.unasked(.messages) == nil)
        consent.revoke(.messages, at: phone)
        await #expect(throws: QuackError.askFirst(sharing)) { try await words(api, "Hello again") }
    }
    /// The dashboard's own words for a stop must cover every one that skips the question here.
    @Test func aStopIsObeyedWithoutAQuestion() async throws {
        let place = try await ProvidersDashboard(); defer { place.stop() }
        let api = API(try await place.pair("Test phone"), consent: SharingTests.store())
        try await choose(api, "https://models.invalid/v1")
        for text in ["Stop", "Please stop now.", "stop Sky", "Sky, halt!", "Freeze, all ducks", "stop that and stop walking, everyone", "Stop the flock", "stop both robots"] {
            #expect(try await words(api, text).isEmpty == false, "\(text)")
        }
        #expect(api.consent.wanted() == nil)
        let sharing = try #require(try await api.unasked(message: "Stop and tell me what you see"))
        await #expect(throws: QuackError.askFirst(sharing)) { try await words(api, "Stop and tell me what you see") }
    }
    /// Whoever opens these sockets without asking gets nothing through.
    @Test func theSocketsStayShutUntilAYes() async throws {
        let place = try await ProvidersDashboard(); defer { place.stop() }
        let phone = try await place.pair("Test phone"), api = API(phone, consent: SharingTests.store()), flock = Flock(api)
        _ = try await api.set(voice: "gemini", apiKey: "not-a-real-key")
        flock.start(); defer { flock.stop() }
        for _ in 0..<400 where flock.connection != .open { try await Task.sleep(for: .milliseconds(50)) }
        let sharing = try #require(try await api.unasked(.voice)), live = try #require(try await api.unasked(.live))
        await #expect(throws: QuackError.askFirst(sharing)) { try await api.socket("/ws/voice").send(.text(flock.peer)) }
        let call = VoiceCall { .call(peer: flock.peer, socket: api.socket("/ws/voice")) }
        await call.run()
        #expect(call.state == .ended(sharing.refusal()))
        let link = LiveSessionLink()
        await link.run(LiveSessionStart(peer: flock.peer, duck: "duck", epoch: 0, seconds: 4), over: api.socket("/ws/thinker"))
        #expect(link.state == .ended(live.refusal()))
        #expect(try await api.agents().voice.active == false)
        // After a yes the dashboard answers, here because this start is wrong.
        api.consent.allow(live, at: phone)
        let next = LiveSessionLink()
        await next.run(LiveSessionStart(peer: flock.peer, duck: "nobody", epoch: 0, seconds: 4), over: api.socket("/ws/thinker"))
        guard case .ended(let why) = next.state else { Issue.record("still on"); return }
        #expect(!why.isEmpty && why != live.refusal(), "\(why)")
    }
    /// The owner changes the service on another screen. The very next message must know.
    @Test func aChangeSomewhereElseCountsAtOnce() async throws {
        let place = try await ProvidersDashboard(); defer { place.stop() }
        let phone = try await place.pair("Test phone"), api = API(phone, consent: SharingTests.store())
        try await choose(api, "https://models.invalid/v1")
        api.consent.allow(try #require(try await api.unasked(.messages)), at: phone)
        #expect(try await api.unasked(.messages) == nil)
        try await choose(place.owner, "https://other.invalid/v1")
        #expect(try await api.unasked(.messages)?.names == "other.invalid")
    }
    @Test func aThinkerSomebodyElseStarted() async throws {
        let place = try await ProvidersDashboard(); defer { place.stop() }
        let api = API(try await place.pair("Test phone"), consent: SharingTests.store())
        try await choose(api, "https://models.invalid/v1")
        var wish = try #require(try await api.agents().thinkers["duck"]?.settings)
        wish.on = true; wish.minutes = 240; wish.gestures = true
        // The owner's own screen switches it on; it has no phone to ask on.
        let _: JSON = try await place.owner.call("PUT", "/api/agents/thinker/duck", wish)
        // Letting it do less, or nothing, needs no question.
        wish.gestures = false
        #expect(try await api.set(thinker: wish, for: "duck").thinkers["duck"]?.gestures == false)
        wish.on = false
        #expect(try await api.set(thinker: wish, for: "duck").thinkers["duck"]?.on == false)
        wish.on = true
        await #expect(throws: QuackError.self) { try await api.set(thinker: wish, for: "duck") }
    }
    @Test func aCallNamesTheVoiceService() async throws {
        let place = try await ProvidersDashboard(); defer { place.stop() }
        let api = API(try await place.pair("Test phone"), consent: SharingTests.store())
        // Only saved. Nobody calls.
        _ = try await api.set(voice: "gemini", apiKey: "not-a-real-key")
        let sharing = try #require(try await api.unasked(.voice))
        #expect(sharing.names == "Google" && sharing.looks == nil)
        await #expect(throws: QuackError.askFirst(sharing)) { try await api.startDuckCall("duck", peer: "p") }
        await #expect(throws: QuackError.askFirst(sharing)) { try await api.permit(.voice) }
        #expect(api.consent.wanted() == .voice)
    }

    private func choose(_ api: API, _ url: String) async throws {
        _ = try await api.save(Preferences(try await api.settings(), agent: ModelChoice(provider: "compatible", model: "tiny", apiKey: "not-a-real-key", url: url)))
    }
    private func words(_ api: API, _ text: String) async throws -> String {
        var said = ""
        for try await part in api.ask(text, peer: "") { if case .text(let more) = part { said += more } }
        return said
    }
}
#endif
