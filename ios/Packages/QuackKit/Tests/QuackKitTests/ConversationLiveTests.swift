#if os(macOS)
import Foundation
import Testing
@testable import QuackKit

/// The real dashboard, set up for good and not as a preview, so its agents are unlocked: private data, a simulated duck
/// and a phone key from a real pairing. It inherits nothing from this shell, so no model key can reach it, and no test
/// here switches on anything that would talk to a provider or to Telegram.
private final class ConversationServer: @unchecked Sendable {
    static let shared = Task { try await ConversationServer() }
    let api: API
    private let process = Process()
    private let folder: URL

    private init() async throws {
        let env = ProcessInfo.processInfo.environment
        let mini = dashboardCode
        let port = 9800 + Int(getpid()) % 1500, origin = "http://127.0.0.1:\(port)", owner = UUID().uuidString + UUID().uuidString
        folder = FileManager.default.temporaryDirectory.appending(path: "quack-conversation-\(port)")
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        process.executableURL = mini.appending(path: ".venv/bin/python")
        process.arguments = ["-m", "app", "--port", "\(port)"]
        process.currentDirectoryURL = mini
        process.environment = ["PATH": "/usr/bin:/bin", "HOME": folder.path, "DUCK_DATA": folder.path, "DUCK_ORIGIN": origin,
                               "DUCK_OWNER_TOKEN": owner, "PYTHONDONTWRITEBYTECODE": "1", "AWS_EC2_METADATA_DISABLED": "true"]
        process.standardOutput = FileHandle.nullDevice; process.standardError = FileHandle.nullDevice
        try process.run()
        let id = process.processIdentifier, trash = folder
        ConversationServer.stop = { kill(id, SIGTERM); try? FileManager.default.removeItem(at: trash) }
        atexit { ConversationServer.stop?() }

        let boss = API(Dashboard(url: URL(string: origin)!, token: owner))
        for _ in 0..<150 { if (try? await boss.data("/api/health", timeout: 1)) != nil { break }; try await Task.sleep(for: .milliseconds(200)) }
        let link: JSON = try await boss.call("POST", "/api/phones/pairing", ["name": "Test phone"])
        api = API(try await API.pair(try #require(PairingLink(link["link"].string ?? ""))))
    }
    nonisolated(unsafe) static var stop: (() -> Void)?
}

/// Everything Talk and Agents ask the dashboard for, against its real code.
@MainActor @Suite(.serialized, .enabled(if: ProcessInfo.processInfo.environment["QUACK_TEST_URL"] != nil))
struct ConversationLiveTests {
    private func api() async throws -> API { try await ConversationServer.shared.value.api }
    private func connected(_ body: (Flock) async throws -> Void) async throws {
        let flock = Flock(try await api())
        flock.start(); defer { flock.stop() }
        for _ in 0..<200 where flock.connection != .open || flock.about.isEmpty || flock.peer.isEmpty { try await Task.sleep(for: .milliseconds(50)) }
        try #require(flock.connection == .open && !flock.peer.isEmpty)
        try await body(flock)
    }
    /// Sends a message the way `ChatModel` does.
    private func say(_ text: String, _ c: inout Conversation, _ flock: Flock) async throws {
        c.send(text, newest: flock.lastChat)
        for try await part in flock.api.ask(text, peer: flock.peer) { c.hear(part) }
        c.finish()
    }
    private func refused(_ text: String, _ job: () async throws -> Void) async {
        do { try await job(); Issue.record("The dashboard took it: \(text)") }
        catch QuackError.refused(let why) { #expect(why.contains(text), "\(why)") } catch { Issue.record("\(error)") }
    }

    @Test func anAnswerStreamsAndTheHistoryTakesOver() async throws {
        try await connected { flock in
            var c = Conversation()
            c.take(newer: try await flock.api.history(), after: 0)
            let before = c.cursor
            try await say("battery", &c, flock)
            guard case .tool(let tool)? = c.answer?.parts.first else { Issue.record("no tool card"); return }
            #expect(tool.name == "status" && tool.ok == true && tool.ms != nil && tool.input != nil && !tool.text.isEmpty)
            #expect(c.answer?.text.contains("attery") == true)
            let ids = c.entries().map(\.id)
            c.take(newer: try await flock.api.history(after: before), after: before)
            #expect(!c.isUnsettled && c.entries().map(\.id) == ids && c.entries().allSatisfy { $0.delivery == .saved })
            #expect(c.rows.last?.kind == "reply" && c.rows.last?.channel == "chat")
            // The live link says that there is something new.
            for _ in 0..<40 where flock.lastChat < c.cursor { try await Task.sleep(for: .milliseconds(50)) }
            #expect(flock.lastChat == c.cursor)
        }
    }
    @Test func aDuckActsOnAMessage() async throws {
        try await connected { flock in
            let sound = try #require(try await flock.api.settings().sounds.first { $0 == "chirp" })
            // On a busy computer the simulation itself can fall behind, and then the dashboard refuses to move the duck.
            for _ in 0..<5 {
                var c = Conversation()
                try await say("look left, then \(sound)", &c, flock)
                guard case .tool(let tool)? = c.answer?.parts.first else { Issue.record("no tool card"); return }
                #expect(tool.name == "perform" && tool.ok != nil)
                if tool.ok == true { return }
                try await Task.sleep(for: .seconds(1))
            }
            Issue.record("The duck never performed")
        }
    }
    @Test func endingAnAnswerLeavesItsSavedLine() async throws {
        try await connected { flock in
            for _ in 0..<5 {
                var c = Conversation()
                let after = flock.lastChat
                c.send("look left, then wait 5, then look right", newest: after)
                var running = false
                for try await part in flock.api.ask("look left, then wait 5, then look right", peer: flock.peer) {
                    c.hear(part)
                    if case .tool(let tool) = part { running = tool.ok == nil; break }
                }
                c.stop()
                guard running else { continue }
                // The dashboard notices that nobody listens any more, and writes down what it had.
                for _ in 0..<60 where c.isUnsettled {
                    try await Task.sleep(for: .milliseconds(200))
                    let from = max(c.cursor, after)
                    c.take(newer: try await flock.api.history(after: from), after: from)
                }
                #expect(!c.isUnsettled)
                #expect(c.rows.contains { $0.kind == "interrupted" } || c.rows.last?.kind == "reply")
                _ = await flock.halt()
                return
            }
            Issue.record("No answer was still running")
        }
    }
    @Test func refusalsHaveWords() async throws {
        try await connected { flock in
            let api = flock.api, peer = flock.peer
            await refused("reconnected") { for try await _ in api.ask("battery", peer: "gone") {} }
            await refused("vision-capable") { for try await _ in api.ask("what do you see", peer: peer, picture: true) {} }
            await refused("Frame expired") { _ = try await api.picture("nothing") }
        }
    }
    @Test func paging() async throws {
        try await connected { flock in
            // "stop" is answered at once, without a model: a quick way to a long history.
            for _ in 0..<26 { for try await _ in flock.api.ask("stop", peer: flock.peer) {} }
            var c = Conversation()
            c.take(newer: try await flock.api.history(), after: 0)
            #expect(c.rows.count == Conversation.page && c.more)
            var pages = 0
            while c.more, pages < 10, let first = c.rows.first?.id {
                let page = try await flock.api.history(before: first)
                c.take(older: page); pages += 1
            }
            #expect(!c.more && c.rows.count >= 52 && pages >= 1)
            #expect(c.rows.map(\.id) == Set(c.rows.map(\.id)).sorted(), "in order, nothing twice")
            let newer = try await flock.api.history(after: c.cursor)
            #expect(newer.isEmpty)
            let log = try await flock.api.log()
            #expect(log.contains { $0.kind == "stop" } && log.map(\.id) == log.map(\.id).sorted())
        }
    }
    @Test func notes() async throws {
        let api = try await api(), text = "The charger is by the shelf \(UUID().uuidString.prefix(6))"
        let note = try #require(try await api.remember("  " + text + "\n").notes.last)
        #expect(note.text == text && note.ts > 0)
        let left = try await api.forget(note: note.id).notes
        #expect(!left.contains { $0.id == note.id })
        await refused("already gone") { _ = try await api.forget(note: note.id) }
        await refused("Write a note") { _ = try await api.remember("   ") }
        try await connected { flock in
            var c = Conversation()
            try await say("remember that Ada likes chirps", &c, flock)
            let all = try await api.agents().notes
            #expect(all.contains { $0.text.contains("Ada likes chirps") })
        }
    }
    @Test func theThinker() async throws {
        let api = try await api(), duck = "duck"
        let open = try await api.agents()
        #expect(!open.locked)
        for minutes in ThinkerSettings.paces {
            let on = minutes % 2 == 1
            let wanted = ThinkerSettings(on: false, minutes: minutes, gestures: on, telegram: on, photos: !on, senses: false, speak: !on)
            let kept = try #require(try await api.set(thinker: wanted, for: duck).thinkers[duck])
            #expect(kept.settings == wanted && kept.state == "off" && kept.words == "Off")
        }
        // The rules this app explains are the dashboard's own.
        let info = try await api.agents(), settings = try await api.settings()
        let rules = ThinkerRules(agents: info, duck: Duck(about: About(id: duck, name: "Duck")), settings: settings)
        #expect(!info.model && rules.think != nil)
        var on = try #require(info.thinkers[duck]).settings
        on.on = true
        await refused("model provider") { _ = try await api.set(thinker: on, for: duck) }
        on.on = false; on.minutes = 0; on.senses = true
        await refused("GPT-6.3 Astra") { _ = try await api.set(thinker: on, for: duck) }
        await refused("busy or off") { try await api.thinkNow(duck) }
    }
    @Test func telegram() async throws {
        let api = try await api()
        await refused("Paste a bot token") { _ = try await api.set(telegram: true) }
        await refused("whole token") { _ = try await api.set(telegram: false, token: "nonsense") }
        // Saved but never switched on, so nothing leaves this computer.
        let saved = try await api.set(telegram: false, token: "12345678:" + String(repeating: "x", count: 35)).telegram
        #expect(saved.hasToken && !saved.on && saved.words == "Off" && saved.people.isEmpty)
        await refused("Turn the bot on") { _ = try await api.telegramLink() }
        await refused("not connected") { _ = try await api.remove(telegramPerson: 1) }
        let gone = try await api.set(telegram: false, token: "").telegram
        #expect(!gone.hasToken)
    }
    @Test func theVoice() async throws {
        let api = try await api()
        let first = try await api.agents().voice
        #expect(!first.ready && first.words == "Needs a key" && first.options.count >= 3)
        let option = try #require(first.options.first { $0.key }), voice = try #require(option.voices.last)
        let secret = "test-only-\(UUID().uuidString)"
        let set = try await api.set(voice: option.id, model: option.model, voice: voice, apiKey: secret)
        #expect(set.voice.ready && set.voice.current?.voice == voice && set.voice.current?.hasKey == true && set.voice.words == "Ready")
        let raw = String(decoding: try await api.data("/api/agents"), as: UTF8.self)
        #expect(!raw.contains(secret), "a key never comes back")
        // Without a key the saved one stays.
        let kept = try await api.set(voice: option.id, model: option.model, voice: option.voices[0]).voice.current
        #expect(kept?.hasKey == true)
        await refused("listed voices") { _ = try await api.set(voice: option.id, model: option.model, voice: "nobody") }
    }
    @Test func aSimulatedDuckHasNoMicrophone() async throws {
        try await connected { flock in
            let api = flock.api, peer = flock.peer, why = "physical duck"
            let devices = try await api.agents().voice.devices
            #expect(devices.isEmpty)
            await refused(why) { _ = try await api.pairAudio("duck") }
            await refused(why) { _ = try await api.unpairAudio("duck") }
            // A call sends what is said to an AI service, so the person is asked before the dashboard is. The answer stays in this test.
            let caller = API(api.dashboard, consent: SharingTests.store()), sharing = try #require(try await caller.unasked(.voice))
            await #expect(throws: QuackError.askFirst(sharing)) { try await caller.startDuckCall("duck", peer: peer) }
            caller.consent.allow(sharing, at: api.dashboard)
            await refused(why) { _ = try await caller.startDuckCall("duck", peer: peer) }
            // Hanging up is always allowed, also when no call runs.
            let after = try await api.stopDuckCall("duck")
            #expect(after.voice.devices.isEmpty)
        }
    }
    @Test func keepingTheControlsOn() async throws {
        try await connected { flock in
            // The Thinker screen asks for it also when the controls are on already.
            for _ in 0..<2 {
                let answer = try await flock.send("arm", ["keep": true], to: { $0.live.online }, ids: ["duck"])
                #expect(answer.contains("Motion is on"))
                await flock.nextState()
            }
        }
    }
    @Test func aPreviewSaysThatItIsLocked() async throws {
        let api = API(Dashboard(url: URL(string: ProcessInfo.processInfo.environment["QUACK_TEST_URL"]!)!, token: ""))
        let info = try await api.agents()
        #expect(info.locked)
        await refused("preview") { _ = try await api.set(thinker: info.thinkers["duck"]!.settings, for: "duck") }
    }
}
#endif
