import Foundation
import Testing
@testable import QuackKit

/// The dashboard's side of a socket.
final class VoiceFakeSocket: Socket, @unchecked Sendable {
    private let lock = NSLock()
    private var out: [SocketFrame] = []
    private var stream: AsyncThrowingStream<SocketFrame, Error>.Iterator
    private let input: AsyncThrowingStream<SocketFrame, Error>.Continuation
    private var shut = false
    init() {
        let (stream, input) = AsyncThrowingStream.makeStream(of: SocketFrame.self)
        self.stream = stream.makeAsyncIterator(); self.input = input
    }
    func send(_ frame: SocketFrame) async throws {
        try lock.withLock { if shut { throw SocketClosed(code: 1006) }; out.append(frame) }
    }
    func receive() async throws -> SocketFrame {
        guard let frame = try await stream.next() else { throw SocketClosed(code: 1000) }
        return frame
    }
    func close() { hangUp(1000) }

    var isClosed: Bool { lock.withLock { shut } }
    var sent: [SocketFrame] { lock.withLock { out } }
    var texts: [String] { sent.compactMap { if case .text(let t) = $0 { return t }; return nil } }
    var sound: [Data] { sent.compactMap { if case .data(let d) = $0 { return d }; return nil } }
    func say(_ json: JSON) { input.yield(.text(json.line)) }
    func say(_ data: Data) { input.yield(.data(data)) }
    func hangUp(_ code: Int) { lock.withLock { shut = true }; input.finish(throwing: SocketClosed(code: code)) }
    func ready() { say(["type": "ready", "input": 24000, "output": 24000, "barge": true]) }
}
@MainActor func voiceUntil(_ what: Comment = "", _ test: () -> Bool) async throws {
    for _ in 0..<300 { if test() { return }; try await Task.sleep(for: .milliseconds(10)) }
    Issue.record(what)
}
extension VoiceCall.Patience {
    static var short: Self { var p = Self(); p.ready = 0.5; p.again = 0.6; p.pause = 0.02; p.link = 0.1; return p }
}

@MainActor @Suite struct VoiceTests {
    /// A call whose sockets the test holds.
    @MainActor final class Bench {
        var sockets: [VoiceFakeSocket] = [], peer = "me", up = true
        var call: VoiceCall!
        var job: Task<Void, Never>!
        init(_ patience: VoiceCall.Patience = .short, line: VoiceLine = VoiceLine()) {
            call = VoiceCall(line: line, patience: patience, alive: { [unowned self] in up && $0 == peer }) { [unowned self] in
                guard up else { return .wait }
                let socket = VoiceFakeSocket()
                sockets.append(socket)
                return .call(peer: peer, socket: socket)
            }
            job = Task { [call] in await call!.run() }
        }
        /// The socket of the newest try, answered.
        func connected(_ n: Int = 1) async throws -> VoiceFakeSocket {
            try await voiceUntil("never dialled") { sockets.count >= n }
            sockets[n - 1].ready()
            try await voiceUntil("never on") { call.state == .on }
            return sockets[n - 1]
        }
    }

