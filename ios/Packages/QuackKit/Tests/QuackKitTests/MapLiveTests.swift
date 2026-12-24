#if os(macOS)
import Foundation
import Testing
@testable import QuackKit

/// The map and telemetry against the real dashboard from `..`, with its simulated duck.
@MainActor @Suite(.serialized, .enabled(if: ProcessInfo.processInfo.environment["QUACK_TEST_URL"] != nil))
struct MapLiveTests {
    let url = URL(string: ProcessInfo.processInfo.environment["QUACK_TEST_URL"] ?? "http://127.0.0.1:1")!
    var api: API { API(Dashboard(url: url, token: "")) }

    /// A connected flock whose one duck is ours to move and whose map is watched.
    private func ready(_ body: (Flock, String) async throws -> Void) async throws {
        let flock = Flock(api)
        flock.start(); defer { flock.stop() }
        try await until("connected") { flock.connection == .open && !flock.about.isEmpty }
        let id = flock.about[0].id
        flock.show(id); flock.watch("map test", .map)
        try await Remote.takeControls(of: id, on: flock)
        try await until("a map") { flock.grids[id] != nil && flock.duck(id)?.live.map?.seen?.pose != nil && flock.duck(id)?.ready == true }
        try await body(flock, id)
        try await stop(flock, id)
    }
    private func stop(_ flock: Flock, _ id: String) async throws {
        let before = flock.duck(id)!.live.control.epoch
        _ = await flock.halt()
        // The answer comes before the next state does; until then the duck still looks ready.
        try await until("ready after Stop") { flock.duck(id).map { $0.live.control.epoch > before && $0.ready } == true }
    }
    private func until(_ what: String, within seconds: Double = 40, _ done: () -> Bool) async throws {
        let end = ContinuousClock.now + .seconds(seconds)
        while !done() {
            guard ContinuousClock.now < end else { Issue.record("Never happened: \(what)"); throw QuackError.refused("Never happened: \(what)") }
            try await Task.sleep(for: .milliseconds(60))
        }
    }
    private func go(_ step: String, _ flock: Flock, _ id: String) async throws -> String {
        try await flock.send("combo", ["steps": .array([.string(step)])], to: { $0.id == id })
    }
    /// Only an agent with a model can name places, and a camera makes sightings, so the test writes them where the server keeps them.
    private func remember(_ sql: String) throws {
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent("quack-sim-\(url.port ?? 0)/data/preview/memory.db")
        let job = Process()
        job.executableURL = URL(fileURLWithPath: "/usr/bin/sqlite3")
        job.arguments = ["-cmd", ".timeout 3000", folder.path, sql]
        try job.run(); job.waitUntilExit()
        #expect(job.terminationStatus == 0)
    }

