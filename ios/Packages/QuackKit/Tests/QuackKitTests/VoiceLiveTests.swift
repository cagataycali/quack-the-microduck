import Foundation
import Testing
@testable import QuackKit

/// Whole calls and live sessions against a real dashboard whose speech model is pretend: scripts/fake_voice.sh <port>, then
/// QUACK_VOICE_URL=http://127.0.0.1:<port> QUACK_VOICE_KEY=<its key file> scripts/kit.sh VoiceLive
private let place = ProcessInfo.processInfo.environment
private let key = place["QUACK_VOICE_KEY"].flatMap { try? String(contentsOfFile: $0, encoding: .utf8) }

@MainActor @Suite(.serialized, .enabled(if: place["QUACK_VOICE_URL"] != nil && key != nil))
struct VoiceLiveTests {
    func connected(_ body: (Flock, String) async throws -> Void) async throws {
        let flock = Flock(SharingTests.open(Dashboard(url: URL(string: place["QUACK_VOICE_URL"]!)!, token: key!)))
        flock.start(); defer { flock.stop() }
        for _ in 0..<200 where flock.connection != .open || flock.about.isEmpty { try await Task.sleep(for: .milliseconds(50)) }
        #expect(flock.connection == .open)
        flock.show(flock.about[0].id)
        try await body(flock, flock.about[0].id)
    }
    func within(_ seconds: Double, _ what: Comment, _ test: () -> Bool) async throws {
        let limit = ContinuousClock.now + .seconds(seconds)
        while .now < limit { if test() { return }; try await Task.sleep(for: .milliseconds(20)) }
        Issue.record(what)
    }
    /// A person who hums, and a speaker that plays in real time.
    func room(_ line: VoiceLine, volume: @escaping @Sendable () -> Float) -> Task<Void, Never> {
        Task.detached {
            var n = 0, next = ContinuousClock.now
            while !Task.isCancelled {
                line.hear(hum(960, rate: 48000, volume: volume(), offset: n), rate: 48000); _ = speakerPlays(line.speaker, 960)
                n += 960; next += .milliseconds(20)
                try? await Task.sleep(until: next)
            }
        }
    }

