import XCTest

/// AprilTags and distances on the camera picture, and what to look for in it. With the practice flock: its picture always has two tags.
final class TagTests: AppCase {
    private var basket: XCUIElement { app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Sock basket, tag 198'")).firstMatch }
    private var other: XCUIElement { app.buttons["tag 42"].firstMatch }
    private var ask: XCUIElement { app.buttons["Ask Biscuit"].firstMatch }
    private var none: XCUIElement { app.buttons["Take all tags out of your message"].firstMatch }
    private var words: XCUIElement { app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH 'Ask ' AND (elementType == 49 OR elementType == 52)")).firstMatch }

    /// The small picture where it is at first: it can be dragged over a tag, and stays there.
    private let home = ["-lastDuck", "biscuit", "-homeSide", "camera", "-homeCorner", "bottomTrailing"]

    /// How much of a picture has the amber of the frames.
    private func amber(_ image: UIImage) -> Int {
        let w = 200, h = 430; var bytes = [UInt8](repeating: 0, count: w * h * 4)
        guard let cg = image.cgImage, let to = CGContext(data: &bytes, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4, space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return 0 }
        to.draw(cg, in: CGRect(x: 0, y: 0, width: w, height: h))
        // The upper half: the smileys of the favourites are amber too.
        return stride(from: 0, to: w * h / 2 * 4, by: 4).count { bytes[$0] > 220 && (140...215).contains(bytes[$0 + 1]) && bytes[$0 + 2] < 90 }
    }

    /// A finger on the middle of what VoiceOver calls the tag: that it lies on the tag in the picture is the point.
    private func touch(_ tag: XCUIElement) throws {
        try need(tag, 15)
        app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: tag.frame.midX, dy: tag.frame.midY)).tap()
    }