    @Test func protocolWords() {
        #expect(VoiceEvent(#"{"type":"ready","input":24000,"output":16000,"barge":true}"#) == .ready(input: 24000, output: 16000))
        #expect(VoiceEvent(#"{"type":"ready","input":0,"output":16000}"#) == nil && VoiceEvent("nonsense") == nil)
        #expect(VoiceEvent(#"{"type":"transcript","role":"user","id":"q1","text":"Hi","final":true}"#) == .transcript(person: true, id: "q1", text: "Hi", final: true))
        #expect(VoiceEvent(#"{"type":"tool","name":"duck_sound","ok":false,"text":"No"}"#) == .tool(.init(name: "duck_sound", ok: false, text: "No")))
        #expect(VoiceEvent(#"{"type":"surprise"}"#) == .other("surprise"))
        // Asked once: the order of the keys may differ from one time to the next.
        let barge = VoiceEvent.barge(unheard: 1.2344)
        #expect([#"{"dropped_ms":1234,"type":"barge"}"#, #"{"type":"barge","dropped_ms":1234}"#].contains { barge == .text($0) })
    }
    @Test func captions() {
        var c = VoiceCaptions()
        c.take(.ready(input: 1, output: 1))
        c.take(.transcript(person: true, id: "1", text: "", final: false))
        c.take(.transcript(person: false, id: "1", text: "Sure, ", final: false))
        c.take(.transcript(person: false, id: "1", text: "here", final: false))
        c.take(.tool(.init(name: "duck_sound", ok: true, text: "Chirp")))
        c.take(.transcript(person: true, id: "1", text: "Chirp for me", final: true))
        #expect(c.lines.map(\.content) == [.said(person: true, text: "Chirp for me", final: true), .said(person: false, text: "Sure, here", final: false),
                                           .tool(.init(name: "duck_sound", ok: true, text: "Chirp"))])
        #expect(c.last == "Sure, here")
        // A sound the model heard but nobody could write down stays: it is not silence.
        c.take(.transcript(person: true, id: "2", text: "", final: true))
        #expect(c.lines.last?.content == .said(person: true, text: "", final: true))
        // The next session may use the same ids.
        c.take(.ready(input: 1, output: 1))
        c.take(.transcript(person: false, id: "1", text: "Hello again", final: true))
        #expect(c.lines.count == 5 && c.lines[1].content == .said(person: false, text: "Sure, here", final: true))
        #expect(Set(c.lines.map(\.id)).count == 5)
        for i in 0..<300 { c.take(.tool(.init(name: "t\(i)"))) }
        #expect(c.lines.count == 200)
    }
    @Test func captionsOfADucksOwnCall() {
        var c = VoiceCaptions()
        let rows = [Row(id: 7, ts: 0, kind: "user", actor: "operator", text: "Look left", channel: "voice", duck: "Duck"),
                    Row(id: 8, ts: 0, kind: "tool", actor: "agent", text: "", channel: "voice", duck: "Duck", parts: [.tool(.init(name: "duck_look", ok: true, text: "Left"))]),
                    Row(id: 9, ts: 0, kind: "reply", actor: "agent", text: "In chat", channel: "chat")]
        c.take(rows); c.take(rows)
        #expect(c.lines.count == 2 && c.last == "Look left")
    }

    @Test func aWholeCall() async throws {
        let bench = Bench(), line = bench.call.line
        // Said while it still rings: nothing of it may be lost.
        line.hear(hum(4800, rate: 48000), rate: 48000)
        let socket = try await bench.connected()
        #expect(socket.texts == ["me"])
        try await voiceUntil("early words") { !socket.sound.isEmpty }
        line.hear(hum(48000, rate: 48000), rate: 48000)
        try await voiceUntil("sound") { socket.sound.reduce(0) { $0 + $1.count } > 52_000 }
        #expect(socket.sound.allSatisfy { $0.count <= 4096 && $0.count % 2 == 0 })
        #expect(abs(socket.sound.reduce(0) { $0 + $1.count } - 52_800) < 100)
        socket.say(["type": "reply"]); socket.say(AudioPCM.data(hum(24000, rate: 24000)))
        socket.say(["type": "transcript", "role": "reply", "id": "a", "text": "Hi", "final": true])
        try await voiceUntil("words") { bench.call.captions.last == "Hi" }
        #expect(abs(line.speaker.unplayed - 1) < 0.01)
        socket.say(["type": "end", "text": "The dashboard hung up."])
        await bench.job.value
        #expect(bench.call.state == .ended("The dashboard hung up.") && socket.isClosed && bench.sockets.count == 1)
        #expect(line.speaker.unplayed < 0.01)
    }
    @Test func hangingUpClosesTheSocketAndStaysSilent() async throws {
        let bench = Bench(), socket = try await bench.connected()
        bench.call.end(); bench.call.end("too late")
        await bench.job.value
        #expect(bench.call.state == .ended("") && socket.isClosed)
        let count = socket.sent.count
        bench.call.line.hear(hum(4800, rate: 48000), rate: 48000)
        try await Task.sleep(for: .milliseconds(30))
        #expect(socket.sent.count == count)
    }
    @Test func aRefusalIsShownAndNotTriedAgain() async throws {
        let bench = Bench()
        try await voiceUntil { bench.sockets.count == 1 }
        bench.sockets[0].say(["type": "end", "text": "Voice is already in use in another tab."])
        await bench.job.value
        #expect(bench.call.state == .ended("Voice is already in use in another tab.") && bench.sockets.count == 1)
    }
    @Test func aLostConnectionIsDialledAgain() async throws {
        let bench = Bench(), first = try await bench.connected()
        first.say(["type": "transcript", "role": "reply", "id": "a", "text": "Before", "final": true])
        try await voiceUntil { bench.call.captions.last == "Before" }
        bench.peer = "me again"; first.hangUp(1006)
        try await voiceUntil("reconnecting") { bench.call.state == .reconnecting }
        // The old call still holds the voice for a moment.
        try await voiceUntil { bench.sockets.count == 2 }
        bench.sockets[1].say(["type": "end", "text": "Voice is already in use in another tab."])
        let third = try await bench.connected(3)
        #expect(third.texts.first == "me again" && bench.call.captions.last == "Before")
        bench.call.end()
    }
    @Test func aRenewedLinkKeepsTheCall() async throws {
        let bench = Bench(), first = try await bench.connected()
        bench.peer = "new"
        first.say(["type": "end", "text": "Dashboard reconnected. Start voice again."])
        _ = try await bench.connected(2)
        // The live link is down although this socket still looks open.
        bench.up = false
        try await voiceUntil("reconnecting") { bench.call.state == .reconnecting }
        await bench.job.value
        #expect(bench.call.state == .ended("The connection was lost. Call again when you are back online."))
    }
    @Test func noAnswerAndNoKeyEndInWords() async throws {
        let silent = Bench()
        await silent.job.value
        #expect(silent.call.state == .ended("The dashboard did not start the call. Try again.") && silent.sockets[0].isClosed)
        let removed = Bench()
        try await voiceUntil { removed.sockets.count == 1 }
        removed.sockets[0].hangUp(4401)
        await removed.job.value
        #expect(removed.call.state == .ended(QuackError.signedOut.errorDescription!))
        let offline = Bench(); offline.up = false
        await offline.job.value
        #expect(offline.call.isOver)
    }
    @Test func aLineThatKeepsBreakingGivesUp() async throws {
        let bench = Bench()
        for n in 1...4 { try await bench.connected(n).hangUp(1006); try await voiceUntil { bench.call.state != .on } }
        await bench.job.value
        #expect(bench.call.state == .ended("The connection keeps breaking off. Try again on a better network."))
    }

    // MARK: Talking over the duck

    /// Feeds the microphone in pieces of 20 ms while the speaker plays, as the hardware does.
    func pass(_ line: VoiceLine, seconds: Double, volume: Float) {
        for i in 0..<Int(seconds * 50) { line.hear(hum(960, rate: 48000, volume: volume, offset: i * 960), rate: 48000); _ = speakerPlays(line.speaker, 960) }
    }
    func replying(cancelsEcho: Bool) async -> (VoiceLine, AudioOutbox) {
        let line = VoiceLine(), box = AudioOutbox()
        line.cancelsEcho = cancelsEcho
        line.open(input: 24000, output: 24000, into: box)
        line.take(.reply); line.play(AudioPCM.data(hum(24000 * 5, rate: 24000)))
        return (line, box)
    }
    func drained(_ box: AudioOutbox) async -> [SocketFrame] {
        var all: [SocketFrame] = []
        while box.bytes > 0, let frame = await box.next() { all.append(frame) }
        return all
    }
    @Test func bargeWithEchoCancellation() async throws {
        let (line, box) = await replying(cancelsEcho: true)
        pass(line, seconds: 1, volume: 0.005)
        let quiet = await drained(box)
        #expect(quiet.allSatisfy { if case .data(let d) = $0 { return d.contains { $0 != 0 } }; return false }, "The phone listens all the time")
        pass(line, seconds: 0.3, volume: 0.3)
        let frames = await drained(box)
        guard case .text(let barge)? = frames.first(where: { if case .text = $0 { return true }; return false }), let j = try? JSONDecoder().decode(JSON.self, from: Data(barge.utf8)) else { Issue.record("no barge"); return }
        // One second and 0.2 more were played of five, and 60 ms were gathered first.
        #expect(j["type"].string == "barge" && abs(j["dropped_ms"].double! - 3800) < 120)
        #expect(line.speaker.unplayed == 0)
        // The rest of the old reply is still arriving.
        line.play(AudioPCM.data(hum(2400, rate: 24000)))
        #expect(line.speaker.unplayed == 0)
        line.take(.flush); line.take(.reply); line.play(AudioPCM.data(hum(2400, rate: 24000)))
        #expect(line.speaker.unplayed > 0.09)
    }
    @Test func bargeWithoutEchoCancellationKeepsTheFirstWord() async throws {
        let (line, box) = await replying(cancelsEcho: false)
        pass(line, seconds: 1, volume: 0.05)
        let echo = await drained(box)
        #expect(echo.count >= 49 && echo.allSatisfy { if case .data(let d) = $0 { return d.allSatisfy { $0 == 0 } }; return false }, "The duck does not hear itself")
        pass(line, seconds: 0.4, volume: 0.5)
        let frames = await drained(box)
        let loud = frames.reduce(0.0) { sum, frame in
            guard case .data(let d) = frame, AudioPCM.level(AudioPCM.samples(d)) > 0.2 else { return sum }
            return sum + Double(d.count) / 48000
        }
        #expect(abs(loud - 0.4) < 0.03, "Everything the person said, from the first word, \(loud)")
    }
    @Test func mutedMeansSilence() async throws {
        let line = VoiceLine(), box = AudioOutbox()
        line.hear(hum(4800, rate: 48000), rate: 48000)
        line.muted = true
        line.open(input: 16000, output: 24000, into: box)
        line.hear(hum(4800, rate: 48000), rate: 48000)
        let frames = await drained(box)
        #expect(!frames.isEmpty && line.level == 0)
        #expect(frames.allSatisfy { if case .data(let d) = $0 { return d.allSatisfy { $0 == 0 } }; return false })
    }
    @Test func headphonesChangeTheRateInTheMiddle() async throws {
        let line = VoiceLine(), box = AudioOutbox()
        line.open(input: 24000, output: 24000, into: box)
        for rate in [48000.0, 16000, 8000, 44100] { for i in 0..<10 { line.hear(hum(Int(rate / 10), rate: rate, offset: i * Int(rate / 10)), rate: rate) } }
        let bytes = await drained(box).reduce(0) { $0 + $1.bytes }
        #expect(abs(Double(bytes) / 48000 - 4) < 0.02)
    }
    @Test func aSlowNetworkDoesNotPileUp() {
        let line = VoiceLine(), box = AudioOutbox()
        line.open(input: 24000, output: 24000, into: box)
        pass(line, seconds: 20, volume: 0.2)
        #expect(box.bytes <= 200_000 + 4096)
    }
    @Test func onlyTheLastSecondsWaitForTheCall() async {
        let line = VoiceLine(), box = AudioOutbox()
        pass(line, seconds: 10, volume: 0.2)
        line.open(input: 24000, output: 24000, into: box)
        let bytes = await drained(box).reduce(0) { $0 + $1.bytes }
        #expect(abs(Double(bytes) / 48000 - 3) < 0.05)
    }
}