    @Test func aCallWithToolsInterruptionAndANewLink() async throws {
        try await connected { flock, id in
            let line = VoiceLine(), loud = Volume()
            line.cancelsEcho = true
            let call = VoiceCall(line: line, alive: { flock.connection == .open && flock.peer == $0 }) {
                flock.peer.isEmpty ? .wait : .call(peer: flock.peer, socket: flock.api.socket("/ws/voice"))
            }
            var flushes = 0
            call.onEvent = { if $0 == .flush { flushes += 1 } }
            let person = room(line) { loud.value }, job = Task { await call.run() }
            defer { person.cancel() }
            loud.value = 0.1
            try await within(30, "connected") { call.state == .on }
            try await within(30, "first answer") { call.captions.last.contains("hoping you would call") && line.speaker.unplayed > 1 }
            // Talking over the duck stops it here at once, and the dashboard agrees.
            loud.value = 0.005; try await Task.sleep(for: .milliseconds(700)); loud.value = 0.4
            try await within(30, "interrupted") { line.speaker.unplayed == 0 }
            try await within(30, "the dashboard's flush") { flushes > 0 }
            loud.value = 0.1
            // Nobody enabled the real duck's controls, so it says why it did not chirp.
            let real = flock.duck(id)?.isReal == true
            try await within(30, "a tool") { call.captions.lines.contains { if case .tool(let t) = $0.content { return real ? t.ok == false && t.text.contains("controls") : t.ok == true }; return false } }
            // The dashboard hangs up when this phone's link is renewed. The call goes on by itself.
            let before = flock.peer, said = call.captions.lines.count
            flock.stop(); flock.start()
            try await within(30, "reconnecting") { call.state == .reconnecting }
            try await within(30, "on again") { call.state == .on && flock.peer != before }
            try await within(30, "still talking") { call.captions.lines.count > said + 1 }
            call.end(); await job.value
            #expect(call.state == .ended(""))
            try await Task.sleep(for: .milliseconds(600))
            #expect(try await flock.api.agents().voice.active == false, "Nothing is left running")
        }
    }
    @Test func aSecondCallIsRefusedInWords() async throws {
        try await connected { flock, _ in
            @MainActor func call() -> VoiceCall { VoiceCall(line: VoiceLine()) { .call(peer: flock.peer, socket: flock.api.socket("/ws/voice")) } }
            let first = call(), second = call()
            let job = Task { await first.run() }
            try await within(30, "on") { first.state == .on }
            await second.run()
            #expect(second.state == .ended("Voice is already in use in another tab."))
            first.end(); await job.value
        }
    }
    @Test(.enabled(if: place["QUACK_VOICE_ROBOT"] == nil)) func aLiveSessionWithTheSimulatedDuck() async throws {
        try await connected { flock, id in
            let duck = try #require(flock.duck(id)), picture = try fixture("live-frame.jpg")
            let link = LiveSessionLink { $0 >= picture.count ? picture : nil }
            let start = LiveSessionStart(peer: flock.peer, duck: id, epoch: duck.live.control.epoch, seconds: 4)
            let person = Task.detached {
                var n = 0, next = ContinuousClock.now
                while !Task.isCancelled { link.hear(hum(960, rate: 48000, volume: 0.1, offset: n), rate: 48000); n += 960; next += .milliseconds(20); try? await Task.sleep(until: next) }
            }
            defer { person.cancel() }
            let job = Task { await link.run(start, over: flock.api.socket("/ws/thinker")) }
            try await within(30, "two turns, \(link.state)") { link.reactions.count >= 2 || link.isOver }
            #expect(link.state == .on && link.reaction?.frames == 16 && !(link.reaction?.message ?? "").isEmpty)
            let busy = LiveSessionNeed.missing(try await flock.api.agents(), duck: duck, settings: try await flock.api.settings(), whyNot: nil, microphone: .granted, camera: .granted)
            #expect(busy.map(\.id).contains("live"))
            _ = await flock.halt([id])
            await job.value
            guard case .ended(let why) = link.state else { Issue.record("still on"); return }
            #expect(why.contains("Controls"), "\(why)")
        }
    }
    @Test(.enabled(if: place["QUACK_VOICE_ROBOT"] != nil)) func aRealDuckWatchesAndListensByItself() async throws {
        try await connected { flock, id in
            _ = try await flock.enable(ids: [id])
            try await within(30, "controls") { flock.duck(id)?.live.control.armed == true && flock.duck(id)?.live.camera == true }
            let duck = try #require(flock.duck(id))
            let link = LiveSessionLink()
            var opened = false
            link.openMicrophone = { opened = true }
            let start = LiveSessionStart(peer: flock.peer, duck: id, epoch: duck.live.control.epoch, seconds: 4)
            let job = Task { await link.run(start, over: flock.api.socket("/ws/thinker")) }
            try await within(40, "a turn, \(link.state)") { !link.reactions.isEmpty || link.isOver }
            #expect(link.duckListens == true && link.reaction?.frames == 16 && link.reaction?.message.isEmpty == false, "\(link.state)")
            #expect(!opened, "This phone's microphone stays off while the duck listens")
            // The pretend duck calls a gesture its walking policy, and the dashboard then switches a real duck's controls off. So
            // only the first turn is certain here.
            if case .ended(let why) = link.state { #expect(why.contains("Controls")) }
            link.end(); await job.value
            _ = await flock.halt([id])
        }
    }
    @Test(.enabled(if: place["QUACK_VOICE_ROBOT"] != nil)) func aCallThroughTheDuck() async throws {
        try await connected { flock, id in
            try await within(30, "bridge") { flock.connection == .open }
            let call = VoiceDuckCall(id, on: flock), job = Task { await call.run(every: 0.3) }
            try await within(30, "on") { call.state == .on }
            try await within(30, "words from the shared conversation") { call.captions.lines.count >= 2 }
            call.end(); await job.value
            try await Task.sleep(for: .milliseconds(600))
            #expect(try await flock.api.agents().voice.devices.first?.active == false)
        }
    }
}
private final class Volume: @unchecked Sendable {
    private let lock = NSLock()
    private var now: Float = 0
    var value: Float { get { lock.withLock { now } } set { lock.withLock { now = newValue } } }
}

/// Against the dashboard that scripts/kit.sh starts for every run. It has no voice, so it says no to both sockets, in its own words.
@MainActor @Suite(.serialized, .enabled(if: place["QUACK_TEST_URL"] != nil))
struct VoicePreviewTests {
    @Test func bothSocketsAnswerInWords() async throws {
        let flock = Flock(SharingTests.open(Dashboard(url: URL(string: place["QUACK_TEST_URL"]!)!, token: "")))
        flock.start(); defer { flock.stop() }
        for _ in 0..<200 where flock.connection != .open || flock.about.isEmpty { try await Task.sleep(for: .milliseconds(50)) }
        let id = try #require(flock.about.first?.id)
        let call = VoiceCall { .call(peer: flock.peer, socket: flock.api.socket("/ws/voice")) }
        await call.run()
        #expect(call.state == .ended("The local preview has no voice."))
        let link = LiveSessionLink()
        await link.run(LiveSessionStart(peer: flock.peer, duck: id, epoch: 0, seconds: 4), over: flock.api.socket("/ws/thinker"))
        #expect(link.state == .ended("The local preview runs only the chat agent"))
        // A start the dashboard cannot read is refused in words too, not by a silent close.
        let wrong = LiveSessionLink()
        await wrong.run(LiveSessionStart(peer: flock.peer, duck: id, epoch: 0, seconds: 5), over: flock.api.socket("/ws/thinker"))
        #expect(wrong.state == .ended("Check the selected duck and timing."))
        let info = try await flock.api.agents(), settings = try await flock.api.settings(), duck = try #require(flock.duck(id))
        #expect(LiveSessionNeed.missing(info, duck: duck, settings: settings, whyNot: flock.whyNot, microphone: .granted, camera: .granted).map(\.id) == ["locked"])
        let there = VoiceDuckCall(id, on: flock)
        await there.run(every: 0.1)
        #expect(there.state == .ended("Duck audio requires a physical duck and HTTPS."))
    }
}
