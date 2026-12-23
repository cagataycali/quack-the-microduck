import Foundation
import Testing
@testable import QuackKit

struct ErrandTests {
    @Test func walksStayShort() {
        #expect(Steps.walk("forward", speed: 0.4) == "walk forward 2")
        #expect(Steps.walk("forward", seconds: 120, speed: 0.4) == "walk forward 10")
        #expect(Steps.walk("left", seconds: 0, speed: 0.4) == "walk left 0.5")
        // One metre: 2.5 s ahead, longer when it goes back or sideways.
        #expect(Steps.walk("forward", seconds: 9, metres: 1, speed: 0.4) == "walk forward 2.5")
        #expect(Steps.walk("backward", metres: 1, speed: 0.4) == "walk backward 3.3")
        #expect(Steps.walk("forward", metres: .infinity, speed: 0) == "walk forward 2")
        #expect(abs(Steps.reach("forward", speed: 0.4) - 4) < 0.001)
    }
    @Test func turnsAndLooks() {
        #expect(Steps.turn("left") == "turn left 90 degrees")
        #expect(Steps.turn("right", degrees: 900) == "turn right 360 degrees")
        #expect(Steps.look("down") == "look down")
        #expect(Steps.look("left", degrees: 20) == "look left 20 degrees")
        #expect(Steps.look("ahead", degrees: 20) == "look ahead")
    }
    @Test func placesByNameOrSpot() {
        #expect(Steps.go(to: Place(name: "Front door", x: 1, y: 2)) == "go to front door")
        #expect(Steps.go(to: Place(name: "Mia's bed", x: 1, y: -2.128)) == "go to 1.00 -2.13")
        #expect(Steps.go(to: Place(name: "Left", x: 0, y: 0)) == "go to 0.00 0.00")
        #expect(Steps.go(to: Place(name: "Küche", x: 0.5, y: 0)) == "go to 0.50 0.00")
    }
    @Test func splitsWhatPeopleSay() {
        #expect(Steps.split("Walk forward 2, look left and then chirp.") == ["Walk forward 2", "look left", "chirp"])
        #expect(Steps.split("  ,; ").isEmpty)
        #expect(Steps.split("stand") == ["stand"])
    }
    @Test func tellsHowItWent() throws {
        func row(_ kind: String, _ text: String, actor: String = "operator", duck: String = "Pip") -> Row { Row(id: 1, ts: 0, kind: kind, actor: actor, text: text, duck: duck) }
        #expect(try Remote.outcome([row("combo", "turn left 90°"), row("drive", "Walking in a combo"), row("drive", "Turned 88° of 90°")], of: "Pip") == "Turned 88° of 90°")
        #expect(try Remote.outcome([row("drive", "Walking in a combo")], of: "Pip") == "")
        #expect(throws: QuackError.refused("Stopped at walk forward 2 s. It fell.")) {
            try Remote.outcome([row("warning", "Stopped at walk forward 2 s. It fell.", actor: "system")], of: "Pip")
        }
        // Another duck's trouble is not ours.
        #expect(try Remote.outcome([row("warning", "Stopped at sit. No.", actor: "system", duck: "Dot")], of: "Pip") == "")
    }
    @Test func namesWhatItSees() {
        func seen(_ labels: String...) -> [Seen] { labels.map { Seen(label: $0, box: [], score: 1) } }
        #expect(Remote.seen(seen("person", "orange", "person")) == "I see a person and an orange.")
        #expect(Remote.seen([]).contains("do not recognise"))
    }
    @Test func aBigFlockStillFitsInOneMessage() {
        let moves = (0..<100).map { Move(name: "a_move_from_a_policy_\($0)", label: "A move from a policy \($0)", seconds: 2.5, about: String(repeating: "long ", count: 80), source: "https://example.com/some/policy", travel: 0.123, height: 0.045) }
        let ducks = (0..<3).map { Catalog.Entry(Duck(about: About(id: "duck\($0)", name: "Duck \($0)", moves: moves))) }
        #expect(WristWire.pack(WristPairing(dashboard: nil, catalog: Catalog(ducks: ducks).light)).count < 64_000)
    }
    @Test func catalogKnowsWhoIsMeant() {
        func duck(_ id: String, moves: [String]) -> Catalog.Entry { .init(Duck(about: About(id: id, name: id, expressions: ["yes"], moves: moves.map { Move(name: $0, label: $0) }))) }
        let c = Catalog(ducks: [duck("a", moves: []), duck("b", moves: ["hop"]), duck("c", moves: ["hop", "bow"])])
        #expect(c.moves.map(\.name) == ["hop", "bow"] && c.expressions == ["yes"])
        #expect(c.duck(nil, last: "a")?.id == "a")
        #expect(c.duck(nil, last: "a") { $0.moves.contains { $0.name == "hop" } }?.id == "b")
        #expect(c.duck("c", last: "a")?.id == "c" && c.duck("x", last: "a") == nil)
    }
}

