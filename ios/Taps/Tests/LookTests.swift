import XCTest

/// Not a test: prints what a screen offers. `LOOK=drive scripts/taps.sh LookTests`
final class LookTests: AppCase {
    func testLook() async throws {
        guard let screen = env("LOOK") else { throw XCTSkip("LOOK names a screen") }
        let more = (env("LOOK_ARGS") ?? "").split(separator: " ").map(String.init)
        if env("LOOK_ON") == "demo" { demo(at: screen, more) } else { start(on: env("LOOK_ON") == "robot" ? robot : sim, at: screen, more) }
        try await Task.sleep(for: .seconds(4))
        print("TREE\n" + app.debugDescription + "\nEND")
        let shot = XCTAttachment(screenshot: app.screenshot()); shot.lifetime = .keepAlways; add(shot)
    }
}
