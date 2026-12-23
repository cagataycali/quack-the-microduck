import XCTest

/// What a reviewer at Apple does with the code in our notes: pair with a dashboard on the internet, see the duck, drive it.
///   TEST_RUNNER_QUACK_LINK='quack://pair?…' TEST_RUNNER_QUACK_KEY=<another key for that dashboard> scripts/taps.sh PairTests
final class PairTests: AppCase {
    func testPairDriveAndForget() async throws {
        guard let link = env("QUACK_LINK"), let key = env("QUACK_KEY"),
              let address = URLComponents(string: link)?.queryItems?.first(where: { $0.name == "url" })?.value else { throw XCTSkip("No pairing link given") }
        let there = Server(address, key: key)
        app.launchArguments = ["-demo", "NO", "-onboarding", link]; app.launch()
        keep("1 asks")
        see(app.buttons["Pair"].firstMatch, 15).tap()
        see(text("Paired with"), 20); keep("2 paired")
        // The pages after pairing are all optional; walk through them as they come.
        for _ in 0..<4 where !app.tabBars.firstMatch.exists {
            for name in ["Continue", "Not now", "Done"] where app.buttons[name].firstMatch.isHittable { app.buttons[name].firstMatch.tap(); break }
            try await wait(1.2)
        }
        see(app.tabBars.firstMatch, 10); try await wait(3); keep("3 the duck")
        try tab("Drive")
        let walk = app.otherElements["Walk"].firstMatch
        see(walk, 15); try await wait(2)
        let hand = fingers(.push(middle(walk), to: middle(walk, down: -60), for: 3))
        try await eventually("the duck on the internet walks", within: 4) { try await there.state().driving }
        try await hand.value; keep("4 drove")
        try await eventually("it stops when the finger is gone", within: 2) { try await !there.state().driving }
        for (name, tab) in [("5 map", "Map"), ("6 talk", "Talk"), ("7 flock", "Flock")] { try self.tab(tab); try await wait(2.5); keep(name) }
        // Leaves the simulator as it was.
        app.launchArguments = ["-demo", "NO", "-screen", "settings"]; app.launch()
        see(app.buttons.matching(NSPredicate(format: "label CONTAINS 'Duck' AND label CONTAINS 'onnected'")).firstMatch, 12).tap()
        for _ in 0..<4 where !button("Forget").isHittable { app.swipeUp(); try await wait(0.5) }
        see(button("Forget"), 8).tap(); try await wait(0.8)
        let sure = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Forget'")).allElementsBoundByIndex.last { $0.isHittable }
        sure?.tap()
        see(button("Scan the dashboard"), 10); keep("8 forgotten")
    }
    private func keep(_ name: String) {
        let picture = XCTAttachment(screenshot: app.screenshot()); picture.name = name; picture.lifetime = .keepAlways; add(picture)
    }
}
