import XCTest

/// The suggestions above the ask bar, set by an agent while the app is open.
@MainActor final class SuggestionTests: AppCase {
    private func suggest(_ words: String) async throws { try await sim.call("POST", "chat/stream", ["message": "suggest " + words]) }
    private func chip(_ name: String) -> XCUIElement { app.buttons[name].firstMatch }
    override func tearDown() async throws { keep("End"); try await super.tearDown() }
    private func open(at screen: String = "duck") async throws {
        try? await sim.call("DELETE", "chips?duck=duck")
        start(at: screen)
        try need(chip("Find moves hop"), 20)
    }
    func testNewOnesComeAndTheFullWordsShow() async throws {
        try await open()
        try await suggest("Go home = Walk back to your charger and rest there | Tell me about everything that you have seen in the whole house | Rest")
        try need(chip("Go home"))
        XCTAssertFalse(chip("Find moves hop").exists)
        XCTAssertLessThan(try need(button("Tell me about")).frame.width, 340, "A long one is cut")
        keep("Suggestions")
        try await wait(0.6)
        chip("Go home").tap()
        try need(text("Walk back to your charger and rest there"), 10)
        try need(text("I know short commands"), 10)
        try need(button("Tell me about"))
        XCTAssertFalse(chip("Go home").exists, "Used up")
        keep("Sent words")
    }
    func testNeverUnderAFinger() async throws {
        try await open()
        try await suggest("First one | Second one")
        let first = try need(chip("First one")), second = try need(chip("Second one"))
        try await wait(0.6)
        // Between two of them, where holding opens no menu.
        let at = CGPoint(x: (first.frame.maxX + second.frame.minX) / 2, y: first.frame.midY), height = first.frame.minY
        let finger = fingers(.hold(at, for: 5))
        try await wait(1)
        try await suggest("Another one | And one more")
        try await wait(1.5)
        XCTAssertTrue(first.exists && !chip("Another one").exists, "They stay while the finger is there")
        try await finger.value
        try need(chip("Another one"))
        XCTAssertFalse(first.exists)
        XCTAssertEqual(chip("Another one").frame.minY, height, accuracy: 1, "The bar does not jump")
        XCTAssertFalse(text("I know short commands").exists, "A finger that rests sends nothing")
    }
    func testChangeFirstAndClear() async throws {
        try await open()
        try await suggest("Go home = Walk back to your charger | Rest")
        try need(chip("Go home")).press(forDuration: 1)
        try need(chip("Edit first"))
        XCTAssertTrue(text("Walk back to your charger").exists, "The menu tells the full words")
        keep("Menu")
        try await suggest("Something else")
        try await wait(1)
        try need(chip("Edit first")).tap()
        let field = app.textViews["Ask Duck…"].firstMatch.exists ? app.textViews["Ask Duck…"].firstMatch : app.textFields["Ask Duck…"].firstMatch
        try await eventually("the words are in the field") { field.value as? String == "Walk back to your charger" }
        field.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 30))
        try need(chip("Something else")).press(forDuration: 1)
        try tap("Clear suggestions")
        try need(chip("Find moves hop"))
    }
    private func keep(_ name: String) {
        let picture = XCTAttachment(screenshot: app.screenshot())
        picture.name = name; picture.lifetime = .keepAlways
        add(picture)
    }
}
