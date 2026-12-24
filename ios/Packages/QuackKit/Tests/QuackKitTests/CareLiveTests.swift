import Foundation
import Testing
@testable import QuackKit

private let sim = ProcessInfo.processInfo.environment["QUACK_TEST_URL"].flatMap(URL.init)

@MainActor private func connected(_ api: API, _ body: (Flock) async throws -> Void) async throws {
    let flock = Flock(api)
    flock.start(); defer { flock.stop() }
    for _ in 0..<200 where flock.connection != .open || flock.about.isEmpty { try await Task.sleep(for: .milliseconds(50)) }
    try #require(flock.connection == .open)
    try await body(flock)
}

/// Care and Runs against the real dashboard with its simulated duck.
@MainActor @Suite(.serialized, .enabled(if: sim != nil))
struct CareLiveTests {
    let api = API(Dashboard(url: sim ?? URL(string: "http://127.0.0.1:1")!, token: ""))

    @Test func aSimulatedDuckAnswersWhatItCan() async throws {
        try await connected(api) { flock in
            let id = flock.about[0].id, desk = CareDesk(flock)
            #expect(try await api.links(id).sim)
            let health = CareHealth(try await desk.ask(id, "robot.health"))
            #expect(health.healthy == true && health.percent != nil)
            let life = CareLife(try await desk.ask(id, "robot.vetbook"))
            #expect(life.awake >= 0 && !life.facts.isEmpty)
            // What only a real duck has is refused with a reason, not with an empty answer.
            await #expect(throws: QuackError.self) { try await desk.ask(id, "net.status") }
            await #expect(throws: QuackError.self) { try await self.api.supportReport(id) }
        }
    }

    @Test func aRunFromCommandToExport() async throws {
        try await connected(api) { flock in
            let id = flock.about[0].id
            flock.show(id)
            try await Remote.takeControls(of: id, on: flock)
            _ = try await flock.send("head", ["yaw": 20, "pitch": 0, "roll": 0, "neck": 0])
            for _ in 0..<150 where (try await api.runs().runs.first?.frames ?? 0) < 5 { try await Task.sleep(for: .milliseconds(100)) }
            _ = await flock.halt()
            let shelf = RunShelf(api)
            // A run ends a few seconds after its last command.
            for _ in 0..<100 {
                await shelf.refresh()
                if shelf.runs.contains(where: { $0.seconds > 0 && !(shelf.info?.active.contains(id) ?? false) }) { break }
                try await Task.sleep(for: .milliseconds(500))
            }
            #expect(shelf.trouble == nil && shelf.info?.enabled == true && (shelf.info?.free ?? 0) > 0)
            let run = try #require(shelf.runs.first { $0.seconds > 0 })
            #expect(run.duck == id && run.mode == "sim" && !shelf.days().isEmpty)

            let detail = try await api.detail(run: run.id)
            #expect(detail.samples.count > 3 && detail.samples[0].joints?.count == 15 && detail.steps.contains { $0.action == "head" })
            #expect(detail.duck(at: 0.3).live.joints != nil)

            let rated = try await api.review(run.id, task: "Look left", outcome: "partial", note: "From the phone's test")
            #expect(rated.outcome == "partial" && rated.note == "From the phone's test")
            shelf.put(rated)
            await shelf.choose(.init(outcome: "partial"))
            #expect(shelf.runs.map(\.id).contains(run.id))
            await shelf.choose(.init(outcome: "failure"))
            #expect(!shelf.runs.map(\.id).contains(run.id))
            await shelf.choose(.init(source: run.source, text: "look left"))
            #expect(shelf.shown.map(\.id).contains(run.id))

            let zip = try await api.save("/api/runs/export", query: ["id": run.id], as: "one.zip")
            #expect(try Data(contentsOf: zip).prefix(2) == Data("PK".utf8))
            let all = try await api.save("/api/runs/export", query: ["duck": id, "outcome": "partial"], as: "some.zip")
            #expect(try Data(contentsOf: all).count > 200)
            API.tidy()
            #expect(!FileManager.default.fileExists(atPath: zip.path()))
            // A video nobody recorded is an error, not an empty file.
            await #expect(throws: QuackError.self) { try await self.api.save("/api/runs/\(run.id)/video", as: "none.mp4") }

            await shelf.choose(.init())
            try await shelf.set(camera: false)
            await shelf.refresh()
            #expect(shelf.info?.camera == false && shelf.info?.enabled == true)
            try await shelf.set(camera: true)

            try await shelf.delete(run.id)
            await shelf.refresh()
            #expect(!shelf.runs.map(\.id).contains(run.id))
            await #expect(throws: QuackError.self) { try await self.api.detail(run: run.id) }
        }
    }
    /// Only looks: a sync sends to Hugging Face, and a test never does.
    @Test func syncProgressCanBeRead() async throws {
        let now = try await api.syncProgress()
        #expect(!now.running && now.part == 0)
        await #expect(throws: QuackError.self) { try await self.api.sync(.init(repo: "not a name"), count: 1) }
    }
}

