import XCTest

/// One finger's way: where it is and when, in seconds from the start of the gesture.
struct Way {
    var stops: [(at: CGPoint, when: Double)]
    /// Touches, stays for a while, and lifts.
    static func hold(_ at: CGPoint, from: Double = 0, for long: Double) -> Way { Way(stops: [(at, from), (at, from + long)]) }
    static func tap(_ at: CGPoint, at when: Double) -> Way { hold(at, from: when, for: 0.08) }
    /// Touches at one place, slides to another in a quarter of a second and stays there.
    static func push(_ from: CGPoint, to: CGPoint, from start: Double = 0, for long: Double) -> Way {
        Way(stops: [(from, start), (from, start + 0.05)] + (1...5).map { i in
            let part = CGFloat(i) / 5
            return (CGPoint(x: from.x + (to.x - from.x) * part, y: from.y + (to.y - from.y) * part), start + 0.05 + 0.05 * Double(i))
        } + [(to, start + long)])
    }
    func then(_ to: CGPoint, at when: Double) -> Way { Way(stops: stops + [(to, when)]) }
}

extension AppCase {
    func middle(_ element: XCUIElement, right: CGFloat = 0, down: CGFloat = 0) -> CGPoint {
        CGPoint(x: element.frame.midX + right, y: element.frame.midY + down)
    }
    /// Moves several fingers at once. The test can look at the dashboard, or press something else, before they lift.
    func fingers(_ ways: Way...) -> Task<Void, Error> { play(ways) }
    func play(_ ways: [Way]) -> Task<Void, Error> {
        // The test system takes places on the upright screen, however the phone is held.
        let lies = XCUIDevice.shared.orientation, size = app.frame.size
        func upright(_ at: CGPoint) -> CGPoint {
            switch lies { case .landscapeLeft: CGPoint(x: size.height - at.y, y: at.x); case .landscapeRight: CGPoint(x: at.y, y: size.width - at.x); default: at }
        }
        let fingers = ways.map { way in
            let finger = Finger()
            finger.points = way.stops.map { NSValue(cgPoint: upright($0.at)) }; finger.times = way.stops.map { NSNumber(value: $0.when) }
            return finger
        }
        return Task { try await withCheckedThrowingContinuation { (done: CheckedContinuation<Void, Error>) in
            Fingers.play(fingers, orientation: .portrait) { if let error = $0 { done.resume(throwing: error) } else { done.resume() } }
        } }
    }
    func wait(_ seconds: Double) async throws { try await Task.sleep(for: .seconds(seconds)) }
    /// Waits for something to become true, on the screen or on the dashboard, and fails with the words given if it never does.
    func eventually(_ what: String, within seconds: Double = 6, file: StaticString = #filePath, line: UInt = #line, _ ok: () async throws -> Bool) async throws {
        let end = ContinuousClock.now + .seconds(seconds)
        repeat {
            if try await ok() { return }
            try await wait(0.1)
        } while ContinuousClock.now < end
        XCTFail("Never happened: \(what)", file: file, line: line); throw Enough()
    }
    /// A page is there before the app knows its duck, and changes once more then. The battery comes with the first state.
    func known(_ name: String = "Duck") async throws {
        let duck = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@ AND label CONTAINS '%'", name + ",")).firstMatch
        try await eventually("the app knows the duck", within: 15) { duck.exists }
    }
    /// The element, once it is there. Without it the test cannot go on and ends.
    @discardableResult func need(_ element: XCUIElement, _ seconds: Double = 8, file: StaticString = #filePath, line: UInt = #line) throws -> XCUIElement {
        if !element.waitForExistence(timeout: seconds) { XCTFail("Not on the screen: \(element)", file: file, line: line); throw Enough() }
        return element
    }
    /// The same for a test that goes on without it.
    @discardableResult func see(_ element: XCUIElement, _ seconds: Double = 8, file: StaticString = #filePath, line: UInt = #line) -> XCUIElement {
        XCTAssertTrue(element.waitForExistence(timeout: seconds), "Not on the screen: \(element)", file: file, line: line)
        return element
    }
    func tap(_ name: String, in kind: XCUIElementQuery? = nil, file: StaticString = #filePath, line: UInt = #line) throws {
        let button = try need((kind ?? app.buttons)[name].firstMatch, file: file, line: line)
        // A menu that still grows is not ready for a finger.
        let ready = XCTNSPredicateExpectation(predicate: NSPredicate(format: "hittable == true"), object: button)
        if !button.isHittable, XCTWaiter().wait(for: [ready], timeout: 3) != .completed { XCTFail("\(name) cannot be tapped", file: file, line: line); throw Enough() }
        button.tap()
    }
    /// Scrolled down, the tabs fold up into one button.
    func tab(_ name: String, file: StaticString = #filePath, line: UInt = #line) throws {
        for _ in 0..<3 where !tabButton(name).exists { app.swipeDown() }
        try need(tabButton(name), file: file, line: line).tap()
    }
    /// The tabs are below on an iPhone. An iPad has them at the top, and does not call them a tab bar.
    func tabButton(_ name: String) -> XCUIElement { (app.tabBars.firstMatch.exists ? app.tabBars.buttons[name] : app.buttons[name]).firstMatch }
    /// The way back in the navigation bar: always the first button in it.
    func back() { app.navigationBars.buttons["BackButton"].firstMatch.exists ? app.navigationBars.buttons["BackButton"].firstMatch.tap() : app.navigationBars.buttons.firstMatch.tap() }
    /// Buttons whose name starts so.
    func button(_ start: String) -> XCUIElement { app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", start)).firstMatch }
    func text(_ part: String) -> XCUIElement { app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", part)).firstMatch }
}

/// Writes down what the dashboard says about a duck while fingers move.
actor Watcher {
    struct Look: Sendable { var after: Double, driving: Bool, applied: [Double], online: Bool }
    private(set) var looks: [Look] = []
    private var job: Task<Void, Never>?
    func start(_ server: Server, _ duck: String = "") {
        let from = ContinuousClock.now
        job = Task.detached { [weak self] in
            while !Task.isCancelled {
                if let state = try? await server.state(duck) {
                    await self?.add(Look(after: (ContinuousClock.now - from) / .seconds(1), driving: state.driving, applied: state.numbers("move.applied"), online: state.bool("online")))
                }
                try? await Task.sleep(for: .milliseconds(40))
            }
        }
    }
    private func add(_ look: Look) { looks.append(look) }
    func stop() -> [Look] { job?.cancel(); return looks }
}
extension [Watcher.Look] {
    var drove: [Watcher.Look] { filter(\.driving) }
    /// When the last drive ended, in seconds since the start.
    var ended: Double { drove.last?.after ?? 0 }
    var story: String { map { "\(String(format: "%.2f", $0.after)) \($0.driving ? "drives" : "rests") \($0.applied.map { String(format: "%.2f", $0) }.joined(separator: ","))" }.joined(separator: "\n") }
}