/// Against a local dashboard with a simulated duck: `QUACK_TEST_URL`.
@MainActor @Suite(.serialized, .enabled(if: ProcessInfo.processInfo.environment["QUACK_TEST_URL"] != nil))
struct ErrandLiveTests {
    func linked(_ body: () async throws -> Void) async throws {
        let flock = Flock(API(Dashboard(url: URL(string: ProcessInfo.processInfo.environment["QUACK_TEST_URL"]!)!, token: "")))
        flock.start(); Remote.shared = flock
        defer { flock.stop(); Remote.shared = nil }
        for _ in 0..<100 where flock.connection != .open || flock.about.isEmpty { try await Task.sleep(for: .milliseconds(50)) }
        try await body()
    }
    @Test func turnsAndSaysSo() async throws {
        try await linked {
            var seen: [Int] = []
            let done = try await Remote.run(["look down", Steps.turn("left", degrees: 30)]) { at, _ in seen.append(at) }
            #expect(done.finished && done.text.hasPrefix("Turned"), "\(done)")
            #expect(Set(seen) == [0, 1])
        }
    }
    @Test func saysWhyNot() async throws {
        try await linked {
            await #expect(throws: QuackError.self) { try await Remote.run(["go to nowhere at all"]) }
            await #expect(throws: QuackError.self) { try await Remote.see("What do you see?") }
            await #expect(throws: QuackError.self) { try await Remote.thinker(true) }
            let said = try await Remote.ask("Battery?", duck: nil)
            #expect(said.contains("%"))
        }
    }
    /// Without a link nothing is known of the duck. It must not claim that the duck got there.
    @Test func aWalkEndsWithTheLinkItUses() async throws {
        let address = Dashboard(url: URL(string: ProcessInfo.processInfo.environment["QUACK_TEST_URL"]!)!, token: "")
        let watcher = Flock(API(address)); watcher.start(); defer { watcher.stop() }
        for asked in [{ _ = try await Remote.run(["walk forward 9"]) }, { _ = try await Remote.perform(["walk forward 9"]) }] as [@MainActor @Sendable () async throws -> Void] {
            try await linked {
                let own = try #require(Remote.shared)
                let walk = Task { try await asked() }
                for _ in 0..<200 where watcher.about.isEmpty || watcher.ducks[0].live.control.combo == nil { try await Task.sleep(for: .milliseconds(50)) }
                #expect(watcher.ducks[0].live.control.combo != nil, "it never walked")
                own.stop()
                await #expect(throws: QuackError.refused("The link to \(watcher.ducks[0].name) broke. It stops by itself.")) { try await walk.value }
                for _ in 0..<200 where watcher.ducks[0].live.control.combo != nil { try await Task.sleep(for: .milliseconds(50)) }
                #expect(watcher.ducks[0].live.control.combo == nil)
            }
        }
    }
    @Test func runsOutOfTime() async throws {
        try await linked {
            let late = try await Remote.run(["wait 5"], within: 0.5)
            #expect(!late.finished && late.text.contains("still busy"))
            _ = try await Remote.stop()
        }
    }
    /// What the intents send besides steps: the light, a game and its end, and the news for the widgets.
    @Test func lightGameAndNews() async throws {
        try await linked {
            let flock = try #require(Remote.shared)
            _ = try await Remote.act("light", ["on": true, "level": 0.5, "name": .string("red")])
            try await Task.sleep(for: .seconds(0.5))
            _ = try await Remote.act("light", ["on": false])
            try await Task.sleep(for: .seconds(0.5))
            _ = try await Remote.act("play", ["name": "ball", "on": true, "alone": true])
            for _ in 0..<40 where flock.ducks[0].live.games.isEmpty { try await Task.sleep(for: .milliseconds(50)) }
            #expect(!flock.ducks[0].live.games.isEmpty)
            let playing = try await Glance.load(flock.api)
            #expect(playing.birds.first?.doing.isEmpty == false && playing.birds.first?.battery != nil)
            _ = try await flock.send("play", ["on": false], to: { _ in true }, ids: [flock.ducks[0].id])
            for _ in 0..<40 where !flock.ducks[0].live.games.isEmpty { try await Task.sleep(for: .milliseconds(50)) }
            #expect(flock.ducks[0].live.games.isEmpty)
            // The names offered to Siri are steps the dashboard takes.
            let entry = Catalog.Entry(flock.ducks[0], places: []), settings = try await flock.api.settings()
            let steps = [entry.expressions.first, settings.sounds.first].compactMap { $0 }
            #expect(steps.count == 2)
            let done = try await Remote.run(steps)
            #expect(done.finished, "\(done)")
        }
    }
    /// Siri on the watch offers the same names. They travel with the key, and WatchConnectivity takes 64 KB at most.
    @Test func theWatchGetsTheNames() async throws {
        let both = try await WristLiveTests.pair(), flock = both.flock
        defer { both.end(); Catalog.clear() }
        var names = Catalog(ducks: flock.ducks.map { Catalog.Entry($0) }, sounds: try await flock.api.settings().sounds)
        names.liked = ["sound:" + names.sounds[0]]
        names.save()
        let sent = WristWire.pack(both.relay.pairing)
        #expect(sent.count < 60_000, "\(sent.count) bytes")
        Catalog.clear()
        var told = false
        both.watch.onCatalog = { told = true }
        both.watch.paired(try #require(WristWire.open(WristPairing.self, sent)))
        #expect(told && Catalog.saved() == names.light && !names.expressions.isEmpty)
    }
    @Test func stoppedByAPerson() async throws {
        try await linked {
            async let walk = Remote.run(["wait 6"])
            try await Task.sleep(for: .seconds(1))
            _ = try await Remote.stop()
            do { _ = try await walk; Issue.record("It should say that it was stopped") } catch { #expect(error.localizedDescription.contains("Stop")) }
        }
    }
}