/// Starts the real dashboard with its LabDuck, a pretend real robot, for the calls a simulated duck refuses.
/// `scripts/fake_robot.py` cannot reach anything beyond this Mac.
private struct CareRobot: SuiteTrait, TestScoping {
    static let port = (sim?.port ?? 8200) + 1600
    static let api = API(Dashboard(url: URL(string: "http://127.0.0.1:\(port)")!, token: "fake-robot-key"))
    func provideScope(for test: Test, testCase: Test.Case?, performing function: @Sendable () async throws -> Void) async throws {
        try run("--empty", "--fast")
        defer { try? run("stop") }
        try await function()
    }
    private func run(_ words: String...) throws {
        let here = URL(filePath: #filePath), script = (0..<5).reduce(here) { url, _ in url.deletingLastPathComponent() }.appending(path: "scripts/fake_robot.py")
        let p = Process(), out = Pipe()
        p.executableURL = URL(filePath: "/usr/bin/python3"); p.arguments = [script.path(), "\(Self.port)"] + words; p.standardOutput = out; p.standardError = out
        try p.run(); p.waitUntilExit()
        if p.terminationStatus != 0 { throw QuackError.refused("The pretend robot did not start: " + String(decoding: out.fileHandleForReading.availableData, as: UTF8.self)) }
    }
}

@MainActor @Suite(.serialized, .enabled(if: sim != nil), CareRobot())
struct CareRobotTests {
    let api = CareRobot.api
    private func robot(_ body: (CareDesk, String) async throws -> Void) async throws {
        try await connected(api) { flock in
            let id = try #require(flock.about.first { $0.mode == .robot }?.id)
            flock.show(id)
            for _ in 0..<100 where flock.duck(id)?.live.online != true { try await Task.sleep(for: .milliseconds(100)) }
            try await body(CareDesk(flock), id)
        }
    }

