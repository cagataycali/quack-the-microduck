#if os(macOS)
import Foundation
import Testing
@testable import QuackKit

/// Ducks, friends, phones and the model settings against the real server. The preview that `scripts/kit.sh` starts refuses
/// most of these, so this runs a deployed one of its own: simulated ducks, a throwaway owner token, an empty home folder
/// (so no account of this Mac is found) and no model key. Nothing here reaches a provider.
@MainActor @Suite(.serialized, .enabled(if: ProvidersDashboard.isThere))
struct ProvidersLiveTests {
    @Test func aPhoneRunsTheFlock() async throws {
        let place = try await ProvidersDashboard(); defer { place.stop() }
        let phone = try await place.pair("Test phone")
        #expect(phone.name == "Test phone" && phone.dashboard == "Sky" && !phone.token.isEmpty)
        let api = API(phone)
        #expect(try await api.ping() > 0)

        // Ducks: add, change, refuse, remove.
        var book = try await api.duckBook()
        #expect(book.ducks.map(\.name) == ["Sky"] && !book.bluetooth)
        let next = DuckForm.suggested(beside: book.ducks)
        let id = try await api.addDuck(next)
        book = try await api.duckBook()
        #expect(book.ducks.contains { $0.id == id && $0.name == next.name && $0.mode == .sim })
        var form = DuckForm(try #require(book.ducks.first { $0.id == id }))
        form.name = "Waddles"; form.color = .graphite
        #expect(try await api.change(id, form).contains { $0.id == id && $0.name == "Waddles" && $0.color == .graphite })
        // The app says the same as the server before it even asks.
        for bad in [DuckForm(name: "sky"), DuckForm(name: "Kit", mode: .robot), DuckForm(name: "Kit", mode: .robot, host: "kit.local"), DuckForm(name: "Kit", mode: .robot, host: "a..b")] {
            let mine = try #require(bad.problem(in: book))
            await #expect(throws: QuackError.refused(mine)) { try await api.addDuck(bad) }
        }

        // The live link with a phone's key, and who is meant.
        let flock = Flock(api)
        flock.start()
        try await until { flock.connection == .open && flock.about.count == 2 && flock.ducks.allSatisfy(\.live.online) }
        #expect(flock.targets.count == 2 && flock.ducks.allSatisfy { !$0.versionsDiffer })
        flock.mean([id])
        #expect(flock.focus?.name == "Waddles")
        flock.mean(["duck", id])
        #expect(try await flock.send("sound", ["name": "chirp"]).contains("Waddles"))
        _ = await flock.halt([id], release: true)
        try await until { flock.duck(id)?.live.control.paused == true }
        #expect(flock.duck("duck")?.live.control.paused == false)
        try await flock.enable(ids: [id])
        try await until { flock.duck(id)?.ready == true }
        flock.stop()

        #expect(try await api.remove(duck: id).map(\.id) == ["duck"])
        await #expect(throws: QuackError.self) { try await api.remove(duck: "duck") }
        #expect(try await !api.log().isEmpty)
    }

    /// What the "Together" row and the search send, with their own rules for who takes part.
    @Test func severalDucksTakeOneCommand() async throws {
        let place = try await ProvidersDashboard(); defer { place.stop() }
        let api = API(try await place.pair("Test phone"))
        let id = try await api.addDuck(DuckForm(name: "Waddles"))
        let flock = Flock(api)
        flock.start(); defer { flock.stop() }
        try await until { flock.connection == .open && flock.about.count == 2 && flock.ducks.allSatisfy { $0.ready && $0.live.seat == false } }
        flock.mean(["duck", id])

        #expect(try await flock.send("seat", ["name": "sit"]) { $0.ready && $0.live.seat == false }.contains("Waddles"))
        try await until { flock.ducks.allSatisfy { $0.ready && $0.live.seat == true } }
        // Only the one that sits stands up.
        try await flock.send("seat", ["name": "stand"], to: { $0.ready && $0.live.seat == true }, ids: [id])
        try await until { flock.duck(id)?.ready == true && flock.duck(id)?.live.seat == false }
        #expect(flock.duck("duck")?.live.seat == true)
        try await flock.send("seat", ["name": "stand"]) { $0.ready && $0.live.seat == true }
        try await until { flock.ducks.allSatisfy { $0.free && $0.live.seat == false } }

        let face = try #require(flock.duck(id)?.about.expressions.first)
        #expect(try await flock.send("express", ["name": .string(face)]) { $0.free && $0.about.expressions.contains(face) }.contains("Waddles"))
        try await until { flock.ducks.allSatisfy { $0.live.control.effect == face } }
        try await until { flock.ducks.allSatisfy(\.ready) }
        let move = try #require(flock.duck(id)?.about.moves.first?.name)
        #expect(try await flock.send("move", ["name": .string(move)]) { d in d.ready && d.about.moves.contains { $0.name == move } }.contains("Waddles"))

        // Motion off stops everything at once, and motion on brings everyone back.
        _ = await flock.halt(["duck", id], release: true)
        try await until { flock.ducks.allSatisfy { !$0.canRelease && $0.live.control.paused } }
        try await until { flock.ducks.allSatisfy(\.canEnable) }
        try await flock.enable(ids: ["duck", id])
        try await until { flock.ducks.allSatisfy(\.ready) }
    }

    /// Waits for something to become true: a busy Mac takes its time.
    private func until(_ what: () -> Bool, line: SourceLocation = #_sourceLocation) async throws {
        for _ in 0..<400 where !what() { try await Task.sleep(for: .milliseconds(50)) }
        #expect(what(), sourceLocation: line)
    }

    @Test func friends() async throws {
        let place = try await ProvidersDashboard(); defer { place.stop() }
        let api = API(try await place.pair("Test phone"))
        for hours in [1, 24, 168, 720] {
            let link = try await api.invite(name: "Ada \(hours)", ducks: ["duck"], control: hours > 1, supervised: true, hours: hours)
            #expect(link?.absoluteString.contains("#invite=") == true)
        }
        let all = try await api.friends()
        #expect(all.count == 4 && all.allSatisfy { !$0.joined && !$0.online && $0.ducks == ["duck"] } && all[0].control == false)
        #expect(try await api.endVisit(all[0].id).count == 3)
        await #expect(throws: QuackError.self) { try await api.invite(name: "Ada", ducks: ["duck"], control: true, supervised: true, hours: 5) }
    }

    @Test func modelAndPermissions() async throws {
        let place = try await ProvidersDashboard(); defer { place.stop() }
        let api = API(try await place.pair("Test phone"))
        var settings = try await api.settings()
        let agent = try #require(settings.agent)
        #expect(!agent.locked && agent.provider == "local" && agent.options.count >= 7)
        settings.personality = "Short and cheerful"; settings.agentGestures = false; settings.agentCamera = true
        settings = try await api.save(Preferences(settings))
        #expect(settings.personality == "Short and cheerful" && !settings.agentGestures && settings.agentCamera)

        // What a model can do is known without asking its provider.
        var draft = try #require(ModelDraft(agent, provider: "openai"))
        #expect(draft.problem == "Add an API key for OpenAI")
        await #expect(throws: QuackError.refused(draft.problem!)) { try await api.save(Preferences(settings, agent: draft.choice)) }
        draft.model = "gpt-6-sol"
        draft.found = try await api.modelOptions(try #require(draft.lookup))
        #expect(draft.efforts.count > 3 && draft.tiers.count == 3 && draft.verbosities.count == 4)

        // A server of one's own at a closed port: the key is stored, never sent back, and dropped with another address.
        var own = try #require(ModelDraft(agent, provider: "compatible")), names: [String] = []
        own.url = "http://127.0.0.1:9/v1"; own.model = "tiny"; own.key = .new("not-a-real-key")
        #expect(own.problem == nil)
        await #expect(throws: QuackError.refused("Could not reach OpenAI-compatible.")) { try await api.modelNames(own.choice) }
        // The list itself, from a pretend provider on this Mac that wants the key.
        let shelf = try ProvidersShelf(); defer { shelf.stop() }
        var stocked = own; stocked.url = shelf.url
        for _ in 0..<100 where names.isEmpty { names = (try? await api.modelNames(stocked.choice)) ?? []; try await Task.sleep(for: .milliseconds(50)) }
        #expect(Set(names) == ["tiny", "small"])
        stocked.key = .new("another-key")
        await #expect(throws: QuackError.self) { try await api.modelNames(stocked.choice) }
        settings = try await api.save(Preferences(settings, agent: own.choice))
        let saved = try #require(settings.agent.flatMap { ModelDraft($0) })
        #expect(saved.saved.id == "compatible" && saved.model == "tiny" && saved.hasSavedKey && !saved.differs(from: settings.agent!))
        #expect(try await !String(decoding: api.data("/api/config"), as: UTF8.self).contains("not-a-real-key"))
        var moved = saved
        moved.url = "http://127.0.0.1:19/v1"
        settings = try await api.save(Preferences(settings, agent: moved.choice))
        #expect(!moved.hasSavedKey && settings.agent?.current?.hasKey == false)
        settings = try await api.save(Preferences(settings, agent: ModelDraft(agent, provider: "local")?.choice))
        #expect(settings.agent?.provider == "local")
    }

    @Test func aRemovedPhoneIsSignedOut() async throws {
        let place = try await ProvidersDashboard(); defer { place.stop() }
        let phone = try await place.pair("Lost phone"), flock = Flock(API(phone))
        flock.start(); defer { flock.stop() }
        try await until { flock.connection == .open }
        // A phone may not manage phones; only the owner can.
        await #expect(throws: QuackError.self) { try await API(phone).get("/api/phones") as JSON }
        let _: JSON = try await place.owner.call("DELETE", "/api/phones/\(phone.id)")
        try await until { flock.connection == .signedOut }
        await #expect(throws: QuackError.signedOut) { try await API(phone).settings() }
    }
}

/// Lists two models for one key, as an OpenAI-compatible server does. Nothing else, and only on this Mac.
private final class ProvidersShelf {
    let url: String
    private let server = Process()
    init() throws {
        let port = Int.random(in: 40_001..<49_000)
        url = "http://127.0.0.1:\(port)/v1"
        server.executableURL = ProvidersDashboard.mini.appending(path: ".venv/bin/python")
        server.arguments = ["-I", "-c", """
        import http.server, json
        class Shelf(http.server.BaseHTTPRequestHandler):
            def do_GET(self):
                ok = self.path.startswith("/v1/models") and self.headers.get("Authorization") == "Bearer not-a-real-key"
                body = json.dumps({"object": "list", "data": [{"id": i, "object": "model"} for i in ("tiny", "small")]} if ok else {"error": {"message": "no"}}).encode()
                self.send_response(200 if ok else 401)
                self.send_header("Content-Type", "application/json"); self.send_header("Content-Length", str(len(body))); self.end_headers(); self.wfile.write(body)
            def log_message(self, *_): pass
        http.server.HTTPServer(("127.0.0.1", \(port)), Shelf).serve_forever()
        """]
        server.standardOutput = FileHandle.nullDevice; server.standardError = FileHandle.nullDevice
        try server.run()
    }
    func stop() { server.terminate(); server.waitUntilExit() }
}

/// The real server of this repository, in deployed mode, for as long as one test runs.
@MainActor final class ProvidersDashboard {
    nonisolated static let mini = dashboardCode
    nonisolated static var isThere: Bool {
        ProcessInfo.processInfo.environment["QUACK_TEST_URL"] != nil && FileManager.default.isExecutableFile(atPath: mini.path + "/.venv/bin/python")
    }
    let owner: API
    private let server = Process()
    private let folder = FileManager.default.temporaryDirectory.appending(path: "quack-providers-" + UUID().uuidString)

    init() async throws {
        let port = Int.random(in: 20_000..<40_000), token = UUID().uuidString + UUID().uuidString
        owner = API(Dashboard(url: URL(string: "http://127.0.0.1:\(port)")!, token: token))
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        server.executableURL = Self.mini.appending(path: ".venv/bin/python")
        server.arguments = ["-m", "app", "--port", "\(port)"]
        server.currentDirectoryURL = Self.mini
        server.environment = ["HOME": folder.path, "PATH": "/usr/bin:/bin", "PYTHONDONTWRITEBYTECODE": "1", "AWS_EC2_METADATA_DISABLED": "true", "DUCK_DATA": folder.path,
                              "DUCK_MODE": "sim", "DUCK_NAME": "Sky", "DUCK_ORIGIN": "http://127.0.0.1:\(port)", "DUCK_OWNER_TOKEN": token]
        server.standardOutput = FileHandle.nullDevice; server.standardError = FileHandle.nullDevice
        try server.run()
        for _ in 0..<300 { if (try? await owner.ping()) != nil { return }; try await Task.sleep(for: .milliseconds(200)) }
        stop()
        throw QuackError.unreachable
    }
    func stop() { server.terminate(); server.waitUntilExit(); try? FileManager.default.removeItem(at: folder) }
    /// As the owner shows a code in Settings → Phones and the phone scans it.
    func pair(_ name: String) async throws -> Dashboard {
        let answer: JSON = try await owner.call("POST", "/api/phones/pairing", ["name": name])
        return try await API.pair(try #require(answer["link"].string.flatMap(PairingLink.init)))
    }
}
#endif
