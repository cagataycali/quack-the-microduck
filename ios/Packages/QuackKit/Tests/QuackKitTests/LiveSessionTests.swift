import Foundation
import Testing
@testable import QuackKit

@MainActor @Suite struct LiveSessionTests {
    let hello = LiveSessionStart(peer: "me", duck: "duck", epoch: 3, seconds: 4)
    func ready(_ socket: VoiceFakeSocket, microphone: String = "browser") {
        socket.say(["type": "ready", "fps": 4, "rate": 16000, "seconds": 4, "chunk_bytes": 32768, "jpeg_bytes": 262_144, "microphone": .string(microphone)])
    }
    /// The packets as the dashboard would put them together again.
    func packets(_ messages: [Data]) -> [Data] {
        var all: [Data] = [], open = Data()
        for message in messages {
            open += message
            guard open.count >= 4 else { continue }
            let size = open.prefix(4).reduce(0) { $0 << 8 | Int($1) }
            if open.count == size + 4 { all.append(Data(open.dropFirst(4))); open = Data() }
            #expect(open.count <= size + 4, "Packets must not run into each other")
        }
        #expect(open.isEmpty)
        return all
    }

    @Test func words() {
        #expect(LiveSessionEvent(#"{"type":"ready","fps":4,"rate":16000,"seconds":4,"chunk_bytes":32768,"jpeg_bytes":262144,"microphone":"duck"}"#)
            == .ready(.init(fps: 4, rate: 16000, chunk: 32768, picture: 262_144, duckListens: true)))
        #expect(LiveSessionEvent(#"{"type":"ready","fps":0,"rate":16000}"#) == nil)
        #expect(LiveSessionEvent(#"{"type":"reaction","expression":"curious","message":"Hi","frames":16,"turn":2,"tier":"Fast","analyzing":true}"#)
            == .reaction(.init(turn: 2, expression: "curious", message: "Hi", frames: 16, tier: "Fast", analyzing: true)))
        #expect(LiveSessionEvent(#"{"type":"retry","seconds":30}"#) == .retry(seconds: 30) && LiveSessionEvent(#"{"type":"stale"}"#) == .stale)
        #expect(LiveSessionStart.paces.map(LiveSessionStart.turns) == [15, 10, 4, 2, 1])
    }
    @Test func packing() {
        var packer = LiveSessionPacker(.init(fps: 4, rate: 16000, chunk: 32768, picture: 262_144, duckListens: false))
        let full = (0..<50).flatMap { packer.add(hum(960, rate: 48000, offset: $0 * 960), rate: 48000) }
        #expect(full.count == 3 && full.allSatisfy { $0.count == 8000 }, "The fourth quarter is still a few samples short")
        let messages = LiveSessionPacker.messages(sound: full[0], picture: Data(repeating: 7, count: 100_000), chunk: 32768)
        #expect(messages.map(\.count) == [32768, 32768, 32768, 9700] && messages[0].prefix(4) == Data([0, 1, 0xA5, 0xE0]))
        #expect(packets(messages) == [full[0] + Data(repeating: 7, count: 100_000)])
    }
    @Test func aSimulatedDuckSeesThroughThePhone() async throws {
        let socket = VoiceFakeSocket(), picture = Data([0xFF, 0xD8]) + Data(repeating: 5, count: 50_000) + Data([0xFF, 0xD9])
        let link = LiveSessionLink { limit in limit == 262_144 ? picture : nil }
        var opened = 0
        link.openMicrophone = { opened += 1 }
        let job = Task { await link.run(hello, over: socket) }
        ready(socket)
        try await voiceUntil("on") { link.state == .on }
        #expect(opened == 1 && link.duckListens == false)
        let start = try JSONDecoder().decode(LiveSessionStart.self, from: Data(socket.texts[0].utf8))
        #expect(start == hello && !socket.texts[0].contains("3.0"))
        for i in 0..<30 { link.hear(hum(4800, rate: 48000, offset: i * 4800), rate: 48000); try await Task.sleep(for: .milliseconds(4)) }
        #expect(link.level > 0.3)
        try await voiceUntil("packets") { socket.sound.count >= 10 }
        socket.say(["type": "thinking", "turn": 1])
        try await voiceUntil { link.doing == .thinking && link.turn == 1 }
        socket.say(["type": "confirm", "id": "abc"])
        try await voiceUntil("confirmed") { socket.texts.last == "abc" }
        socket.say(["type": "reaction", "turn": 1, "expression": "curious", "message": "Hello", "frames": 16])
        try await voiceUntil { link.reaction?.message == "Hello" && link.doing == .watching }
        socket.say(["type": "stale"]); try await voiceUntil { link.doing == .late }
        socket.say(["type": "retry", "seconds": 30])
        try await voiceUntil { if case .waiting(let until) = link.doing { return abs(until.timeIntervalSinceNow - 30) < 2 }; return false }
        socket.say(["type": "end", "text": "Controls changed or expired."])
        await job.value
        #expect(link.state == .ended("Controls changed or expired.") && socket.isClosed)
        let all = packets(socket.sound)
        #expect(all.count >= 5 && all.allSatisfy { $0.count == 8000 + picture.count && $0.suffix(2) == Data([0xFF, 0xD9]) })
    }
    @Test func nobodyThereMeansNoGesture() async throws {
        let socket = VoiceFakeSocket(), link = LiveSessionLink()
        link.isPresent = { false }
        let job = Task { await link.run(hello, over: socket) }
        ready(socket); socket.say(["type": "confirm", "id": "abc"]); socket.say(["type": "thinking", "turn": 9])
        try await voiceUntil { link.turn == 9 }
        #expect(socket.texts.count == 1)
        link.end(); await job.value
        #expect(link.state == .ended("") && socket.isClosed)
    }
    @Test func aDuckWithItsOwnMicrophoneNeedsOnlyThePace() async throws {
        let socket = VoiceFakeSocket(), link = LiveSessionLink()
        link.openMicrophone = { Issue.record("The phone's microphone must stay off") }
        let job = Task { await link.run(hello, over: socket) }
        ready(socket, microphone: "duck")
        try await voiceUntil("silence") { socket.sound.count >= 3 }
        #expect(link.duckListens == true && packets(socket.sound).allSatisfy { $0 == Data(count: 8000) })
        link.end("Bye"); await job.value
        let count = socket.sound.count
        try await Task.sleep(for: .milliseconds(300))
        #expect(socket.sound.count == count)
    }
    @Test func everyWayItEndsHasWords() async throws {
        struct Denied: LocalizedError { var errorDescription: String? { "No microphone" } }
        for (code, words) in [(4401, "no longer paired"), (1009, "too large"), (1006, "broke off")] {
            let socket = VoiceFakeSocket(), link = LiveSessionLink()
            let job = Task { await link.run(hello, over: socket) }
            ready(socket); try await voiceUntil { link.state == .on }
            socket.hangUp(code); await job.value
            guard case .ended(let text) = link.state else { Issue.record("still on"); return }
            #expect(text.contains(words))
        }
        let socket = VoiceFakeSocket(), link = LiveSessionLink()
        link.openMicrophone = { throw Denied() }
        let job = Task { await link.run(hello, over: socket) }
        ready(socket); await job.value
        #expect(link.state == .ended("No microphone") && socket.isClosed)
    }
    @Test func whatIsMissing() throws {
        var info: AgentsInfo = try read("agents.json"), settings: Settings = try read("config.json")
        guard case .flock(let about)? = Packet.parse(try fixture("flock.json")), case .state(let state)? = Packet.parse(try fixture("state.json")) else { Issue.record("no flock"); return }
        var duck = Duck(about: about[0], live: state.ducks["duck"]!)
        func missing(_ mic: LiveSessionNeed.Permission = .granted, _ camera: LiveSessionNeed.Permission = .askable) -> [String] {
            LiveSessionNeed.missing(info, duck: duck, settings: settings, whyNot: "Enable the controls first.", microphone: mic, camera: camera).map(\.id)
        }
        #expect(LiveSessionNeed.missing(nil, duck: duck, settings: settings, whyNot: nil, microphone: .granted, camera: .granted).map(\.id) == ["loading"])
        #expect(missing() == ["locked"])
        info.locked = false
        duck.live.control.armed = false
        #expect(missing() == ["model", "gestures", "controls"])
        info.thinkers["duck"]!.video = true; info.thinkers["duck"]!.gestures = true
        duck.live.control = { var c = Control(); c.armed = true; return c }()
        settings.agent!.provider = "openai"
        #expect(missing() == ["key"])
        let openai = settings.agent!.options.firstIndex { $0.id == "openai" }!
        settings.agent!.options[openai].hasKey = true
        #expect(missing() == [] && missing(.denied, .missing) == ["microphone", "camera"])
        info.thinkers["duck"]!.live = "duck"
        #expect(missing() == ["live"])
        info.thinkers["duck"]!.live = ""
        duck.live.games = [.follow]
        #expect(missing() == ["controls"])
        duck.live.games = []; duck.about.mode = .robot; duck.live.camera = false; settings.agentCamera = false
        #expect(missing(.granted, .denied) == ["allowed", "picture"])
    }
}
