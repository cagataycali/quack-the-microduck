import XCTest

/// What somebody does who has no robot and has never seen the app: Apple's reviewer. Everything in the demo flock.
final class ReviewTests: AppCase {
    private let tabs = ["Duck", "Drive", "Map", "Talk", "Flock"]
    private let phone = XCUIApplication(bundleIdentifier: "com.apple.springboard")

    override func setUp() async throws { try await super.setUp(); executionTimeAllowance = 840; Fingers.dontWaitForStillness() }

    /// The very first start, with nothing saved.
    private func first() throws {
        app.launchArguments = ["-fresh", "YES"]; app.launch()
        try need(app.buttons["Try the demo flock"].firstMatch, 15)
    }
    private func keep(_ name: String) { let shot = XCTAttachment(screenshot: app.screenshot()); shot.name = name; shot.lifetime = .keepAlways; add(shot) }

    func testFirstStart() async throws {
        try first(); keep("first start")
        try tap("Use a pairing link"); try need(app.navigationBars["Pairing link"].firstMatch); keep("pairing link"); try tap("Cancel")
        try await wait(0.6)
        try tap("Try the demo flock")
        try need(app.buttons["Stop all ducks"].firstMatch, 15)
        for name in tabs { try tab(name); try await wait(1.5); XCTAssertEqual(app.state, .runningForeground); keep("tab \(name)"); try tap("Stop all ducks") }
        XCUIDevice.shared.press(.home); try await wait(3); app.activate()
        try need(app.buttons["Stop all ducks"].firstMatch); keep("back from the background")
        app.terminate(); app.launchArguments = []; app.launch()
        try need(app.buttons["Stop all ducks"].firstMatch, 15)
    }
    /// The reviewer says no to the camera and the microphone. Each place says what is missing and leads on.
    func testRefusePermissions() async throws {
        app.resetAuthorizationStatus(for: .camera); app.resetAuthorizationStatus(for: .microphone)
        try first()
        try tap("Scan the dashboard's code"); refuse(); try await wait(1); keep("scan, refused")
        XCTAssertTrue(app.buttons["Use the link instead"].firstMatch.exists)
        try tap("Close"); try tap("Try the demo flock"); try need(app.buttons["Stop all ducks"].firstMatch, 15)
        for (screen, start) in [("call", "Call"), ("live", "Start")] {
            demo(at: screen); try await wait(3); keep("\(screen) before")
            let go = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", start)).firstMatch
            if go.exists, go.isHittable { go.tap(); refuse(); try await wait(2); keep("\(screen), refused") }
            XCTAssertEqual(app.state, .runningForeground, screen)
            XCTAssertTrue(app.buttons["Stop all ducks"].firstMatch.exists || app.navigationBars.firstMatch.exists, screen)
        }
    }
    private func refuse() {
        for _ in 0..<3 {
            let no = phone.alerts.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Don'")).firstMatch
            guard no.waitForExistence(timeout: 4) else { return }
            no.tap()
        }
    }

    // One test for each tab, so that each stays short and its story is easy to read.
    func testEveryButtonOnDuck() async throws { try await everyButton("duck") }
    func testEveryButtonOnDrive() async throws { try await everyButton("drive") }
    func testEveryButtonOnMap() async throws { try await everyButton("map") }
    func testEveryButtonOnTalk() async throws { try await everyButton("talk") }
    func testEveryButtonOnFlock() async throws { try await everyButton("flock") }
    func testEveryButtonInSettings() async throws { try await everyButton("settings") }

