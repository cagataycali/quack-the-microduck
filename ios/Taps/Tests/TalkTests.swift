import XCTest

/// The conversation: sending, answers, cards, pictures, older lines, and the ways to the calls.
final class TalkTests: AppCase {
    private var field: XCUIElement { app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH 'Ask ' AND (elementType == 49 OR elementType == 52)")).firstMatch }
    private func open(_ more: String...) throws { start(at: "talk", more); try need(field) }
    private func say(_ words: String) throws { try need(field).tap(); field.typeText(words); try tap("Send") }

    func testSendAndToolCard() async throws {
        try open()
        try say("Battery?")
        try need(text("Battery 86%"), 10)
        let rows = try await sim.call("GET", "chat/history")["rows"] as? [[String: Any]] ?? []
        XCTAssertTrue(rows.contains { "\($0)".contains("Battery?") }, "The dashboard has the message")
        let card = app.buttons.matching(NSPredicate(format: "label CONTAINS 'Duck status'")).firstMatch
        try need(card).tap()
        try need(app.staticTexts["Result"].firstMatch)
        card.tap()
        try await eventually("the card folds up") { !self.app.staticTexts["Result"].firstMatch.exists }
    }
    func testStreamedAnswerAndKeyboard() async throws {
        try open()
        field.tap()
        try await eventually("the keyboard is up") { self.app.keyboards.firstMatch.exists }
        try await wait(0.6)
        XCTAssertLessThanOrEqual(field.frame.maxY, app.keyboards.firstMatch.frame.minY + 1, "The keyboard does not cover the field")
        field.typeText("tell me something"); try tap("Send")
        try need(text("Start with a duck's name"), 10)
        XCTAssertTrue(text("Start with a duck's name").isHittable, "The newest line is in sight")
    }
    /// A long command keeps the answer open; ending the answer brings the send button back.
    func testEndAnAnswer() async throws {
        try open()
        try say("wait 8, look left")
        try need(app.buttons["End the answer"].firstMatch).tap()
        try await eventually("it stopped answering") { !self.app.buttons["End the answer"].firstMatch.exists }
        try say("Battery?"); try need(text("Battery 86%"), 10)
    }
    func testCopy() async throws {
        try open()
        try say("Battery?")
        let words = try need(text("Battery 86%"), 10)
        words.press(forDuration: 0.9); try need(app.buttons["Copy"].firstMatch); try need(app.buttons["Remember this"].firstMatch)
        try tap("Remember this"); try need(text("Saved as a note"))
        let notes = try await sim.call("GET", "agents")["notes"] as? [[String: Any]] ?? []
        XCTAssertFalse(notes.isEmpty, "The dashboard keeps the note")
        for note in notes { if let id = note["id"] { try await sim.call("DELETE", "notes/\(id)") } }
    }
    func testFilterAndLog() async throws {
        try open()
        try say("Battery?"); try need(text("Battery 86%"), 10)
        app.navigationBars.buttons["Show"].firstMatch.tap(); try tap("Telegram")
        try need(text("Nothing from Telegram yet")); try tap("Show everything")
        try need(text("Battery 86%"))
        app.navigationBars.buttons["Show"].firstMatch.tap(); try tap("Activity log")
        try need(app.navigationBars.buttons.firstMatch); try await wait(0.8); back()
        try need(field)
    }
    func testOlderMessages() async throws {
        for i in 1...45 { try await sim.call("POST", "chat", ["message": "hello number \(i)", "peer": "", "picture": false]) }
        try open()
        let last = text("hello number 45"); try need(last, 12)
        for _ in 0..<14 where !text("hello number 3").exists { app.swipeDown(velocity: .fast) }
        try need(text("hello number 3"))
        try need(app.buttons["Latest message"].firstMatch).tap()
        try await eventually("the newest line is in sight") { last.exists && last.isHittable }
    }
    func testPicture() async throws {
        start(on: robot, at: "talk"); try need(field, 12)
        try say("take a photo")
        let picture = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Picture:'")).firstMatch
        if !picture.waitForExistence(timeout: 12) { throw XCTSkip("This dashboard's local agent sends no pictures") }
        picture.tap()
        let large = app.images.matching(NSPredicate(format: "label != ''")).firstMatch; try need(large)
        large.doubleTap(); try await wait(0.6); large.pinch(withScale: 0.4, velocity: -2)
        try need(app.buttons["Stop all ducks"].firstMatch)
        try tap("Close"); try need(field)
    }
    /// Without starting a call.
    func testWaysToVoiceLiveAgents() async throws {
        try open()
        for way in ["Voice", "Live", "Agents"] {
            try tap(way); try await wait(1)
            XCTAssertFalse(field.exists && field.isHittable, "\(way) opened")
            back(); try need(field)
        }
    }
}
