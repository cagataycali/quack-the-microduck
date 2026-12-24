import XCTest

/// The sticks move a robot, so what counts is what the dashboard saw: it walked while a finger was there, and not a moment longer.
final class DriveTests: AppCase {
    var walk: XCUIElement { app.otherElements["Walk"].firstMatch }
    var turn: XCUIElement { app.otherElements["Turn"].firstMatch }
    /// The dashboard ends a drive by itself 0.45 s after the last packet, and looking takes a moment.
    let soon = 0.45

    private func open(on server: Server? = nil, _ more: String...) async throws {
        // The pretend robot's dashboard has a second duck, and the app remembers who was chosen last and whether it was muted.
        start(on: server, at: "drive", ["-lastDuck", "duck", "-mutedDucks", "NO"] + more)
        try need(walk)
        try await eventually("the duck answers") { try await (server ?? self.sim).state().bool("online") }
        try await known()
        try await wait(0.7)
    }
    /// Plays a gesture and tells what the duck did meanwhile.
    /// On a Mac with too much to do, the app's news of the duck is older than the dashboard allows. It then refuses to
    /// walk, rightly, and the app says so. Only such a touch is tried again, and the report has a note of it.
    @discardableResult private func watch(_ ways: Way..., on server: Server? = nil, also: (() async throws -> Void)? = nil) async throws -> [Watcher.Look] {
        let refused = text("The connection is slow")
        for again in 1... {
            let watcher = Watcher(); await watcher.start(server ?? sim)
            let hands = play(ways)
            try await also?()
            try await hands.value
            let late = also == nil && again < 4 && refused.exists
            try await wait(0.9)
            let looks = await watcher.stop()
            let note = XCTAttachment(string: (late ? "The connection was too slow to walk. Tried again.\n" : "") + looks.story); note.name = "what the duck did"; add(note)
            if !late { return looks }
            still(looks)
            try await eventually("the message is gone", within: 12) { !refused.exists }
        }
        return []
    }
    private func still(_ looks: [Watcher.Look], file: StaticString = #filePath, line: UInt = #line) {
        XCTAssertEqual(looks.last?.driving, false, "It still drives after the finger is gone", file: file, line: line)
        XCTAssertFalse(looks.last?.applied.contains { abs($0) > 0.02 } ?? true, "It still walks after the finger is gone", file: file, line: line)
    }

