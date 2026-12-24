import XCTest

/// The Duck tab: favourites, the two pictures, choosing ducks, and the ask bar.
final class HomeTests: AppCase {
    private func open(_ more: String...) throws {
        start(at: "duck", more)
        try need(app.buttons["Edit favourites"].firstMatch)
    }

    /// Favourites are shared with Drive, so the change must arrive there too.
    func testFavourites() async throws {
        try open()
        try tap("Edit favourites"); try need(app.navigationBars["Favourites"].firstMatch)
        let laugh = try need(app.buttons["Laugh"].firstMatch), had = laugh.isSelected
        laugh.tap()
        try await eventually("the tick changed") { laugh.isSelected != had }
        try tap("Done")
        try await eventually("the page shows the change") { self.app.buttons["Laugh"].firstMatch.exists != had }
        if had { return }
        // The row scrolls sideways, and the newest one is at its end.
        let row = app.scrollViews["Favourites"].firstMatch, mine = row.buttons["Laugh"].firstMatch
        for _ in 0..<6 where !mine.isHittable { row.swipeLeft() }
        mine.tap()
        try await eventually("it laughs") { try await self.sim.state().text("control.effect") == "laugh" }
        try tap("Stop all ducks")
        try tab("Drive"); try need(app.scrollViews["Favourites"].firstMatch.buttons["Laugh"].firstMatch)
        try tab("Duck"); try tap("Edit favourites"); try tap("Laugh"); try tap("Done")
        try await eventually("it is gone again") { !self.app.buttons["Laugh"].firstMatch.exists }
    }
    /// An agent's suggestions from another test would take the place of the usual ones.
    override func setUp() async throws { try await super.setUp(); try? await sim.call("DELETE", "chips?duck=duck") }
    /// The small picture goes where it is dragged, and stays there after a new start.
    func testDragTheSmallPicture() async throws {
        try open(); try await known(); try await wait(0.7)
        let small = app.buttons["Camera"].firstMatch; try need(small)
        let page = app.frame
        for (name, to) in [("top left", CGPoint(x: 60, y: 160)), ("bottom right", CGPoint(x: page.width - 60, y: 430))] {
            try await fingers(.push(middle(small), to: to, for: 0.6)).value
            try await eventually("it is at the \(name)") { abs(small.frame.midX - to.x) < 40 }
            // It still swings into its corner then, and a finger would miss it.
            try await wait(0.8)
        }
        try await fingers(.push(middle(small), to: CGPoint(x: 60, y: 160), for: 0.6)).value
        try await wait(1); start(at: "duck")
        try need(small)
        XCTAssertLessThan(small.frame.midX, page.midX, "The corner is remembered")
        try await fingers(.push(middle(small), to: CGPoint(x: page.width - 60, y: 430), for: 0.6)).value
    }
    /// A simulated duck has no camera, so a tap says so and swaps nothing.
    func testSmallPictureWithoutACamera() async throws {
        try open()
        try tap("Camera"); try need(text("A simulated duck has no camera"))
    }
    func testSwapCameraAndTwin() async throws {
        start(on: robot, at: "duck", ["-lastDuck", "duck", "-homeSide", "twin"])
        let camera = app.buttons["Show the camera large"].firstMatch; try need(camera, 15)
        try await wait(1); camera.tap()
        let twin = app.buttons["Show Duck in 3D large"].firstMatch; try need(twin)
        twin.tap(); try need(camera)
    }
    func testPinchAndTurnTheTwin() async throws {
        try open()
        let twin = app.images["Duck in 3D"].firstMatch; try need(twin)
        let before = twin.screenshot().pngRepresentation
        twin.pinch(withScale: 1.8, velocity: 2)
        try await fingers(.push(middle(twin, right: -80), to: middle(twin, right: 80), for: 0.7)).value
        try await wait(0.6)
        XCTAssertNotEqual(before, twin.screenshot().pngRepresentation, "The picture turned")
        app.swipeUp(); try need(app.staticTexts["Agents"].firstMatch)
        XCTAssertTrue(app.staticTexts["Agents"].firstMatch.isHittable, "The page still scrolls")
    }
    func testChooseADuckAndAllDucks() async throws {
        let id = try await second()
        try await free { try await self.remove(id) } after: {
            // With two ducks the page opens with all of them, unless one was looked at last.
            try self.open("-lastDuck", "duck")
            self.button("Duck,").tap(); try self.tap("All ducks")
            try self.need(self.app.buttons["Duck takes part"].firstMatch)
            self.app.buttons["Duck takes part"].firstMatch.tap()
            try self.need(self.app.buttons["Duck is left out"].firstMatch).tap()
            try self.need(self.app.buttons["Duck takes part"].firstMatch)
            self.button("All ducks").tap()
            self.app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Puddle'")).firstMatch.tap()
            try self.need(self.app.buttons["Edit favourites"].firstMatch)
            try await self.eventually("Puddle is shown") { self.button("Puddle,").exists }
        }
    }
    func testAskAndSuggestions() async throws {
        try open()
        try tap("Battery?")
        try need(text("Battery 86%"), 10)
        app.buttons["Hide"].firstMatch.tap()
        try await eventually("the answer is put away") { !self.text("Battery 86%").exists }
        let field = app.textFields["Ask Duck…"].firstMatch.exists ? app.textFields["Ask Duck…"].firstMatch : app.textViews["Ask Duck…"].firstMatch
        try need(field).tap(); field.typeText("look left")
        XCTAssertLessThan(field.frame.maxY, app.keyboards.firstMatch.frame.minY + 1, "The keyboard does not cover the field")
        try tap("Send")
        try await eventually("the duck looks left") { try await self.sim.state().looksAside > 5 }
        let answer = app.buttons.matching(NSPredicate(format: "label CONTAINS[c] 'look'")).firstMatch
        try need(answer)
    }
    /// Motion is switched on the picture itself. A real duck asks before it may move.
    func testMotionOnThePicture() async throws {
        demo(at: "duck", ["-lastDuck", "biscuit", "-homeSide", "twin"])
        try need(app.buttons["Switch motion on"].firstMatch, 15).tap()
        try need(app.navigationBars["Switch motion on?"].firstMatch)
        app.buttons["Cancel"].firstMatch.tap()
        try await wait(1); XCTAssertTrue(app.buttons["Switch motion on"].firstMatch.exists, "Cancel leaves it off")
        demo(at: "duck", ["-lastDuck", "biscuit", "-homeSide", "twin", "-demoScene", "armed"])
        let mood = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Biscuit: '")).firstMatch
        try need(mood, 15).tap(); try need(app.buttons["Switch motion off"].firstMatch).tap()
        try need(app.buttons["Switch motion on"].firstMatch)
    }
    /// Picture, favourites and agents fit on one screen, above the ask bar.
    func testEverythingFitsOnOneScreen() async throws {
        try open()
        let thinker = app.switches["Thinker"].firstMatch; try need(thinker)
        XCTAssertTrue(thinker.isHittable); XCTAssertLessThan(thinker.frame.maxY, app.buttons["Battery?"].firstMatch.frame.minY)
    }
    func testWaysOut() async throws {
        try open()
        try tap("Telemetry"); try need(app.navigationBars.buttons.firstMatch); try await wait(0.5); back()
        try need(app.buttons["Edit favourites"].firstMatch)
        try tap("Settings"); try need(app.navigationBars["Settings"].firstMatch); back()
        try need(app.buttons["Edit favourites"].firstMatch)
        app.swipeUp(); try tap("All agents"); try need(app.navigationBars["Agents"].firstMatch)
    }
}
