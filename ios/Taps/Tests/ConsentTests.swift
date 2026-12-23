import XCTest

/// Nothing goes to an AI service before the person allowed it. The model is at an address that does not exist, so
/// nothing leaves this Mac after a yes either.
final class ConsentTests: AppCase {
    private var field: XCUIElement { app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH 'Ask ' AND (elementType == 49 OR elementType == 52)")).firstMatch }
    private func press(_ name: String) { let button = app.buttons[name].firstMatch; XCTAssertTrue(button.waitForExistence(timeout: 10), name); button.tap() }
    /// A tap in the middle of the row would miss the switch itself.
    private func press(_ toggle: XCUIElement) { let knob = toggle.switches.firstMatch; knob.exists ? knob.tap() : toggle.tap() }
    private func choose(_ agent: [String: Any]) async throws {
        let now = try await robot.call("GET", "config")
        try await robot.call("PUT", "config", ["personality": now["personality"] ?? "", "agent_gestures": now["agent_gestures"] ?? true, "agent": agent])
    }
    private func arrived(_ words: String) async throws -> Bool { "\(try await robot.call("GET", "chat/history"))".contains(words) }

    /// Every question names everybody who gets something. Nothing is allowed here, and nothing is sent.
    func testEveryQuestion() async throws {
        try await choose(["provider": "openai", "model": "gpt-6-sol", "api_key": "not-a-real-key"])
        try await choose(["provider": "anthropic", "model": "claude-sonnet-5-6", "api_key": "not-a-real-key"])
        try await robot.call("PUT", "agents/voice", ["provider": "gemini", "model": "", "voice": "", "api_key": "not-a-real-key"])
        addTeardownBlock { @MainActor in try? await self.choose(["provider": "local"]) }
        start(on: robot, at: "settings", ["-page", "privacy"])
        let all = [("Messages and notes", "Send your messages to Anthropic?"), ("Voice calls", "Send your voice to Google?"),
                   ("Live sessions", "Send your camera and voice to OpenAI?"), ("The Thinker", "Send what your duck sees to Anthropic?")]
        for (row, title) in all {
            let toggle = app.switches.matching(NSPredicate(format: "label CONTAINS %@", row)).firstMatch
            XCTAssertTrue(toggle.waitForExistence(timeout: 20), row)
            press(toggle)
            XCTAssertTrue(app.staticTexts[title].firstMatch.waitForExistence(timeout: 10), title)
            try await wait(0.8)
            let picture = XCTAttachment(screenshot: XCUIScreen.main.screenshot()); picture.name = row; picture.lifetime = .keepAlways; add(picture)
            XCTAssertTrue(app.buttons["Allow"].firstMatch.isHittable)
            press("Not now")
            try await eventually("\(row) stays off") { toggle.isHittable && toggle.value as? String == "0" }
        }
    }
    func testNotNowThenAllow() async throws {
        // An address of its own each time, because the app remembers a yes.
        let n = Int.random(in: 1000...9999), words = "Hello \(n)", question = app.staticTexts["Send your messages to m\(n).invalid?"].firstMatch
        try await choose(["provider": "compatible", "model": "tiny", "url": "https://m\(n).invalid/v1", "api_key": "not-a-real-key"])
        addTeardownBlock { @MainActor in try? await self.choose(["provider": "local"]) }
        start(on: robot, at: "talk")
        XCTAssertTrue(field.waitForExistence(timeout: 20)); field.tap(); field.typeText(words)
        press("Send")
        XCTAssertTrue(question.waitForExistence(timeout: 10), "It asks")
        press("Not now")
        try await eventually("the words are back where they were typed") { self.field.value as? String == words }
        let early = try await arrived(words); XCTAssertFalse(early, "Not now sends nothing")

        press("Send")
        XCTAssertTrue(question.waitForExistence(timeout: 10), "It asks again")
        press("Allow")
        try await eventually("the message arrives after a yes", within: 15) { try await self.arrived(words) }

        // Taken back in Settings, it asks once more.
        start(on: robot, at: "settings", ["-page", "privacy"])
        let toggle = app.switches.matching(NSPredicate(format: "label CONTAINS 'Messages and notes'")).firstMatch
        XCTAssertTrue(toggle.waitForExistence(timeout: 15))
        try await eventually("it is on") { toggle.value as? String == "1" }
        press(toggle)
        try await eventually("it is off") { toggle.value as? String == "0" }
    }
}