    func testWalkForwardAndLetGo() async throws {
        try await open()
        let looks = try await watch(.push(middle(walk), to: middle(walk, down: -60), for: 2))
        XCTAssertGreaterThan(looks.drove.count, 8, "It drives while the stick is held")
        XCTAssertGreaterThan(looks.drove.map { $0.applied[0] }.max() ?? 0, 0.1, "Up is forward")
        still(looks)
    }
    func testWalkSidewaysAndBack() async throws {
        try await open()
        let right = try await watch(.push(middle(walk), to: middle(walk, right: 60), for: 1.4))
        XCTAssertLessThan(right.drove.map { $0.applied[1] }.min() ?? 0, -0.05, "Right is to the right")
        still(right)
        let back = try await watch(.push(middle(walk), to: middle(walk, down: 60), for: 1.4))
        XCTAssertLessThan(back.drove.map { $0.applied[0] }.min() ?? 0, -0.05, "Down is back")
        still(back)
    }
    func testTurn() async throws {
        try await open()
        let looks = try await watch(.push(middle(turn), to: middle(turn, right: -60), for: 1.6))
        XCTAssertGreaterThan(looks.drove.map { $0.applied[2] }.max() ?? 0, 0.1, "Left turns to the left")
        still(looks)
    }
    /// The finger wanders far off the pad. It is still that finger, so it drives on, and ends with it.
    func testSlideOutOfTheStick() async throws {
        try await open()
        let from = middle(walk), far = CGPoint(x: from.x + 60, y: from.y - 330)
        let looks = try await watch(.push(from, to: middle(walk, down: -50), for: 1).then(far, at: 1.4).then(far, at: 2.4))
        XCTAssertTrue(looks.contains { $0.after > 1.6 && $0.driving }, "It goes on while the finger is down")
        still(looks)
    }
    func testTwoThumbs() async throws {
        try await open()
        let looks = try await watch(.push(middle(walk), to: middle(walk, down: -60), for: 2.6), .push(middle(turn), to: middle(turn, right: 60), from: 0.5, for: 1))
        XCTAssertTrue(looks.drove.contains { $0.applied[0] > 0.05 && $0.applied[2] < -0.05 }, "It walks and turns at once")
        XCTAssertTrue(looks.contains { $0.after > 1.9 && $0.driving && abs($0.applied[2]) < 0.05 }, "One thumb lifts, the other walks on")
        still(looks)
    }
    /// A second finger on the same pad changes nothing, and the pad lets go with the first one. The second one lifts first here:
    /// the other way round, Xcode 27.3 plays one finger that wanders from the first place to the second.
    func testSecondFingerOnTheSameStick() async throws {
        try await open()
        let looks = try await watch(.push(middle(walk), to: middle(walk, down: -50), for: 2), .hold(middle(walk, right: 40, down: 40), from: 0.6, for: 0.6))
        XCTAssertGreaterThan(looks.drove.count, 4, "It drives")
        XCTAssertFalse(looks.contains { $0.applied[0] < -0.02 || abs($0.applied[1]) > 0.02 }, "Only the first finger tells where to")
        still(looks)
    }
    func testLeaveTheAppWhileHolding() async throws {
        try await open()
        var left = 0.0
        let begun = ContinuousClock.now
        let looks = try await watch(.push(middle(walk), to: middle(walk, down: -60), for: 5)) {
            try await self.eventually("it drives") { try await self.sim.state().driving }
            try await self.wait(0.4)
            // The Home button counts as a second gesture, which the test system refuses while a finger is down.
            XCUIApplication(bundleIdentifier: "com.apple.Preferences").activate()
            left = (ContinuousClock.now - begun) / .seconds(1)
        }
        XCTAssertGreaterThan(looks.drove.count, 2)
        XCTAssertLessThan(looks.ended, left + soon + 0.5, "Leaving the app ends the drive at once")
        app.activate(); try need(walk); try await wait(1)
        let after = try await sim.state().driving
        XCTAssertFalse(after, "Coming back does not drive on")
    }
    func testMenuWhileHolding() async throws {
        try await open()
        let picker = button("Duck,"); try need(picker)
        let looks = try await watch(.push(middle(walk), to: middle(walk, down: -60), for: 3), .tap(middle(picker), at: 1))
        XCTAssertGreaterThan(looks.drove.count, 4)
        // iOS does not open a menu for a second finger while the first one holds a stick. Should it ever, the duck must not walk under it.
        if app.buttons["Manage ducks"].firstMatch.exists {
            XCTAssertFalse(looks.contains { $0.after > 1 + soon + 0.7 && $0.driving }, "A menu over the sticks ends the drive")
        }
        still(looks)
    }
    func testAnotherTabWhileHolding() async throws {
        try await open()
        let map = try need(app.tabBars.buttons["Map"].firstMatch)
        let looks = try await watch(.push(middle(walk), to: middle(walk, down: -60), for: 3), .tap(middle(map), at: 1))
        XCTAssertGreaterThan(looks.drove.count, 4)
        XCTAssertFalse(looks.contains { $0.after > 1 + soon + 0.7 && $0.driving }, "Another tab ends the drive")
        still(looks)
    }
    func testStopWhileHolding() async throws {
        try await open()
        let stop = try need(app.buttons["Stop all ducks"].firstMatch)
        // Xcode 27.3 also puts the second finger down for a moment at the start, so Stop comes twice: at once, and later.
        let looks = try await watch(.push(middle(walk), to: middle(walk, down: -60), for: 4), .tap(middle(stop), at: 2.2))
        XCTAssertGreaterThan(looks.drove.count, 1)
        XCTAssertFalse(looks.contains { $0.after > 2.2 + soon + 0.5 && $0.driving }, "Stop wins over a held stick")
        still(looks)
        let again = try await watch(.push(middle(walk), to: middle(walk, down: -60), for: 1.2))
        XCTAssertGreaterThan(again.drove.count, 4, "After Stop a new touch drives again")
    }
    func testLookWithTheRightStick() async throws {
        try await open()
        try tap("Look around with the right stick")
        let look = try need(app.otherElements["Look"].firstMatch)
        let looks = try await watch(.push(middle(look), to: middle(look, right: -60), for: 1.2))
        XCTAssertTrue(looks.drove.isEmpty, "Looking does not walk")
        let aside = try await sim.state().looksAside
        XCTAssertGreaterThan(aside, 5, "The head turned")
        try tap("Look around with the right stick"); try need(turn)
    }
    func testSpeed() async throws {
        try await open()
        func top(_ pace: String) async throws -> Double {
            button(pace).tap()
            XCTAssertTrue(button(pace).isSelected, "\(pace) is chosen")
            return try await watch(.push(middle(walk), to: middle(walk, down: -70), for: 1.8)).drove.map { $0.applied[0] }.max() ?? 0
        }
        let slow = try await top("Gentle"), fast = try await top("Fast")
        XCTAssertGreaterThan(fast, slow * 1.4, "Fast is faster than gentle")
        button("Normal").tap()
    }
    func testSwapPictures() async throws {
        try await open()
        let small = button("Small picture")
        // The app remembers that it is hidden, also from a test that ended early.
        if !small.waitForExistence(timeout: 2) { try tap("What to show"); try tap("Show the small picture") }
        try need(small)
        XCTAssertEqual(small.label, "Small picture: Map")
        small.tap()
        try await eventually("the map is big") { self.button("Small picture").label == "Small picture: 3D duck" }
        XCTAssertGreaterThan(app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH 'Map of'")).firstMatch.frame.width, 300)
        app.buttons["What to show"].firstMatch.tap(); try tap("3D duck")
        try await eventually("the duck is big again") { self.button("Small picture").label == "Small picture: Map" }
        button("Small picture").press(forDuration: 0.8); try tap("Hide")
        try await eventually("the small picture is gone") { !self.button("Small picture").exists }
        app.buttons["What to show"].firstMatch.tap(); try tap("Show the small picture")
        try need(button("Small picture"))
    }

    // MARK: Trays

    private func tray(_ name: String) throws {
        try need(app.buttons[name].firstMatch).tap()
        try need(app.staticTexts[name].firstMatch); try need(app.buttons["Close"].firstMatch)
    }
    func testMovesTray() async throws {
        try await open()
        try tray("Moves")
        try need(button("Kick right")).tap()
        try await eventually("the duck kicks") { try await self.sim.state().text("control.effect") == "kick_right" }
        try await eventually("the kick ends", within: 10) { try await self.sim.state().text("control.effect").isEmpty }
        try tap("Close"); try need(walk)
    }
    func testFacesTrayAndFavourite() async throws {
        try await open()
        try tray("Faces")
        let face = try need(app.buttons["Laugh"].firstMatch); face.tap()
        try await eventually("it laughs") { try await self.sim.state().text("control.effect") == "laugh" }
        try await eventually("it is done", within: 12) { try await self.sim.state().text("control.effect").isEmpty }
        face.press(forDuration: 0.8); try tap("Add to favourites")
        try tap("Close"); try need(walk)
        let pins = app.scrollViews["Favourites"].firstMatch
        try need(pins.buttons["Laugh"].firstMatch)
        try tray("Faces"); app.buttons["Laugh"].firstMatch.press(forDuration: 0.8); try tap("Remove from favourites"); try tap("Close")
        try await eventually("the favourite is gone") { !pins.buttons["Laugh"].firstMatch.exists }
    }
    /// It also sits the duck down, so it asks. Cancel does nothing.
    func testFaceThatSitsAsksFirst() async throws {
        try await open()
        try tray("Faces")
        let sad = app.buttons["Devastated"].firstMatch; try need(sad).tap()
        try need(app.alerts.firstMatch); app.alerts.buttons["Cancel"].firstMatch.tap()
        try await wait(0.5)
        var effect = try await sim.state().text("control.effect"); XCTAssertEqual(effect, "")
        sad.tap(); app.alerts.buttons["Play it"].firstMatch.tap()
        try await eventually("it plays") { effect = try await self.sim.state().text("control.effect"); return effect == "devastated" }
        try tap("Stop all ducks")
        try await eventually("Stop ends it") { try await self.sim.state().text("control.effect").isEmpty }
        // Stopped on its way down it stays down. The page says so and helps it up.
        try await wait(1)
        if try await sim.state().text("policy") == "sit" {
            let close = app.buttons["Close"].firstMatch; if close.exists { close.tap() }
            try need(app.buttons["Stand up"].firstMatch).tap()
            try await eventually("it stands", within: 10) { try await self.sim.state().text("policy") == "stand" }
        }
    }
    func testSoundsTray() async throws {
        try await open()
        try tray("Sounds")
        app.buttons["Chirp"].firstMatch.tap()
        let volume = app.sliders.firstMatch; try need(volume)
        volume.adjust(toNormalizedSliderPosition: 0.3)
        try await eventually("the volume went down") { abs((try await self.sim.state().at("volume") as? Double ?? 0) - 30) < 9 }
        let held = app.buttons["Wheee, hold"].firstMatch; try need(held).press(forDuration: 1.2)
        try tap("Mute"); try tap("Unmute")
        XCTAssertFalse(app.staticTexts.matching(NSPredicate(format: "label CONTAINS 'not'")).firstMatch.exists)
        volume.adjust(toNormalizedSliderPosition: 0.7)
    }
    func testLightTray() async throws {
        try await open()
        try tray("Light")
        app.buttons["Blue"].firstMatch.tap()
        try await eventually("the light is blue") { let s = try await self.sim.state(); return s.bool("light.on") && s.text("light.color") == "blue" }
        app.sliders.firstMatch.adjust(toNormalizedSliderPosition: 0.4)
        try await eventually("it is dimmer") { (try await self.sim.state().at("light.level") as? Double ?? 1) < 0.65 }
        app.switches["On"].firstMatch.switches.firstMatch.tap()
        try await eventually("the light is off") { try await !self.sim.state().bool("light.on") }
    }
    func testBodyTray() async throws {
        try await open()
        try tray("Body")
        app.sliders.element(boundBy: 0).adjust(toNormalizedSliderPosition: 0.75)
        try await eventually("the head turns") { try await self.sim.state().looksAside > 5 }
        try tap("Straighten")
        try await eventually("the head is straight") { try await self.sim.state().looksAside < 3 }
        try tap("Sit down")
        try await eventually("it sits", within: 10) { try await self.sim.state().bool("seat") }
        try need(app.buttons["Stand up"].firstMatch)
        try await eventually("it can stand up") { self.app.buttons["Stand up"].firstMatch.isEnabled }
        try tap("Close"); try need(text("It sits"))
        let sitting = try await watch(.push(middle(walk), to: middle(walk, down: -60), for: 1))
        XCTAssertTrue(sitting.drove.isEmpty, "A sitting duck does not walk")
        try tap("Stand up")
        try await eventually("it stands", within: 10) { try await !self.sim.state().bool("seat") }
        try await eventually("the hint is gone") { !self.text("It sits").exists }
    }
    func testComboTray() async throws {
        try await open()
        try tray("Combo")
        for (group, step) in [("Faces", "Yes"), ("Sounds", "Chirp")] {
            // The tray behind the menu has a button of the same name, and a tap there only closes the menu.
            try tap("Add step"); try tap(group, in: app.collectionViews.buttons)
            try need(app.buttons[step].firstMatch).tap()
        }
        try tap("Add step"); try tap("Write a step")
        app.alerts.textFields.firstMatch.typeText("wait 1"); app.alerts.buttons["Add"].firstMatch.tap()
        try tap("Play")
        try await eventually("the combo runs") { (try await self.sim.state().at("control.combo.steps") as? [String])?.count == 3 }
        try await eventually("it ends", within: 15) { try await self.sim.state().at("control.combo.steps") == nil }
        try tap("More"); try tap("Save")
        app.alerts.textFields.firstMatch.typeText("Hello there"); app.alerts.buttons["Save"].firstMatch.tap()
        try tap("More"); try tap("Clear")
        let kept = button("Hello there"); try need(kept)
        try tap("Play Hello there")
        try await eventually("the kept combo runs") { try await self.sim.state().at("control.combo.steps") != nil }
        try tap("Stop all ducks")
        try await eventually("Stop ends it") { try await self.sim.state().at("control.combo.steps") == nil }
        try need(button("Hello there")).press(forDuration: 0.8); try tap("Delete")
        try await eventually("it is deleted") { !self.button("Hello there").exists }
    }
    func testGamesTray() async throws {
        try await open()
        try tray("Games")
        try need(button("Theremin")).tap()
        try await eventually("the game runs") { (try await self.sim.state().at("games") as? [String])?.contains("theremin") == true }
        try tap("End game")
        try await eventually("the game ended") { (try await self.sim.state().at("games") as? [String])?.isEmpty == true }
        button("Theremin").tap()
        try await eventually("it runs again") { (try await self.sim.state().at("games") as? [String])?.isEmpty == false }
        try tap("Stop all ducks")
        try await eventually("Stop ends the game") { (try await self.sim.state().at("games") as? [String])?.isEmpty == true }
    }

    // MARK: Held sideways

    func testSideways() async throws {
        try await open()
        XCUIDevice.shared.orientation = .landscapeLeft
        try await eventually("it lies on its side") { self.app.frame.width > self.app.frame.height }
        try await wait(0.8)
        let looks = try await watch(.push(middle(walk), to: middle(walk, down: -55), for: 1.5))
        XCTAssertGreaterThan(looks.drove.map { $0.applied[0] }.max() ?? 0, 0.1, "Up is forward")
        still(looks)
        try tray("Faces"); try tap("Close")
        let held = try await watch(.push(middle(walk), to: middle(walk, down: -55), for: 2.5), .tap(middle(app.buttons["Stop all ducks"].firstMatch), at: 1))
        XCTAssertFalse(held.contains { $0.after > 1 + soon + 0.5 && $0.driving }, "Stop works sideways too")
        XCUIDevice.shared.orientation = .portrait
        try await eventually("it stands again") { self.app.frame.width < self.app.frame.height }
        try need(walk); try tab("Duck")
    }
    /// Turning the phone moves the sticks away from under the thumb.
    func testTurnThePhoneWhileHolding() async throws {
        try await open()
        let looks = try await watch(.push(middle(walk), to: middle(walk, down: -60), for: 4)) {
            try await self.eventually("it drives") { try await self.sim.state().driving }
            XCUIDevice.shared.orientation = .landscapeLeft
        }
        XCTAssertGreaterThan(looks.drove.count, 3)
        still(looks)
    }

    // MARK: A real duck asks before it moves

    /// The notice on the page behind has a button of the same name, and a menu item is read out with its second line.
    private func front(_ name: String) throws {
        let all = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", name)); try need(all.firstMatch)
        guard let button = all.allElementsBoundByIndex.last(where: \.isHittable) else { XCTFail("\(name) cannot be tapped"); throw Enough() }
        button.tap()
    }
    func testMotionOnAndOff() async throws {
        try? await robot.stop()
        try await open(on: robot)
        try await robot.call("POST", "control/stop", ["ducks": ["duck"], "release": true, "source": "button"])
        try need(text("Motion is off"))
        let early = try await watch(.push(middle(walk), to: middle(walk, down: -60), for: 1), on: robot)
        XCTAssertTrue(early.drove.isEmpty, "Without a yes it does not move")
        try tap("Switch motion on"); try need(app.navigationBars["Switch motion on?"].firstMatch)
        try need(text("clear, level floor"))
        try tap("Cancel")
        try await wait(0.6)
        var armed = try await robot.state().bool("control.armed"); XCTAssertFalse(armed, "Cancel switches nothing on")
        // The other way to the same question, at the top right.
        try tap("Motion"); try front("Switch motion on"); try need(app.navigationBars["Switch motion on?"].firstMatch)
        try await wait(0.6); try front("Switch motion on")
        try await eventually("motion is on") { armed = try await self.robot.state().bool("control.armed"); return armed }
        try await eventually("the notice is gone") { !self.text("Motion is off").exists }
        try await wait(1)
        let looks = try await watch(.push(middle(walk), to: middle(walk, down: -60), for: 2), on: robot)
        XCTAssertGreaterThan(looks.drove.count, 5, "Now it drives")
        still(looks)
        try tap("Stop all ducks"); try await wait(0.6)
        armed = try await robot.state().bool("control.armed"); XCTAssertTrue(armed, "Stop leaves motion on")
        try tap("Motion"); try front("Switch motion off")
        try await eventually("motion is off") { try await !self.robot.state().bool("control.armed") }
        try need(text("Motion is off"))
    }
}