    @Test func sendsTheDuckToAPoint() async throws {
        try await ready { flock, id in
            @MainActor func pose() -> MapSpot { MapStatus.pose(flock.duck(id)!, grid: flock.grids[id])!.spot }
            // Somewhere half a metre away that is open floor in the pretend room.
            let goal = MapSpot(pose().x > 0 ? pose().x - 0.5 : pose().x + 0.5, pose().y)
            let said = try await go(MapTrip.step(to: goal), flock, id)
            #expect(said.contains("Combo started") && said.contains("go to"))
            try await until("a route") { MapTrip.length(flock.duck(id)?.live.map?.route ?? []) > 0.1 }
            #expect(flock.duck(id)?.live.control.combo != nil)
            // A second trip takes the place of the first. The way back to the goal is the third.
            let away = String(format: "%.2f", goal.y + 0.3)
            @MainActor func goesAway() -> Bool? { flock.duck(id)?.live.control.combo?.steps.first?.contains(away) }
            for (to, second) in [(MapSpot(goal.x, goal.y + 0.3), true), (goal, false)] {
                let said = try await go(MapTrip.step(to: to), flock, id)
                #expect(said.contains("Combo started") || said.contains("Next"))
                try await until("the newer trip") { goesAway() == second }
            }
            try await until("the end of the trip", within: 90) { flock.duck(id)?.live.control.combo == nil }
            #expect(pose().distance(to: goal) < 0.25)
        }
    }
    @Test func looksAroundExploresAndWanders() async throws {
        try await ready { flock, id in
            #expect(try await go(MapTrip.lookAround, flock, id).contains("look all around"))
            try await stop(flock, id)
            #expect(try await go(MapTrip.explore, flock, id).contains("explore"))
            try await stop(flock, id)
            _ = try await flock.send("play", ["name": "solo", "on": true, "alone": true], to: { $0.id == id })
            try await until("wandering") { flock.duck(id)?.live.games.contains(.solo) == true }
            _ = try await flock.send("play", ["name": "solo", "on": false, "alone": true], to: { $0.id == id })
            try await until("the end of wandering") { flock.duck(id)?.live.games.isEmpty == true }
        }
    }
    @Test func placesAndSightingsAndForgetting() async throws {
        try await ready { flock, id in
            let now = Date.now.timeIntervalSince1970
            try remember("""
                INSERT OR REPLACE INTO places VALUES ('\(id)','Kitchen door',0.4,0.3,\(now));
                INSERT INTO sightings(duck,label,x,y,from_x,from_y,bearing,first,last,seen,score) VALUES ('\(id)','cat',-0.3,0.5,0,0,0,\(now - 60),\(now - 30),2,0.8);
                """)
            try await until("the place and the cat") { flock.duck(id)?.live.map?.places.isEmpty == false && flock.duck(id)?.live.map?.sightings.isEmpty == false }
            let map = flock.duck(id)!.live.map!, kitchen = map.places[0], cat = map.sightings[0]
            #expect(kitchen.name == "Kitchen door" && kitchen.spot == MapSpot(0.4, 0.3) && cat.label == "cat" && abs(cat.last - now + 30) < 1)
            // Both are found by name, and the dashboard says that name while the duck walks.
            #expect(try await go(MapTrip.step(to: kitchen), flock, id).lowercased().contains("go to kitchen door"))
            try await stop(flock, id)
            #expect(try await go(MapTrip.step(to: cat, among: map.sightings, places: map.places), flock, id).contains("go to the cat"))
            _ = await flock.halt()

            let answer = try await api.firmware(id, "map.wipe")
            #expect(answer["keyframes"].int != nil)
            try await until("an empty map") { flock.duck(id)?.live.map?.places.isEmpty == true && flock.duck(id)?.live.map?.sightings.isEmpty == true }
            #expect((flock.duck(id)?.live.map?.seen?.keyframes ?? 9) <= 1)
        }
    }
    /// The preview's agent has no model and cannot name places. The app has to notice that instead of claiming it worked.
    @Test func namingAsksTheAgent() async throws {
        try await ready { flock, id in
            let settings = try await api.settings()
            #expect(settings.agent?.current?.id == "local")
            var parts: [Part] = []
            for try await part in api.ask(MapTrip.name(MapSpot(0.2, 0.2), "desk", duck: flock.about[0].name), peer: flock.peer) { Part.add(part, to: &parts) }
            #expect(!parts.isEmpty)
            #expect(flock.duck(id)?.live.map?.places.contains { $0.name == "desk" } == false)
        }
    }
    @Test func distancesAndDiagnostics() async throws {
        try await ready { flock, id in
            flock.watch("map test", .depth); flock.watch("map test 2", .diagnostics)
            try await until("distances") { flock.duck(id)?.live.depth?.seen != nil && flock.duck(id)?.live.diagnostics != nil }
            let depth = flock.duck(id)!.live.depth!.seen!
            #expect(depth.rows == 8 && depth.cols == 8 && depth.nearest != nil)
            #expect(flock.duck(id)?.live.diagnostics?["model"]["trunk_height_m"].double != nil)
            #expect(flock.duck(id)?.live.safety?.lean != nil && flock.duck(id)?.live.limbs[1].joints[2].measured != nil)
            var readings = Readings()
            readings.add(flock.duck(id)!.live, at: .now)
            #expect(Readings.Value.allCases.allSatisfy { !readings[$0].isEmpty })
        }
    }
    @Test func recordsAndReplays() async throws {
        try await ready { flock, id in
            let before = try await api.takes(id)
            _ = try await api.takes(id, record: true)
            try await until("recording") { flock.duck(id)?.live.recording != nil }
            await #expect(throws: QuackError.self) { try await api.takes(id, record: true) }
            try await until("a second of it", within: 30) { (flock.duck(id)?.live.recording ?? 0) > 1.3 }
            let after = try await api.takes(id, record: false)
            #expect(after.count == before.count + 1)
            let take = try #require(after.first { t in !before.contains { $0.id == t.id } })
            let replay = try await api.replay(take, duck: id)
            #expect(replay.frames.count > 2 && replay.frames[0].joints?.count == 15 && replay.length > 1 && replay.frames.last?.spot != nil)
            #expect(replay.duck(flock.about[0], at: 0.5).live.joints?.count == 15 && !replay.chapters().isEmpty)
            let file = try await api.takeFile(take, duck: id)
            #expect(try Data(contentsOf: file).count > 1000)
            #expect(try await api.delete(take: take.id, duck: id).count == before.count)
            await #expect(throws: QuackError.self) { try await api.replay(take, duck: id) }
        }
    }
}
#endif
