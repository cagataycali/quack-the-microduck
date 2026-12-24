import XCTest

/// Every way into the app, and what happens when it is left, turned, or loses its dashboard.
final class WaysInTests: AppCase {
    private let screens = ["drive": "Walk", "map": "Wander", "telemetry": "", "call": "", "live": "", "agents": "", "care": "", "moves": "", "runs": "", "friends": "", "settings": "", "siri": "", "talk": "Voice", "flock": "Add a duck", "duck": "Edit favourites"]

    func testLinks() async throws {
        start(at: "duck"); try need(app.buttons["Edit favourites"].firstMatch)
        for name in ["drive", "map", "telemetry", "agents", "care", "moves", "runs", "friends", "settings", "siri", "talk", "flock", "duck"] {
            app.open(URL(string: "quack://open/\(name)")!)
            try await wait(1.2)
            XCTAssertEqual(app.state, .runningForeground, "\(name) runs")
            if let sign = screens[name], !sign.isEmpty { try need(app.descendants(matching: .any)[sign].firstMatch) }
            else { XCTAssertTrue(app.navigationBars.matching(NSPredicate(format: "identifier CONTAINS[c] %@", name)).firstMatch.waitForExistence(timeout: 5), "\(name) opened") }
        }
        app.open(URL(string: "quack://duck/duck/drive")!); try need(app.otherElements["Walk"].firstMatch)
        app.open(URL(string: "quack://open/nonsense")!); try await wait(0.6); XCTAssertEqual(app.state, .runningForeground)
    }
    func testColdStartOnEachTab() async throws {
        for (name, sign) in [("duck", "Edit favourites"), ("drive", "Walk"), ("map", "Wander"), ("talk", "Voice"), ("flock", "Add a duck")] {
            start(at: name); try need(app.descendants(matching: .any)[sign].firstMatch, 12)
        }
    }
    func testBackgroundAndBack() async throws {
        for name in ["duck", "drive", "map"] {
            start(at: name); try need(button("Duck,"))
            XCUIDevice.shared.press(.home); try await wait(3); app.activate()
            try await eventually("\(name): the link is back") { self.app.staticTexts["Stand"].firstMatch.exists || self.text("Stand").exists || !self.text("Connecting").exists }
            try need(button("Duck,"))
        }
    }
    func testTurnThePhone() async throws {
        for name in ["duck", "drive", "map", "talk", "flock"] {
            start(at: name); try await wait(1.5)
            XCUIDevice.shared.orientation = .landscapeLeft
            try await eventually("\(name) lies") { self.app.frame.width > self.app.frame.height }
            try need(app.buttons["Stop all ducks"].firstMatch)
            XCTAssertTrue(app.buttons["Stop all ducks"].firstMatch.isHittable, "\(name): Stop is in reach")
            picture("\(name) sideways")
            XCUIDevice.shared.orientation = .portrait
            try await eventually("\(name) stands") { self.app.frame.width < self.app.frame.height }
        }
    }
    /// The dashboard goes away for ten seconds. Nothing may pretend to be live meanwhile, and everything comes back by itself.
    func testLoseTheDashboard() async throws {
        start(at: "duck"); try need(app.buttons["Edit favourites"].firstMatch); try await wait(1)
        try await pause(true)
        do { try await eventually("it says so", within: 20) { self.text("not live").exists || self.text("Out of reach").exists || self.text("Connecting").exists } } catch { try? await pause(false); throw error }
        try await pause(false)
        try await eventually("it is live again", within: 25) { !self.text("not live").exists && !self.text("Out of reach").exists && !self.text("Connecting").exists }
        try tap("Curious")
        XCTAssertFalse(text("Out of reach").exists)
    }
    /// scripts/taps.sh listens here: it can stop and wake the dashboard's process, which a test inside the simulator cannot.
    private func pause(_ on: Bool) async throws {
        guard let hand = env("QUACK_HAND") else { throw XCTSkip("Runs from scripts/taps.sh") }
        let (_, answer) = try await URLSession.shared.data(from: URL(string: hand + (on ? "/pause" : "/wake"))!)
        XCTAssertEqual((answer as? HTTPURLResponse)?.statusCode, 200)
    }
    func picture(_ name: String) { let shot = XCTAttachment(screenshot: app.screenshot()); shot.name = name; shot.lifetime = .keepAlways; add(shot) }
}