    /// A button as a person sees it: its name, and where it is after scrolling down so many times.
    private struct Press: Hashable { var name: String, page: Int, at: CGPoint, on: Bool
        // A battery or a speed in the name changes all the time.
        private var words: String { name.filter { !$0.isNumber } }
        static func == (a: Press, b: Press) -> Bool { a.words == b.words }
        func hash(into h: inout Hasher) { h.combine(words) }
    }
    /// Presses every button of a screen, also those further down. The app must live, and something must change.
    private func everyButton(_ screen: String) async throws {
        func open(_ page: Int = 0) async throws {
            demo(at: screen); try need(app.buttons["Stop all ducks"].firstMatch, 15); try await wait(1.5)
            for _ in 0..<page { scroll(); try await wait(0.5) }
        }
        try await open(); keep("\(screen)")
        var all: [Press] = []
        for page in 0..<5 {
            let new = try presses(page).filter { !all.contains($0) }
            if page > 0, new.isEmpty { break }
            all += new; scroll(); try await wait(0.7)
        }
        XCTAssertGreaterThan(all.count, 1, "\(screen) is empty")
        for press in all {
            try await open(press.page)
            guard let now = try presses(press.page).first(where: { $0 == press }) else { print("REVIEW \(screen): “\(press.name)” is gone"); continue }
            guard now.on else { print("REVIEW \(screen): “\(press.name)” is switched off"); keep("off: \(press.name)"); continue }
            let before = looks()
            app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: now.at.x, dy: now.at.y)).tap()
            var changed = false
            for _ in 0..<8 where !changed { try await wait(0.25); changed = app.state != .runningForeground || looks() != before }
            try await wait(0.5); keep(press.name)
            if app.state != .runningForeground {
                // A link to a web page leaves on purpose; a crash does not leave anything running.
                XCTAssertNotEqual(app.state, .notRunning, "\(screen): “\(press.name)” ended the app")
                print("REVIEW \(screen): “\(press.name)” leaves the app")
            } else { print("REVIEW \(screen): “\(press.name)” \(changed ? "answers" : "CHANGES NOTHING")") }
        }
    }
    private func scroll() { app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.7)).press(forDuration: 0.02, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.25))) }
    /// The buttons in the free part of the screen, between the clock and the bar with Stop, and Stop itself.
    private func presses(_ page: Int) throws -> [Press] {
        var found: [Press] = [], bar = CGFloat.infinity
        let all = try app.snapshot(), whole = all.frame
        func walk(_ one: XCUIElementSnapshot) {
            if [.button, .switch, .popUpButton, .link].contains(one.elementType), !one.label.isEmpty, one.frame.width > 1 {
                if one.label == "Stop all ducks" { bar = min(bar, one.frame.minY - 6) }
                found.append(Press(name: one.label, page: page, at: CGPoint(x: one.elementType == .switch ? one.frame.maxX - 40 : one.frame.midX, y: one.frame.midY), on: one.isEnabled))
            }
            one.children.forEach(walk)
        }
        walk(all)
        var once = Set<Press>()
        return found.filter { whole.contains($0.at) && !tabs.contains($0.name) && ($0.name == "Stop all ducks" || $0.at.y < bar && $0.at.y > 50) && once.insert($0).inserted }
    }
    /// The words and states on the screen, without numbers, because the ducks never stand still.
    private func looks() -> [String] {
        guard let all = try? app.snapshot() else { return [] }
        var found: [String] = []
        func walk(_ one: XCUIElementSnapshot) {
            let words = "\(one.elementType.rawValue) \(one.label) \(one.value.map { "\($0)" } ?? "") \(one.isSelected) \(one.isEnabled)"
            // Numbers change by themselves. A switch tells on and off with one, though.
            let turned = one.elementType == .switch ? (one.value as? String == "1" ? " on" : " off") : ""
            found.append(words.filter { !$0.isNumber } + turned); one.children.forEach(walk)
        }
        walk(all); return found.sorted()
    }

    /// Upright and sideways: Stop stays in reach, and no main screen is empty.
    func testBothWaysUp() async throws {
        for screen in ["duck", "drive", "map", "talk", "flock", "settings", "care", "moves", "runs", "agents", "call", "live", "friends"] {
            demo(at: screen); try await wait(2.5); keep("\(screen) upright")
            XCUIDevice.shared.orientation = .landscapeLeft; try await wait(1.5); keep("\(screen) sideways")
            XCTAssertEqual(app.state, .runningForeground, screen)
            XCTAssertGreaterThan(app.buttons.count, 2, "\(screen) is empty")
            XCUIDevice.shared.orientation = .portrait; try await wait(0.5)
        }
    }
}
