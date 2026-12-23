import XCTest

/// Begins like a new person, with the demo flock, and opens every screen again and again. It needs no debug launch
/// argument, so it also checks the Release build: `CONFIG=Release scripts/build.sh`, then
/// `CONFIG=Release ROUNDS=5 scripts/taps.sh TourTests`. Watch the app's memory from outside meanwhile.
final class TourTests: AppCase {
    private let screens = ["duck", "telemetry", "drive", "map", "talk", "call", "live", "agents", "flock", "care", "moves", "runs", "friends", "settings", "siri"]

    func testTour() async throws {
        app.launch()
        let demo = app.buttons["Try the demo flock"].firstMatch
        if demo.waitForExistence(timeout: 5) {
            demo.tap()
            // The cards after it differ from time to time; all of them go on or can be skipped.
            for _ in 0..<12 where !app.tabBars.firstMatch.exists {
                for name in ["Skip", "Not now", "Continue", "Next", "Start", "Done", "Meet your ducks", "Let’s go"] {
                    let button = button(name)
                    if button.exists, button.isHittable { button.tap(); break }
                }
                try await wait(1)
            }
        }
        see(app.tabBars.buttons["Drive"].firstMatch, 10)
        for name in ["Drive", "Map", "Talk", "Flock", "Duck"] { try tab(name); try await wait(2.5); keep(name) }
        for round in 1...(env("ROUNDS").flatMap(Int.init) ?? 1) {
            for screen in screens {
                app.open(URL(string: "quack://open/\(screen)")!)
                try await wait(1.6)
                XCTAssertEqual(app.state, .runningForeground, "\(screen) in round \(round)")
                if round == 1 { keep("open " + screen) }
            }
            print("TOUR \(round)")
        }
        app.open(URL(string: "quack://open/duck")!)
        see(app.tabBars.buttons["Duck"].firstMatch)
    }
    private func keep(_ name: String) {
        let shot = XCTAttachment(screenshot: app.screenshot()); shot.name = name; shot.lifetime = .keepAlways
        add(shot)
    }
}
