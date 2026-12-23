#if os(macOS)
import Foundation
import Testing
@testable import QuackKit

/// Pairing against the real server code. The preview that `scripts/kit.sh` starts refuses to pair phones, so this suite
/// starts a full dashboard of its own on loopback, with a simulated duck, an owner made up for the run and no provider keys.
/// Keys never go into an `#expect`, which prints its values when it fails.
@MainActor @Suite(.serialized, .enabled(if: ProcessInfo.processInfo.environment["QUACK_TEST_URL"] != nil))
struct PairingLiveTests {
    /// One server for all of it, because starting one takes longer than the tests.
    @Test func pairing() async throws {
        let server = try await PairingServer()
        defer { server.stop() }
        try await aPhoneFromCodeToRemoval(server)
        try await tooManyTriesAreRefused(server)
        try await aStoppedDashboardIsUnreachable(server)
    }

    private func aPhoneFromCodeToRemoval(_ server: PairingServer) async throws {
        // The code as the dashboard shows it, read as the camera hands it over.
        let link = try await server.newLink("Pocket")
        #expect(link.place == server.url.host! + ":\(server.url.port!)" && link.isLocal)
        #expect(await link.path(within: 2) == .ready)
        let phone = try await link.claim()
        let hasKey = phone.token.count >= 32 && phone.token != server.owner.dashboard.token
        #expect(hasKey)
        #expect(phone.name == "Pocket" && phone.dashboard == "Pond" && phone.url == link.url && !phone.id.isEmpty)

        // One use only.
        await #expect(throws: PairingProblem.used) { _ = try await link.claim() }
        let made = try #require(PairingLink("quack://pair?url=\(server.url.absoluteString)&code=never-given"))
        await #expect(throws: PairingProblem.used) { _ = try await made.claim() }

        // The key opens HTTP and the live link, and moves the duck.
        let api = API(phone)
        #expect(try await api.settings().name == "Pond")
        let flock = Flock(api)
        flock.start(); defer { flock.stop() }
        try await until { flock.connection == .open && !flock.about.isEmpty }
        let duck = try #require(flock.about.first?.id)
        try await Remote.takeControls(of: duck, on: flock)
        #expect(try await flock.send("head", ["yaw": 20, "pitch": 0, "roll": 0, "neck": 0], ids: [duck]).contains("20"))

        // It is not the owner's: phones are the owner's business.
        await #expect(throws: QuackError.self) { _ = try await api.data("/api/phones") }
        let known = try await server.phones()
        #expect(known.map(\.name) == ["Pocket"] && known.map(\.id) == [phone.id])

        // Removed on the dashboard: the open link ends and the app says it is no longer paired.
        _ = try await server.owner.data("/api/phones/" + phone.id, method: "DELETE")
        try await until { flock.connection == .signedOut }
        await #expect(throws: QuackError.signedOut) { _ = try await api.settings() }

        // Pairing again gives a new key.
        let again = try await server.newLink("Pocket").claim()
        let isNew = again.token != phone.token
        #expect(isNew && again.id != phone.id)
        #expect(try await API(again).settings().name == "Pond")
    }

    private func tooManyTriesAreRefused(_ server: PairingServer) async throws {
        let link = try #require(PairingLink("quack://pair?url=\(server.url.absoluteString)&code=guess"))
        var last = PairingProblem.used, tries = 0
        while last == .used, tries < 100 {
            tries += 1
            do { _ = try await link.claim(); Issue.record("A guess was accepted") } catch let problem as PairingProblem { last = problem }
        }
        #expect(last == .tooMany && tries > 3)
        // Even a good code waits then, and is not used up by it.
        let good = try await server.newLink("Late")
        await #expect(throws: PairingProblem.tooMany) { _ = try await good.claim() }
    }

    private func aStoppedDashboardIsUnreachable(_ server: PairingServer) async throws {
        let link = try await server.newLink("Pocket")
        server.stop()
        await #expect(throws: PairingProblem.unreachable(link.place)) { _ = try await link.claim() }
        #expect(await link.path(within: 1) == .silent)
    }

    private func until(_ done: () -> Bool) async throws {
        for _ in 0..<200 where !done() { try await Task.sleep(for: .milliseconds(50)) }
        #expect(done())
    }
}

/// A dashboard as the owner deploys it, but on loopback and with a simulated duck.
@MainActor private final class PairingServer {
    let url: URL
    let owner: API
    private let process = Process()
    private let folder: URL
    struct Phone: Decodable { var id, name: String }

    init() async throws {
        let env = ProcessInfo.processInfo.environment
        let home = dashboardCode.path
        let port = Int.random(in: 9800...10800)
        url = URL(string: "http://127.0.0.1:\(port)")!
        let secret = (0..<48).map { _ in String("abcdefghijklmnopqrstuvwxyz0123456789".randomElement()!) }.joined()
        owner = API(Dashboard(url: url, token: secret))
        folder = FileManager.default.temporaryDirectory.appending(path: "quack-pairing-\(port)")
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        process.executableURL = URL(filePath: "/bin/sh")
        // The shell ends the server also when the test run dies.
        process.arguments = ["-c", """
        .venv/bin/python -m app --port \(port) >/dev/null 2>&1 & p=$!
        trap 'kill $p 2>/dev/null; wait $p; exit' TERM INT
        while kill -0 $PPID 2>/dev/null && kill -0 $p 2>/dev/null; do sleep 0.3; done
        kill $p 2>/dev/null
        """]
        process.currentDirectoryURL = URL(filePath: home)
        // Nothing of the owner's own settings or model keys reaches this server.
        process.environment = ["PATH": "/usr/bin:/bin", "HOME": folder.path, "PYTHONDONTWRITEBYTECODE": "1", "DUCK_NAME": "Pond",
                               "DUCK_ORIGIN": url.absoluteString, "DUCK_DATA": folder.path, "DUCK_OWNER_TOKEN": secret]
        try process.run()
        for _ in 0..<200 {
            if (try? await owner.data("/api/health", timeout: 1)) != nil { return }
            try await Task.sleep(for: .milliseconds(100))
        }
        stop()
        throw QuackError.refused("The dashboard in \(home) did not start.")
    }
    func stop() {
        if process.isRunning { process.terminate(); process.waitUntilExit() }
        try? FileManager.default.removeItem(at: folder)
    }
    func newLink(_ name: String) async throws -> PairingLink {
        struct Answer: Decodable { var link: String }
        let answer: Answer = try await owner.call("POST", "/api/phones/pairing", ["name": name])
        guard case .link(let link) = ScannedCode(answer.link) else { throw QuackError.refused("The dashboard's link was not understood.") }
        return link
    }
    func phones() async throws -> [Phone] { try await owner.get("/api/phones") }
}
#endif
