import Foundation
import Testing
@testable import QuackKit

/// A person with the app open: the live link of a demo of their own, and what it says now.
@MainActor final class DemoPerson {
    let api: API, link: any Socket
    private(set) var peer = "", ducks = JSON.null, reader: Task<Void, Never>?
    init(_ scenes: [String] = [], selected: [String] = []) async throws {
        api = API(.demo, transport: DemoTransport(scenes: scenes)); link = api.socket("/ws")
        reader = Task { [weak self, link] in
            while let frame = try? await link.receive() {
                guard case .text(let text) = frame, let packet = JSON(parsing: Data(text.utf8)), packet["type"] == "state" else { continue }
                self?.peer = packet["peer"].string ?? ""; self?.ducks = packet["ducks"]
            }
        }
        try await until("the first state") { !self.peer.isEmpty }
        if !selected.isEmpty { try await link.send(.text(JSON.object(["select": .array(selected.map(JSON.string))]).compact)) }
    }
    deinit { reader?.cancel(); link.close() }
    /// Waits for a state instead of a time: a busy Mac may take longer.
    func until(_ what: String, seconds: Double = 40, _ done: () async throws -> Bool) async throws {
        let end = ContinuousClock.now + .seconds(seconds)
        while ContinuousClock.now < end { if try await done() { return }; try await Task.sleep(for: .milliseconds(50)) }
        Issue.record("Waited in vain for \(what)")
    }
}

@MainActor @Suite(.serialized) struct DemoAgentsTests {
    @Test func aThoughtMovesTheDuck() async throws {
        let me = try await DemoPerson(), before = try await me.api.agents().thinkers["plum"]?.thoughts.first?.id
        try await me.api.thinkNow("plum")
        try await me.until("a thought") { try await me.api.agents().thinkers["plum"]?.thoughts.first?.id != before }
        let info = try await me.api.agents(), plum = try #require(info.thinkers["plum"]), thought = try #require(plum.thoughts.first)
        #expect(plum.last == thought.text && !thought.text.isEmpty)
        #expect(thought.parts.contains { if case .tool(let t) = $0 { t.name == "perform" && t.ok == true } else { false } }, "\(thought.parts)")
        // It keeps to its own pace again.
        #expect(plum.next > Date().timeIntervalSince1970 + 200)
        let runs: Runs = try await me.api.get("/api/runs")
        #expect(runs.runs.first { $0.source == "thinker" }?.reply == thought.text)
    }
    /// The real duck thinks about what its camera sees, and stays where it is while nobody has its controls on.
    @Test func theRealDuckLooks() async throws {
        let me = try await DemoPerson()
        var wish = try #require(try await me.api.agents().thinkers["biscuit"]?.settings)
        wish.on = true
        let old = try await me.api.set(thinker: wish, for: "biscuit").thinkers["biscuit"]?.thoughts.first?.id
        try await me.until("a thought") { try await me.api.agents().thinkers["biscuit"]?.thoughts.first?.id != old }
        let parts = try #require(try await me.api.agents().thinkers["biscuit"]?.thoughts.first?.parts)
        guard case .tool(let camera)? = parts.first else { Issue.record("\(parts)"); return }
        #expect(camera.name == "camera" && camera.images.count == 1)
        #expect(try await me.api.data("/api/chat/images/\(camera.images[0].key)").starts(with: [0xFF, 0xD8]))
    }

    // MARK: Calls

