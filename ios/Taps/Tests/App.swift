import XCTest

/// The app as a finger sees it, started against a real dashboard. `scripts/taps.sh` names the dashboards.
@MainActor class AppCase: XCTestCase {
    let app = XCUIApplication(bundleIdentifier: "technology.tiny.quack")
    /// The real server with a simulated duck.
    let sim = Server(env("QUACK_SIM") ?? "http://127.0.0.1:8123", key: env("QUACK_KEY") ?? "")
    /// The real server with a pretend real duck.
    let robot = Server(env("QUACK_ROBOT") ?? "http://127.0.0.1:8124", key: "fake-robot-key")

    // Ending a test at its first failure hangs when the test is asynchronous, so the helpers throw `Enough` instead.
    override func setUp() async throws { continueAfterFailure = true }
    override func tearDown() async throws {
        XCUIDevice.shared.orientation = .portrait
        try? await sim.stop()
    }

    /// Starts the app fresh. `at` names a screen, as in the app's `-screen`.
    func start(on server: Server? = nil, at screen: String? = nil, _ more: [String] = []) {
        let server = server ?? sim
        run(["-demo", "NO", "-dashboard", server.url.absoluteString] + (server.key.isEmpty ? [] : ["-token", server.key]) + (screen.map { ["-screen", $0] } ?? []) + more)
    }
    func demo(at screen: String? = nil, _ more: [String] = []) { run(["-demo", "YES"] + (screen.map { ["-screen", $0] } ?? []) + more) }
    /// A second simulated duck, for what needs two.
    func second(_ name: String = "Puddle") async throws -> String {
        try await sim.call("POST", "ducks", ["name": name, "color": "sky", "mode": "sim"])
        let ducks = try await sim.call("GET", "ducks")["ducks"] as? [[String: Any]] ?? []
        guard let id = ducks.first(where: { $0["name"] as? String == name })?["id"] as? String else { throw Server.Refused(description: "No second duck") }
        return id
    }
    func remove(_ duck: String) async throws { try await sim.call("DELETE", "ducks/\(duck)") }
    /// Does a job, and cleans up after it however it ends.
    func free(_ clean: @escaping () async throws -> Void, after job: () async throws -> Void) async throws {
        do { try await job() } catch { try? await clean(); throw error }
        try? await clean()
    }
    private func run(_ arguments: [String]) { app.launchArguments = arguments; app.launch() }
}
func env(_ name: String) -> String? { ProcessInfo.processInfo.environment[name].flatMap { $0.isEmpty ? nil : $0 } }

/// Thrown after a failure that was already told, when going on makes no sense.
struct Enough: Error {}

/// The dashboard's own answers, so that a test can tell what really happened from what the screen says.
struct Server: Sendable {
    var url: URL, key: String
    init(_ url: String, key: String = "") { self.url = URL(string: url)!; self.key = key }
    struct Refused: Error, CustomStringConvertible { var description: String }

    @discardableResult func call(_ method: String = "GET", _ path: String, _ body: [String: Any]? = nil) async throws -> [String: Any] {
        var ask = URLRequest(url: URL(string: url.absoluteString + "/api/" + path)!, timeoutInterval: 10)
        ask.httpMethod = method
        if key.isEmpty { ask.setValue(url.absoluteString, forHTTPHeaderField: "Origin") } else { ask.setValue("Bearer \(key)", forHTTPHeaderField: "Authorization") }
        if let body { ask.httpBody = try JSONSerialization.data(withJSONObject: body); ask.setValue("application/json", forHTTPHeaderField: "Content-Type") }
        let (data, answer) = try await URLSession.shared.data(for: ask)
        let code = (answer as? HTTPURLResponse)?.statusCode ?? 0
        guard code < 400 else { throw Refused(description: "\(method) \(path): \(code) \(String(decoding: data.prefix(300), as: UTF8.self))") }
        return (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] ?? [:]
    }
    func state(_ duck: String = "") async throws -> State { State(all: try await call("GET", "state" + (duck.isEmpty ? "" : "?duck=\(duck)"))) }
    func stop() async throws { try await call("POST", "control/stop", ["ducks": [String](), "source": "button", "release": false]) }

    struct State {
        var all: [String: Any]
        func at(_ path: String) -> Any? { path.split(separator: ".").reduce(all as Any?) { ($0 as? [String: Any])?[String($1)] } }
        func bool(_ path: String) -> Bool { at(path) as? Bool ?? false }
        func text(_ path: String) -> String { at(path) as? String ?? "" }
        func numbers(_ path: String) -> [Double] { at(path) as? [Double] ?? [] }
        /// How far the head is turned at most, in degrees.
        var looksAside: Double { (numbers("head").map(abs).max() ?? 0) * 180 / .pi }
        var driving: Bool { bool("control.driving") }
        var walks: Bool { numbers("move.applied").contains { abs($0) > 0.01 } }
    }
}