    /// What Siri does before a command: with motion off, a real duck stays as it is until a person switches it on.
    @Test func siriLeavesMotionOff() async throws {
        try await robot { desk, id in
            let flock = desk.flock
            _ = await flock.halt([id], release: true)
            for _ in 0..<100 where flock.duck(id)?.live.control.armed != false { try await Task.sleep(for: .milliseconds(50)) }
            let duck = try #require(flock.duck(id))
            #expect(duck.live.control.shared && duck.mood.text == "Motion off" && duck.canEnable)
            await #expect(throws: QuackError.refused("Motion is off for \(duck.name). Switch motion on in Quack first.")) { try await Remote.takeControls(of: id, on: flock) }
            #expect(!(await flock.halt()).hasPrefix("Stop unconfirmed"), "Stop needs no motion")
            await flock.nextState()
            #expect(flock.duck(id)?.live.control.armed == false)
            try await flock.enable(ids: [id])
            try await Remote.takeControls(of: id, on: flock)
            // Stop leaves it on, for everybody.
            _ = await flock.halt()
            await flock.nextState()
            #expect(flock.duck(id)?.live.control.armed == true)
        }
    }
    @Test func everythingThatOnlyReads() async throws {
        try await robot { desk, id in
            let links = try await api.links(id)
            #expect(!links.sim && links.radio && links.link == "wifi" && !links.tags.isEmpty)
            #expect(CareHealth(try await desk.ask(id, "robot.health")).busText != nil)
            #expect(!CareLife(try await desk.ask(id, "robot.vetbook")).motors.isEmpty)
            #expect(!CarePolicies(try await desk.ask(id, "robot.policies")).slots.isEmpty)
            #expect(!CareSkill.list(try await desk.ask(id, "robot.skills")).isEmpty)
            #expect(!CareProgram.list(try await desk.ask(id, "update.status")).isEmpty)
            #expect(!CareRelease.list(try await desk.ask(id, "update.listInstalled", ["component": "daemon"])).isEmpty)
            let log = CareAttempt.list(try await desk.ask(id, "update.log"))
            let past = try #require(log.compactMap(\.run).first)
            #expect(!CareAttempt.transcript(try await desk.ask(id, "update.show", ["run": .number(Double(past))])).isEmpty)
            #expect(CareSystem(try await desk.ask(id, "os.status")).phase == "idle")
            #expect(!CareUnit.list(try await desk.ask(id, "system.services")).isEmpty)
            #expect(try await desk.ask(id, "system.logs", ["unit": "robotd.service", "lines": 200, "boot": 0])["lines"].array?.isEmpty == false)
            #expect(try await desk.ask(id, "system.info")["name"].string != nil)
            #expect(!CareNet(try await desk.ask(id, "net.status")).ssid.isEmpty)
            #expect(CareAccount(try await desk.ask(id, "account.status")).name != nil)
            #expect(try await desk.ask(id, "telemetry.status")["enabled"].bool != nil)
            #expect(!CarePad.list(try await desk.ask(id, "pad.status")["pads"]).isEmpty)
            #expect(!CareBinding.list(try await desk.ask(id, "pad.bindings")).isEmpty)
            #expect(CareEdition(try await desk.ask(id, "policy.check")).suggested != nil)
            for detector in ["duck", "person"] { #expect(CareEdition(try await desk.ask(id, "detector.check", ["detector": .string(detector)])).suggested != nil) }
            #expect(try await desk.ask(id, "policy.search", ["query": "walk"])["models"].array?.isEmpty == false)
            #expect(try await desk.ask(id, "hello").object != nil)
            #expect(try await desk.ask(id, "media.stream").object != nil)
            #expect(try await api.supportReport(id).count > 500)
        }
    }
    @Test func theLiveReadings() async throws {
        try await robot { desk, id in
            // The dashboard sends only what is watched now, so each one is looked at while it is watched.
            @MainActor func arrives(_ sense: Sense, _ there: (Live) -> Bool) async throws -> Bool {
                desk.flock.watch("care test", sense); defer { desk.flock.watch("care test", nil) }
                for _ in 0..<80 {
                    if let live = desk.flock.duck(id)?.live, there(live) { return true }
                    try await Task.sleep(for: .milliseconds(100))
                }
                return false
            }
            let sensors = try await arrives(.diagnostics) { $0.diagnostics?["odom"].object != nil }
            let head = try await arrives(.imu) { $0.imu != nil }, pad = try await arrives(.pad) { $0.pad != nil }
            #expect(sensors && head && pad)
        }
    }
    @Test func power() async throws {
        try await robot { desk, id in
            for (call, params) in [("robot.enable", [:]), ("robot.enable", ["on": false]), ("robot.init", [:]), ("robot.rest", [:]), ("robot.relax", [:]), ("robot.rebootMotors", ["ids": [23, 24]]), ("robot.rebootMotors", ["ids": []]), ("system.reboot", [:]), ("robot.shutdown", [:])] as [(String, JSON)] {
                _ = try await desk.ask(id, call, params)
            }
            #expect(try await api.getUp(id, peer: desk.flock.peer).isEmpty == false)
        }
    }
    @Test func nameNetworkAndAccount() async throws {
        try await robot { desk, id in
            _ = try await desk.ask(id, "system.setName", ["name": "Test duck"])
            _ = try await desk.ask(id, "system.setLooks", ["colour": "sky", "pattern": "stars"])
            let info = try await desk.ask(id, "system.info")
            #expect(info["name"].string == "Test duck" && info["looks"]["pattern"].string == "stars")

            let seen = CareNetwork.list(try await desk.ask(id, "net.scan"))
            #expect(seen.count > 1)
            _ = try? await desk.ask(id, "net.connect", ["ssid": "Garden", "psk": "wrong"])
            #expect(CareNet(try await desk.ask(id, "net.status")).ssid != "Garden")
            _ = try await desk.ask(id, "net.connect", ["ssid": "Garden"])
            #expect(CareNet(try await desk.ask(id, "net.status")).ssid == "Garden")
            _ = try await desk.ask(id, "net.forget", ["ssid": .string(seen[0].ssid)])
            #expect(CareNetwork.list(try await desk.ask(id, "net.scan")).first { $0.ssid == seen[0].ssid }?.saved == false)

            _ = try await desk.ask(id, "account.logout")
            #expect(CareAccount(try await desk.ask(id, "account.status")).name == nil)
            #expect(CareAccount.Login(try await desk.ask(id, "account.login", ["force": true]))?.page != nil)
            #expect(try await desk.ask(id, "telemetry.set", ["enabled": false])["enabled"].bool == false)
        }
    }
    @Test func policiesPadPhotosAndTags() async throws {
        try await robot { desk, id in
            let slot = try #require(CarePolicies(try await desk.ask(id, "robot.policies")).slots.first { $0.id != "walk" && $0.isOn })
            for params in [["slot": .string(slot.id), "disable": true], ["slot": .string(slot.id)], ["reset_all": true]] as [JSON] { _ = try await desk.ask(id, "robot.loadPolicy", params) }
            _ = try await desk.ask(id, "robot.reloadPolicies")
            _ = try await desk.ask(id, "robot.setMode", ["mode": "roller"])
            #expect(CarePolicies(try await desk.ask(id, "robot.policies")).roller)
            _ = try await desk.ask(id, "robot.setMode", ["mode": "walk"])
            _ = try await desk.ask(id, "robot.setSkill", ["name": "hop", "duration": 1.5, "command": [0, 0, 1], "entry_pose": "standing", "chain": true])
            #expect(CareSkill.list(try await desk.ask(id, "robot.skills")).first { $0.id == "hop" }?.overridden == true)
            _ = try await desk.ask(id, "robot.removeSkill", ["name": "hop"])
            _ = try await desk.ask(id, "policy.install", ["version": "v4"])
            #expect(CareEdition(try await desk.ask(id, "policy.check")).installed == "v4")
            _ = try await desk.ask(id, "detector.install", ["detector": "duck", "version": "v2"])

            let button = try #require(CareBinding.list(try await desk.ask(id, "pad.bindings")).first)
            _ = try await desk.ask(id, "pad.bind", ["button": .string(button.id), "skill": "kick"])
            _ = try await desk.ask(id, "pad.bind", ["button": .string(button.id)])
            let pad = try #require(CarePad.list(try await desk.ask(id, "pad.status")["pads"]).first)
            _ = try await desk.ask(id, "pad.forget", ["mac": .string(pad.id)])
            #expect(CarePad.list(try await desk.ask(id, "pad.status")["pads"]).isEmpty)
            _ = try await desk.ask(id, "pad.pair")

            let photos = CarePhoto.list(try await desk.ask(id, "photo.list")), first = try #require(photos.first)
            let small = try await api.photo(id, first.id, small: true), full = try await api.photo(id, first.id, small: false)
            #expect(small.prefix(2) == Data([0xFF, 0xD8]) && full.count > small.count)
            _ = try await desk.ask(id, "photo.delete", ["name": .string(first.id)])
            #expect(CarePhoto.list(try await desk.ask(id, "photo.list")).count == photos.count - 1)

            #expect(try await desk.ask(id, "nfc.write", ["text": "walk_mode"])["written"].bool == true)
            #expect(!CareTag(try await desk.ask(id, "nfc.read"), known: [:]).facts.isEmpty)
            for on in [true, false] { _ = try await desk.ask(id, "nfc.hold", ["on": .bool(on)]) }

            _ = try await desk.ask(id, "robot.vetbookNote", ["text": "A test"])
            #expect(CareLife(try await desk.ask(id, "robot.vetbook")).diary.first?.text == "A test")
        }
    }
    /// The whole way of an update: offered, checked, installed with progress, believed, and back again.
    @Test func updates() async throws {
        try await robot { desk, id in
            let offer = CareOffer(try await desk.ask(id, "update.check", ["component": "daemon"]))
            #expect(offer.state == .ready)
            #expect(try await desk.change(id, "daemon", "update.apply", version: offer.version, onlyCheck: true).contains("fits"))
            desk.start("Updating", id, .updates) { try await desk.change(id, "daemon", "update.apply", version: offer.version) }
            var heard: CareProgress?
            while desk.job(id, .updates) != nil {
                heard = CareProgress.of("daemon", in: desk.flock.duck(id)?.live.updates) ?? heard
                try await Task.sleep(for: .milliseconds(50))
            }
            #expect(desk.note(id, .updates) == .init(text: "\(offer.version) runs now", bad: false))
            #expect(heard?.percent != nil)
            #expect(try await desk.change(id, "daemon", "update.select", version: "1.4.0") == "1.4.0 runs now")

            _ = try await desk.ask(id, "os.check")
            _ = try await desk.ask(id, "os.set", ["auto_updates": false])
            #expect(CareSystem(try await desk.ask(id, "os.status")).auto == false)
            let build = try #require(CareSystem(try await desk.ask(id, "os.status")).ready)
            _ = try await desk.ask(id, "os.apply", ["build": .string(build.id)])
            for _ in 0..<100 where CareSystem(try await desk.ask(id, "os.status")).installed != build.id { try await Task.sleep(for: .milliseconds(100)) }
            #expect(CareSystem(try await desk.ask(id, "os.status")).ready == nil)
        }
    }
}