    @Test func aCallPlaysItsExample() async throws {
        let me = try await DemoPerson(selected: ["puddle"])
        let call = VoiceCall { .call(peer: me.peer, socket: me.api.socket("/ws/voice")) }
        let job = Task { await call.run() }
        try await me.until("the call") { call.state == .on }
        #expect(try await me.api.agents().voice.active)
        func said(_ person: Bool) -> [String] { call.captions.lines.compactMap { if case .said(person, let text, true) = $0.content { text } else { nil } } }
        try await me.until("the greeting", seconds: 60) { !said(false).isEmpty }
        #expect(said(false)[0].contains("demo call"))
        #expect(call.line.speaker.unplayed > 1, "There is sound")
        try await me.until("an answer", seconds: 60) { said(false).count > 1 }
        #expect(said(true).first == "What do you see?" && said(false)[1].contains("I see"), "\(call.captions.lines)")
        #expect(call.captions.lines.contains { if case .tool(let t) = $0.content { t.name == "camera" && t.ok == true } else { false } })
        // A second call has to wait for this one.
        let other = VoiceCall { .call(peer: me.peer, socket: me.api.socket("/ws/voice")) }
        await other.run()
        #expect(other.state == .ended("Voice is already in use in another tab."))
        call.end(); await job.value
        try await me.until("the end") { try await !me.api.agents().voice.active }
        let rows = try await me.api.history()
        #expect(rows.contains { $0.channel == "voice" && $0.text == "What do you see?" })
    }
    @Test func aCallThroughTheDuck() async throws {
        let me = try await DemoPerson(["fresh"])
        #expect(try await me.api.startDuckCall("biscuit", peer: me.peer).voice.devices.first { $0.slug == "biscuit" }?.active == true)
        try await me.until("the greeting", seconds: 60) { try await me.api.history().contains { $0.duck == "Biscuit" && $0.text.contains("demo call") } }
        #expect(try await me.api.stopDuckCall("biscuit").voice.devices.first { $0.slug == "biscuit" }?.active == false)
    }

    // MARK: Live sessions

    @Test func aLiveSessionAnswersPictures() async throws {
        let me = try await DemoPerson(selected: ["puddle"])
        let jpeg = Data([0xFF, 0xD8]) + Data(count: 900) + Data([0xFF, 0xD9])
        let live = LiveSessionLink { _ in jpeg }
        live.openMicrophone = {}
        let epoch = try #require(me.ducks["puddle"]["control"]["epoch"].int)
        let job = Task { await live.run(LiveSessionStart(peer: me.peer, duck: "puddle", epoch: epoch, seconds: 4), over: me.api.socket("/ws/thinker")) }
        let sound = Task { while !Task.isCancelled { live.hear(Array(repeating: 0.01, count: 1600), rate: 16000); try? await Task.sleep(for: .milliseconds(100)) } }
        defer { sound.cancel() }
        try await me.until("two reactions", seconds: 60) { live.reactions.count > 1 || live.isOver }
        #expect(live.reactions.map(\.turn) == [1, 2], "\(live.state)")
        #expect(live.reactions.allSatisfy { !$0.message.isEmpty && $0.frames == 16 })
        #expect(try await me.api.agents().thinkers["puddle"]?.live == "puddle")
        // Stop ends it, as it ends everything.
        try await me.link.send(.text(JSON.object(["action": "stop", "id": "1", "to": ["puddle": [.number(Double(epoch)), 0]]]).compact))
        await job.value
        #expect(live.state == .ended("Controls changed or expired. Start again when ready."))
        try await me.until("the end") { try await me.api.agents().thinkers["puddle"]?.live == "" }
    }
    @Test func aLiveSessionHasItsConditions() async throws {
        let me = try await DemoPerson(selected: ["biscuit"])
        for (start, why) in [(["peer": "nobody", "duck": "puddle", "epoch": 0, "seconds": 4] as JSON, "Dashboard reconnected. Start live interaction again."),
                             (["peer": .string(me.peer), "duck": "puddle", "epoch": 0, "seconds": 5], "Check the selected duck and timing."),
                             (["peer": .string(me.peer), "duck": "biscuit", "epoch": 0, "seconds": 4], "Controls changed or expired. Start again when ready.")] {
            let socket = me.api.socket("/ws/thinker")
            try await socket.send(.text(start.compact))
            guard case .text(let text) = try await socket.receive() else { Issue.record("no words"); continue }
            #expect(LiveSessionEvent(text) == .end(why))
        }
    }
}
