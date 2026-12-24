import XCTest

/// Moves, Care and Runs: the pages behind the Flock tab.
final class MoreTests: AppCase {
    func testRunAMove() async throws {
        start(at: "moves"); try need(app.navigationBars["Moves"].firstMatch)
        let run = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Run ' OR label == 'Run'")).firstMatch; try need(run, 12).tap()
        try await eventually("a move runs") { try await !self.sim.state().text("control.effect").isEmpty }
        try await eventually("it ends", within: 12) { try await self.sim.state().text("control.effect").isEmpty }
    }
    func testSearchFilterAndPage() async throws {
        start(at: "moves"); try need(app.navigationBars["Moves"].firstMatch)
        let official = app.buttons["Official"].firstMatch
        for _ in 0..<4 where !official.isHittable { app.swipeUp() }
        try need(official).tap(); XCTAssertTrue(official.isSelected); official.tap()
        for _ in 0..<4 where !app.searchFields.firstMatch.isHittable { app.swipeDown() }
        let field = app.searchFields.firstMatch; try need(field).tap(); field.typeText("flamingo")
        let card = app.buttons.matching(NSPredicate(format: "label CONTAINS[c] 'flamingo'")).firstMatch; try need(card, 12).tap()
        try need(app.buttons["Bookmark"].firstMatch).tap(); try need(app.buttons["Remove bookmark"].firstMatch).tap()
        back(); try need(app.navigationBars["Moves"].firstMatch)
    }
    func testRehearse() async throws {
        start(at: "moves"); try need(app.navigationBars["Moves"].firstMatch)
        let move = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Kick right'")).firstMatch; try need(move, 12).tap()
        let rehearse = app.buttons["Rehearse"].firstMatch
        for _ in 0..<6 where !(rehearse.exists && rehearse.isHittable) { app.swipeUp() }
        try need(rehearse).tap()
        try await eventually("the rehearsal has an answer", within: 60) { self.text("It stayed up").exists || self.text("It fell over").exists || self.app.otherElements["It stayed up"].exists || self.app.images["The rehearsal in 3D"].exists }
    }

    // MARK: Care, with the pretend robot

    private func care() throws { start(on: robot, at: "care", ["-lastDuck", "duck"]); try need(app.navigationBars["Care"].firstMatch, 12) }
    func testEveryCareTopicOpens() async throws {
        try care()
        let topics = ["Health", "Power", "Lifetime", "Diagnostics", "Policies", "Recognition", "Gamepad", "Tags", "Photos", "Name and looks", "Wi-Fi", "Account and privacy", "Software updates", "Operating system", "Services and logs", "Support report"]
        for name in topics {
            let row = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", name + ",")).firstMatch
            for _ in 0..<5 where !(row.exists && row.isHittable && row.frame.maxY < app.frame.maxY - 150) { app.swipeUp(velocity: .slow) }
            try need(row).tap()
            try need(app.navigationBars[name].firstMatch, 6)
            XCTAssertFalse(text("Try again").exists, "\(name) has its answer")
            back(); try need(app.navigationBars["Care"].firstMatch)
        }
    }
    /// What makes a robot fall waits until somebody says that they hold it, and Cancel sends nothing.
    func testDangerousThingsAskFirst() async throws {
        start(on: robot, at: "care", ["-care", "power", "-lastDuck", "duck"]); try need(app.navigationBars["Power"].firstMatch, 12)
        for (name, start) in [("Motors off now", "Motors off now"), ("Shut down", "Shut down")] {
            let row = button(start)
            for _ in 0..<4 where !(row.exists && row.isHittable && row.frame.maxY < app.frame.maxY - 150) { app.swipeUp(velocity: .slow) }
            try await eventually("\(name) can be chosen") { row.isEnabled }
            row.tap()
            let go = app.buttons.matching(NSPredicate(format: "label == %@", name)).allElementsBoundByIndex.last!
            try need(app.staticTexts[name + "?"].firstMatch)
            XCTAssertFalse(go.isEnabled, "\(name) waits for the switch")
            try tap("Cancel"); try await wait(0.6)
            XCTAssertFalse(app.staticTexts[name + "?"].exists)
        }
        let limp = try await robot.state().bool("safety.limp"); XCTAssertFalse(limp, "Nothing was sent")
    }

    // MARK: Runs

    func testOpenScrubAndRateARun() async throws {
        start(on: robot, at: "runs"); try need(app.navigationBars["Runs"].firstMatch, 12)
        let run = app.collectionViews.cells.buttons.matching(NSPredicate(format: "label CONTAINS '·'")).element(boundBy: 1); try need(run, 12).tap()
        let bar = app.sliders["Position"].firstMatch; try need(bar, 12)
        bar.adjust(toNormalizedSliderPosition: 0.6)
        XCTAssertFalse((bar.value as? String ?? "").hasPrefix("0 of"), "The playhead moved: \(bar.value ?? "")")
        try tap("Play"); try need(app.buttons["Pause"].firstMatch).tap()
        let good = app.buttons["Success"].firstMatch
        for _ in 0..<5 where !(good.exists && good.isHittable && good.frame.maxY < app.frame.maxY - 150) { app.swipeUp(velocity: .slow) }
        if good.isSelected { good.tap() }
        good.tap(); XCTAssertTrue(good.isSelected)
        let save = app.buttons["Save"].firstMatch
        if !(save.exists && save.isHittable) { app.swipeUp(velocity: .slow) }
        try need(save).tap(); try need(text("Saved"))
        let runs = try await robot.call("GET", "runs")["runs"] as? [[String: Any]] ?? []
        XCTAssertTrue(runs.contains { $0["outcome"] as? String == "success" }, "The dashboard has the rating")
    }
}
