import XCTest

/// What VoiceOver and people with big text or weak eyes meet. Prints every finding of the system's own audit, one line each.
final class AccessTests: AppCase {
    /// Names that come from a picture and tell nobody anything.
    private let empty = ["", "Go Down", "Go Up", "Back", "Forward", "Image", "Button", "ellipsis", "chevron"]

    func testMainScreens() async throws { try await audit(["duck", "drive", "map", "talk", "flock"], on: sim) }
    func testMorePages() async throws { try await audit(["agents", "moves", "friends", "settings", "telemetry", "siri"], on: sim) }
    func testRobotPages() async throws { try await audit(["duck", "drive", "care", "runs"], on: robot) }

    /// Asking a button whether it can be tapped fails while a sideways list keeps it outside the screen.
    private func shown(_ button: XCUIElement) -> Bool {
        let at = button.frame
        return app.frame.contains(CGPoint(x: at.midX, y: at.midY)) && button.isHittable
    }
    private func audit(_ screens: [String], on server: Server) async throws {
        for screen in screens {
            start(on: server, at: screen); try need(app.buttons["Stop all ducks"].firstMatch, 12); try await wait(3)
            for button in app.buttons.allElementsBoundByIndex where shown(button) && button.label.trimmingCharacters(in: .whitespaces).isEmpty && button.buttons.count == 0 && button.frame.width > 1 {
                // SwiftUI wraps a menu's label in a second button without words; VoiceOver does not stop at it.
                let outer = app.buttons.allElementsBoundByIndex.contains { $0.frame == button.frame && !$0.label.isEmpty }
                XCTAssertTrue(outer, "\(screen): a button without a name at \(button.frame)")
            }
            for button in app.buttons.allElementsBoundByIndex where shown(button) && ["ellipsis", "xmark", "plus", "gearshape"].contains(button.label) { XCTFail("\(screen): a button is called \(button.label)") }
            var found = Set<String>()
            try app.performAccessibilityAudit(for: [.sufficientElementDescription, .hitRegion, .trait, .textClipped, .dynamicType]) { issue in
                let what = issue.element.map { "\($0.elementType.rawValue) “\($0.label)” \($0.frame.integral)" } ?? "?"
                found.insert("AUDIT \(screen): \(issue.compactDescription) \(what)"); return true
            }
            found.sorted().forEach { print($0) }
        }
    }
}
