import XCTest

/// Many ducks, their forms, the search, friends and settings.
final class FlockTests: AppCase {
    private func open(_ screen: String = "flock", _ more: String...) throws { start(at: screen, more); try need(app.navigationBars.firstMatch) }

    func testAddChangeAndRemoveADuck() async throws {
        try? await cleanUp()
        try open()
        try tap("Add a duck"); try need(app.navigationBars["Add a duck"].firstMatch)
        let simulated = button("Simulated duck"); try need(simulated)
        try await eventually("it can be added") { simulated.isEnabled }
        simulated.tap()
        try need(text("joined the flock"))
        var names: [String] = []
        try await eventually("the dashboard has two") { names = try await self.names(); return names.count == 2 }
        let new = try XCTUnwrap(names.first { $0 != "Duck" })
        app.swipeUp()
        try tap("More for \(new)"); try tap("Duck settings")
        let field = app.textFields.firstMatch; try need(field); field.tap()
        field.press(forDuration: 1); if app.menuItems["Select All"].waitForExistence(timeout: 2) { app.menuItems["Select All"].tap() }
        field.typeText("Pebble"); app.buttons["Lavender"].firstMatch.tap(); try tap("Save")
        try await eventually("it is called Pebble") { try await self.names().contains { $0.contains("Pebble") } }
        try await eventually("the form closed") { !self.app.navigationBars["Duck settings"].exists }
        let name = try await self.names().first { $0.contains("Pebble") } ?? "Pebble"
        try tap("More for \(name)"); try tap("Duck settings")
        app.swipeUp(); try tap("Remove \(name)")
        try need(app.buttons["Remove"].firstMatch).tap()
        try await eventually("it left") { try await self.names() == ["Duck"] }
        try need(text("left the flock"))
    }
    private func names() async throws -> [String] { ((try await sim.call("GET", "ducks")["ducks"] as? [[String: Any]]) ?? []).compactMap { $0["name"] as? String } }
    private func cleanUp() async throws {
        for duck in (try await sim.call("GET", "ducks")["ducks"] as? [[String: Any]]) ?? [] { if let id = duck["id"] as? String, duck["name"] as? String != "Duck" { try await remove(id) } }
    }
    func testCommandsForSeveral() async throws {
        try? await cleanUp()
        let id = try await second()
        try await free { try await self.remove(id) } after: {
            try self.open(); try self.need(self.app.buttons["Choose"].firstMatch, 10)
            // What was chosen last time is remembered.
            try self.tap("Choose"); try self.tap("Every duck")
            try self.need(self.text("Commands go to all 2 ducks"), 10)
            try self.tap("Sit")
            try await self.eventually("both sit", within: 10) { let a = try await self.sim.state("duck").bool("seat"), b = try await self.sim.state(id).bool("seat"); return a && b }
            try await self.eventually("they can stand") { self.app.buttons["Stand"].firstMatch.exists }
            try self.tap("Stand")
            try await self.eventually("both stand", within: 10) { let a = try await self.sim.state("duck").bool("seat"), b = try await self.sim.state(id).bool("seat"); return !a && !b }
            let puddle = self.app.descendants(matching: .any)["Commands go to Puddle"].firstMatch
            for _ in 0..<4 where !(puddle.exists && puddle.isHittable) { self.app.swipeUp(velocity: .slow) }
            try self.need(puddle).tap(); self.app.swipeDown(); self.app.swipeDown()
            try self.need(self.text("Commands go to Duck"))
            try self.tap("Expression"); try self.tap("Laugh")
            try await self.eventually("only Duck laughs") { try await self.sim.state("duck").text("control.effect") == "laugh" }
            let other = try await self.sim.state(id).text("control.effect"); XCTAssertEqual(other, "", "Puddle was left out")
            try self.tap("Choose"); try self.tap("Every duck")
            try self.need(self.text("Commands go to all 2 ducks"))
            try self.tap("Stop all ducks")
        }
    }
    func testSearchAndOpen() async throws {
        try open()
        let field = app.searchFields.firstMatch; try need(field).tap(); field.typeText("battery")
        // The page behind the search has a tile called Care as well.
        let care = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Care' AND label CONTAINS 'Health'")).firstMatch; try need(care).tap()
        try need(app.navigationBars["Care"].firstMatch); back()
        try need(field)
        if !field.isHittable { app.swipeDown() }
        // The last search is still there, as everywhere on iOS.
        field.tap(); let clear = app.buttons["Clear text"].firstMatch; if clear.exists { clear.tap() }
        field.typeText("laugh")
        let laugh = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Laugh'")).firstMatch; try need(laugh).tap()
        try tap("Play now")
        try await eventually("it laughs") { try await self.sim.state().text("control.effect") == "laugh" }
    }
    func testFriends() async throws {
        start(on: robot, at: "friends"); try need(app.navigationBars["Friends"].firstMatch, 12)
        let invite = app.buttons.matching(NSPredicate(format: "label CONTAINS[c] 'invite'")).firstMatch; try need(invite).tap()
        let field = app.textFields.firstMatch; try need(field).tap(); field.typeText("Tapper")
        XCTAssertTrue(app.buttons.matching(NSPredicate(format: "label CONTAINS[c] 'invit' OR label CONTAINS[c] 'link'")).count > 0)
        for name in ["Cancel", "Close"] where app.navigationBars.buttons[name].firstMatch.exists { app.navigationBars.buttons[name].firstMatch.tap(); break }
        try need(app.navigationBars["Friends"].firstMatch)
        let friends = try await robot.call("GET", "guests")["friends"] as? [[String: Any]] ?? []
        XCTAssertFalse(friends.contains { $0["name"] as? String == "Tapper" }, "Cancel invites nobody")
    }
    /// Every row of Settings that leads somewhere opens and comes back.
    func testSettingsRows() async throws {
        try open("settings"); try need(app.navigationBars["Settings"].firstMatch)
        var seen = Set<String>()
        for _ in 0..<6 {
            // Only rows with an arrow, so not the switches, menus and links that leave the app.
            let rows = app.collectionViews.firstMatch.cells.buttons.allElementsBoundByIndex.filter { $0.isHittable && $0.frame.maxY < app.frame.maxY - 150 && $0.frame.minY > 150 }.map(\.label)
            for name in rows where !name.isEmpty && seen.insert(name).inserted {
                if ["Driving pace", "Appearance", "Opens with", "Guide", "Source code", "Add a duck", "Sounds", "Demo", "Haptics", "Scan"].contains(where: { name.hasPrefix($0) }) { continue }
                let row = app.collectionViews.firstMatch.cells.buttons[name].firstMatch
                guard row.exists, row.isHittable, row.isEnabled else { continue }
                row.tap(); try await wait(0.9)
                let away = !app.navigationBars["Settings"].exists || app.navigationBars.count > 1
                XCTAssertTrue(away, "\(name) opens something")
                if app.sheets.firstMatch.exists || app.navigationBars.buttons["Cancel"].firstMatch.exists { app.navigationBars.buttons["Cancel"].firstMatch.tap() }
                else if app.navigationBars.buttons["Close"].firstMatch.exists { app.navigationBars.buttons["Close"].firstMatch.tap() } else if away { back() }
                try need(app.navigationBars["Settings"].firstMatch)
            }
            app.collectionViews.firstMatch.swipeUp()
        }
        XCTAssertGreaterThan(seen.count, 6, "Rows found: \(seen)")
    }
    func testAppearanceAndHaptics() async throws {
        try open("settings")
        let appearance = button("Appearance"); try find(appearance)
        appearance.tap(); try tap("Dark"); try await eventually("it is dark") { self.button("Appearance").label.contains("Dark") || (self.button("Appearance").value as? String)?.contains("Dark") == true }
        button("Appearance").tap(); app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Automatic' OR label BEGINSWITH 'System' OR label BEGINSWITH 'Like'")).firstMatch.tap()
        let haptics = app.switches["Haptics"].firstMatch; try find(haptics)
        let was = haptics.value as? String
        haptics.switches.firstMatch.tap(); XCTAssertNotEqual(haptics.value as? String, was)
        haptics.switches.firstMatch.tap(); XCTAssertEqual(haptics.value as? String, was)
    }
    func testDemoOnAndOff() async throws {
        try open("settings")
        let demo = app.switches["Demo flock"].firstMatch; try find(demo)
        demo.switches.firstMatch.tap()
        try await eventually("the demo is on") { self.app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS '3 ducks'")).firstMatch.exists }
        try tab("Duck"); try need(app.navigationBars.buttons.firstMatch)
    }
    func testForgetDashboard() async throws {
        try open("settings")
        let row = app.collectionViews.cells.buttons.firstMatch; try need(row).tap()
        let forget = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Forget'")).firstMatch; try find(forget); forget.tap()
        let cancel = app.buttons["Cancel"].firstMatch; if cancel.waitForExistence(timeout: 2) { cancel.tap() } else { app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.15)).tap() }
        try await wait(0.5); try find(forget); forget.tap()
        try tap("Forget")
        try need(app.buttons.matching(NSPredicate(format: "label CONTAINS[c] 'demo flock'")).firstMatch)
    }
    func testScanScreen() async throws {
        try open("settings")
        let scan = app.buttons.matching(NSPredicate(format: "label CONTAINS[c] 'scan'")).firstMatch; try need(scan).tap()
        try await wait(1.5)
        let close = app.buttons.matching(NSPredicate(format: "label IN {'Close', 'Cancel', 'Back', 'Not now'}")).firstMatch; try need(close).tap()
        try await eventually("Settings is back") { self.app.navigationBars["Settings"].exists }
    }
    /// Scrolls until it can be tapped.
    private func find(_ element: XCUIElement) throws {
        for _ in 0..<8 where !(element.exists && element.isHittable && element.frame.maxY < app.frame.maxY - 140) { app.swipeUp(velocity: .slow) }
        try need(element)
    }
}