    func testPickedWhileDrivingAndAsked() async throws {
        demo(at: "drive", ["-lastDuck", "biscuit"])
        try touch(basket); try need(ask)
        XCTAssertTrue(basket.isSelected, "The tag says that it is picked")
        try touch(other); try await wait(1)
        XCTAssertTrue(other.isSelected, "The bar does not lie over the next tag")
        XCTAssertLessThan(ask.frame.maxY, app.buttons["Stop all ducks"].firstMatch.frame.minY, "The bar leaves Stop alone")
        ask.tap()
        try need(words)
        XCTAssertEqual(words.value as? String, "Sock basket (tag 198), tag 42 ")
        XCTAssertTrue(app.keyboards.firstMatch.waitForExistence(timeout: 5), "The keyboard is up")
    }
    func testPickedAtHomeAndTakenBack() async throws {
        demo(at: "duck", home)
        try touch(basket); try need(ask)
        XCTAssertEqual(words.value as? String, "Sock basket (tag 198) ", "The draft is the same everywhere")
        try touch(basket); XCTAssertTrue(ask.waitForNonExistence(timeout: 4), "A second tap takes it back")
        try touch(basket); try need(none).tap()
        XCTAssertTrue(ask.waitForNonExistence(timeout: 4), "The x takes all away")
        XCTAssertFalse((words.value as? String ?? "").contains("tag"))
    }
    func testLooksForSomething() async throws {
        demo(at: "duck", home)
        try need(basket, 15)
        try tap("Look for…")
        let field = app.textFields["Look for"].firstMatch
        try need(field); try await wait(1)
        field.typeText("chair, unicorn"); try tap("Look")
        try need(app.staticTexts["chair"].firstMatch); XCTAssertEqual(field.value as? String, "chair, unicorn", "It keeps what it looks for")
        XCTAssertFalse(app.keyboards.firstMatch.exists, "The picture is free again")
        try tap("Clear"); try need(app.staticTexts["person, book, chair"].firstMatch)
        try tap("Done")
    }
    func testTagsCanBeSwitchedOff() async throws {
        demo(at: "duck", home)
        try need(basket, 15)
        try tap("AprilTags")
        XCTAssertTrue(basket.waitForNonExistence(timeout: 5))
        try tap("AprilTags"); try need(basket, 5)
    }
    func testObjectsCanBeSwitchedOff() async throws {
        demo(at: "duck", home)
        try need(basket, 15)
        let things = app.buttons["Objects"].firstMatch
        try need(things); XCTAssertTrue(things.isSelected)
        let framed = app.screenshot().image
        things.tap(); try await eventually("it is off") { !things.isSelected }
        try await wait(1)
        XCTAssertLessThan(amber(app.screenshot().image), amber(framed) / 3, "The frames are gone")
        XCTAssertTrue(basket.exists, "The tags stay")
        // A search nobody sees would be useless.
        try tap("Look for…")
        let field = app.textFields["Look for"].firstMatch
        try need(field); try await wait(1)
        field.typeText("chair"); try tap("Look"); try need(app.staticTexts["chair"].firstMatch)
        try tap("Clear"); try tap("Done")
        try await eventually("a search switches it on") { things.isSelected }
    }
    /// A tap beside the tags turns the head on the Duck page too.
    func testTapOnTheDuckPageTurnsTheHead() async throws {
        demo(at: "duck", home + ["-demoScene", "armed"])
        try need(basket, 15)
        let picture = app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH 'Live view from Biscuit'")).firstMatch
        try need(picture); let before = picture.label
        XCTAssertTrue(before.contains("person"), "Somebody stands on the right")
        app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: 60, dy: basket.frame.maxY + 40)).tap()
        try await eventually("the head turned away from the person", within: 10) { !picture.label.contains("person") }
        XCTAssertFalse(ask.exists, "No tag was picked")
    }
    func testLookTurnsTheHeadToATag() async throws {
        demo(at: "drive", ["-lastDuck", "biscuit", "-demoScene", "armed"])
        let look = app.buttons["Look at 198 Sock basket"].firstMatch
        try need(basket, 15); XCTAssertFalse(look.exists, "Only at a tag that is picked")
        try touch(basket); try need(look)
        XCTAssertGreaterThanOrEqual(look.frame.height, 44); XCTAssertGreaterThanOrEqual(look.frame.width, 44)
        // The practice tags stay where they are in the picture, but the room behind them moves.
        let person = app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH 'Live view from Biscuit' AND label CONTAINS 'person'")).firstMatch
        XCTAssertTrue(person.exists, "Somebody stands on the right")
        look.tap()
        XCTAssertTrue(person.waitForNonExistence(timeout: 10), "The head turned to the tag on the left")
        XCTAssertTrue(basket.isSelected, "The message stays as it was")
    }
    func testNoLookWhileMotionIsOff() async throws {
        demo(at: "drive", ["-lastDuck", "biscuit"])
        try touch(basket); try need(ask)
        XCTAssertFalse(app.buttons["Look at 198 Sock basket"].firstMatch.exists)
    }
    private var measured: XCUIElement { app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS 'The nearest thing in the picture is '")).firstMatch }
    func testDepthWhileDriving() async throws {
        demo(at: "drive", ["-lastDuck", "biscuit"])
        let depth = app.buttons["Depth"].firstMatch
        try need(depth, 15); try need(basket)
        XCTAssertGreaterThanOrEqual(depth.frame.height, 44)
        if depth.isSelected { depth.tap() }
        XCTAssertTrue(measured.waitForNonExistence(timeout: 5))
        depth.tap(); try need(measured); XCTAssertTrue(depth.isSelected)
        try touch(basket); try need(ask)
        XCTAssertTrue(basket.isSelected, "The distances take no presses from a tag")
        depth.tap(); XCTAssertTrue(measured.waitForNonExistence(timeout: 5))
    }
    func testAnsweringTagsIsASetting() async throws {
        demo(at: "settings")
        let row = app.switches.matching(NSPredicate(format: "label BEGINSWITH 'Answer NFC tags'")).firstMatch
        for _ in 0..<6 where !(row.exists && row.isHittable) { app.swipeUp() }
        // A tap on a list that still glides only stops it.
        try need(row); try await wait(1); XCTAssertEqual(row.value as? String, "1")
        row.switches.firstMatch.tap()
        try await eventually("it is off") { row.value as? String == "0" }
    }
}
