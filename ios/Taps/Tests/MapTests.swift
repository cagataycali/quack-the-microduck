import XCTest

/// The map under a finger, and what it lets the duck do. A tapped spot must arrive on the dashboard as the trip it says.
final class MapTests: AppCase {
    private var map: XCUIElement { app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH 'Map of Duck'")).firstMatch }
    private func open() async throws {
        start(at: "map"); try need(map)
        // The duck looks around first, so that there is a floor to tap.
        try await eventually("there is a map", within: 12) { self.text("Knows").exists || self.text("known").exists || self.app.buttons["Look around"].firstMatch.isEnabled }
        try await wait(1.5)
    }
    func testPanAndPinch() async throws {
        try await open()
        let before = app.screenshot().pngRepresentation
        try await fingers(.push(middle(map), to: middle(map, right: 90, down: 60), for: 0.6)).value
        XCTAssertFalse(app.buttons["Show the whole map"].firstMatch.isSelected, "A moved map is not the whole map any more")
        map.pinch(withScale: 2, velocity: 2); try await wait(0.6)
        XCTAssertNotEqual(before, app.screenshot().pngRepresentation)
        try tap("Show the whole map")
        XCTAssertTrue(app.buttons["Show the whole map"].firstMatch.isSelected)
        try tap("Follow the duck"); XCTAssertTrue(app.buttons["Follow the duck"].firstMatch.isSelected)
    }
    func testTapASpotAndSendTheDuck() async throws {
        try await open()
        middleTap(right: 60, down: 40)
        let send = app.buttons["Send Duck here"].firstMatch; try need(send)
        send.tap()
        try await eventually("the trip runs") { (try await self.sim.state().at("control.combo.steps") as? [String])?.contains { $0.hasPrefix("go to") } == true }
        try await eventually("it walks", within: 10) { try await self.sim.state().walks }
        try tap("Stop all ducks")
        try await eventually("Stop ends the trip") { try await self.sim.state().at("control.combo.steps") == nil }
        try await eventually("it stands") { try await !self.sim.state().walks }
    }
    private func middleTap(right: CGFloat, down: CGFloat) { map.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).withOffset(CGVector(dx: right, dy: down)).tap() }
    /// Without a model the agent cannot name places, and the page says so instead of doing nothing.
    func testNameAPlace() async throws {
        try await open()
        middleTap(right: 50, down: 50); try tap("Name this place")
        try need(app.navigationBars["Name this place"].firstMatch); try need(text("no agent model yet"))
        XCTAssertFalse(app.buttons["Ask the agent to name it"].firstMatch.isEnabled)
        try tap("Close"); try need(app.buttons["Send Duck here"].firstMatch); try tap("Close")
        try need(app.buttons["Wander"].firstMatch)
    }
    func testWander() async throws {
        try await open()
        try tap("Wander"); try need(app.alerts.firstMatch); app.alerts.buttons["Cancel"].firstMatch.tap(); try await wait(0.6)
        var games = try await sim.state().at("games") as? [String]; XCTAssertEqual(games, [], "Cancel starts nothing")
        try tap("Wander"); app.alerts.buttons["Wander"].firstMatch.tap()
        try await eventually("it wanders") { games = try await self.sim.state().at("games") as? [String]; return games?.contains("solo") == true }
        try tap("Stop wandering")
        try await eventually("it stopped") { (try await self.sim.state().at("games") as? [String])?.isEmpty == true }
        try need(app.buttons["Wander"].firstMatch)
    }
    func testLookAroundAndExplore() async throws {
        try await open()
        try tap("Look around")
        try await eventually("it looks around") { try await self.sim.state().at("control.combo.steps") != nil }
        try tap("Stop all ducks")
        try await eventually("Stop ends it") { try await self.sim.state().at("control.combo.steps") == nil }
        try await eventually("it can explore") { self.app.buttons["Explore"].firstMatch.isEnabled }
        try tap("Explore")
        try await eventually("it explores") { try await self.sim.state().at("control.combo.steps") != nil }
        try tap("Stop all ducks")
        try await eventually("Stop ends it") { try await self.sim.state().at("control.combo.steps") == nil }
    }
    func testForgetAsksFirst() async throws {
        try await open()
        app.navigationBars.buttons["More"].firstMatch.tap(); try tap("Forget the map…")
        try need(app.alerts.firstMatch); app.alerts.buttons["Cancel"].firstMatch.tap(); try await wait(0.4)
        app.navigationBars.buttons["More"].firstMatch.tap(); try tap("Forget the map…")
        app.alerts.buttons["Forget the map"].firstMatch.tap()
        try need(text("The map starts again"))
    }
    func testListLegendAndDistances() async throws {
        try await open()
        try tap("What the marks mean"); try need(text("Walls and furniture")); try tap("What the marks mean")
        try tap("What is on the map"); try need(app.navigationBars["On the map"].firstMatch); try tap("Done")
        app.segmentedControls.buttons["Distances"].firstMatch.tap(); try await wait(1)
        XCTAssertTrue(app.segmentedControls.buttons["Distances"].firstMatch.isSelected)
        app.segmentedControls.buttons["Map"].firstMatch.tap(); try need(map)
    }
}
