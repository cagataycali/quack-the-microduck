import Foundation
import Testing
@testable import QuackKit

/// Every question the app can ask, answered by the demo and read with the app's own types. Whether the real dashboard
/// answers in the same way is what DemoShapeTests looks at.
@MainActor @Suite(.serialized) struct DemoReadsTests {
    @Test func everyReadEndpointIsUnderstood() async throws {
        let me = try await DemoPerson(), api = me.api
        #expect(try await api.settings().agent?.options.isEmpty == false)
        #expect(try await api.duckRecords().count == 3)
        #expect(try await api.duckBook().ducks.count == 3)
        #expect(try await api.friends().isEmpty == false)
        let agents = try await api.agents()
        #expect(agents.thinkers.count == 3 && !agents.notes.isEmpty && !agents.telegram.people.isEmpty && agents.voice.options.count > 1)
        #expect(try await api.log().isEmpty == false)
        let rows = try await api.history()
        #expect(Set(rows.map(\.channel)).isSuperset(of: ["chat", "voice", "thinker", "telegram"]))
        // Pictures of old messages are drawn when somebody looks at them.
        let keys = rows.flatMap(\.parts).flatMap { part -> [String] in if case .tool(let t) = part { t.images.map(\.key) } else { [] } }
        #expect(!keys.isEmpty)
        for key in keys { #expect(try await api.picture(key).starts(with: [0xFF, 0xD8])) }
        #expect(try await api.snapshot("biscuit").starts(with: [0xFF, 0xD8]))
        #expect(try await api.gallery()["policies"].array?.isEmpty == false)
        #expect(try await api.searchMoves().moves.isEmpty == false)

        let runs = try await api.runs(), id = try #require(runs.runs.first { $0.images > 0 }?.id)
        #expect(try await api.run(id)["frames"].array?.isEmpty == false)
        #expect(try await api.detail(run: id).samples.isEmpty == false)
        #expect(try await api.syncProgress().running == false)
        let take = try #require(try await api.takes("biscuit").first)
        #expect(try await api.recordings("biscuit")["takes"].array?.isEmpty == false)
        #expect(try await api.data("/api/recordings/\(take.id)", query: ["duck": "biscuit"]).count > 1000)
        for (path, start) in [("/api/sounds/chirp/0", "RIFF"), ("/api/emotions/curious/audio", "RIFF")] { #expect(try await api.data(path).starts(with: Data(start.utf8)), "\(path)") }
    }

    /// The care pages, read as they read a robot.
    @Test func theRealDuckCanBeCaredFor() async throws {
        let me = try await DemoPerson(), api = me.api
        func ask(_ call: String, _ params: JSON = [:]) async throws -> JSON { try await api.firmware("biscuit", call, params, peer: me.peer) }
        let links = try await api.links("biscuit")
        #expect(links.link == "wifi" && links.radio && !links.tags.isEmpty)
        let health = CareHealth(try await ask("robot.health"))
        #expect(health.healthy == true && health.percent != nil && health.hottest == "left_knee")
        #expect(CareLife(try await ask("robot.vetbook")) != CareLife([:]))
        #expect(CareSkill.list(try await ask("robot.skills")).isEmpty == false)
        #expect(CarePolicies(try await ask("robot.policies")) != CarePolicies([:]))
        #expect(CareNetwork.list(try await ask("net.scan")).count > 1)
        #expect(CareNet(try await ask("net.status")) != CareNet([:]))
        #expect(CareAccount(try await ask("account.status")) != CareAccount([:]))
        #expect(CareBinding.list(try await ask("pad.bindings")).isEmpty == false)
        #expect(CarePad.list(try await ask("pad.status")["pads"]).isEmpty == false)
        #expect(CareUnit.list(try await ask("system.services")).count > 3)
        #expect(CareProgram.list(try await ask("update.status")).isEmpty == false)
        #expect(CareRelease.list(try await ask("update.listInstalled", ["component": "daemon"])).isEmpty == false)
        #expect(CareAttempt.list(try await ask("update.log")).isEmpty == false)
        #expect(try await ask("system.logs", ["unit": "robotd.service"])["lines"].array?.isEmpty == false)
        for call in ["hello", "robot.mode", "system.info", "telemetry.status", "policy.check", "detector.check", "update.check", "os.status", "os.check", "map.status", "media.stream"] { #expect(try await ask(call).object?.isEmpty == false, "\(call)") }
        #expect(try await ask("policy.search", ["query": "hop"])["models"].array?.isEmpty == false)

        let photo = try #require(CarePhoto.list(try await ask("photo.list")).first)
        await #expect(throws: (any Error).self) { try await api.data("/api/firmware/biscuit/photos/\(photo.id)", query: ["preview": "1"]) }
        _ = try await ask("photo.get", ["name": .string(photo.id), "preview": true])
        #expect(try await api.data("/api/firmware/biscuit/photos/\(photo.id)", query: ["preview": "1"]).starts(with: [0xFF, 0xD8]))
        #expect(try await api.report("biscuit")["kind"] == "microduck-report")
    }
    /// What a page changed, it finds changed when it looks again.
    @Test func whatIsChangedStaysChanged() async throws {
        let me = try await DemoPerson(["armed"]), api = me.api
        func ask(_ call: String, _ params: JSON = [:]) async throws -> JSON { try await api.firmware("biscuit", call, params, peer: me.peer) }
        _ = try await ask("system.setName", ["name": "Crumb"])
        #expect(try await ask("system.info")["name"] == "Crumb")
        let network = try #require(CareNetwork.list(try await ask("net.scan")).first { !$0.saved && !$0.open })
        await #expect(throws: (any Error).self) { try await ask("net.connect", ["ssid": .string(network.ssid), "psk": "short"]) }
        #expect(try await ask("net.connect", ["ssid": .string(network.ssid), "psk": "long enough"])["outcome"] == "connected")
        #expect(try await ask("net.status")["ssid"].string == network.ssid)
        let new = try #require(try await ask("update.check")["candidate"].string)
        // It takes longer than one answer may, so the dashboard hands out a job, and the app waits for that.
        #expect(try await ask("update.apply", ["component": "daemon", "version": .string(new)])["outcome"] == "applied")
        #expect(try await ask("update.listInstalled", ["component": "daemon"]).array?.first { $0["active"] == true }?["version"].string == new)
        // Lying down and getting up again.
        _ = try await ask("robot.relax")
        try await me.until("a limp duck") { me.ducks["biscuit"]["safety"]["limp"] == true }
        #expect(try await api.getUp("biscuit", peer: me.peer).contains("Biscuit is"))
        try await me.until("a standing duck") { me.ducks["biscuit"]["safety"]["limp"] == false }
    }
}
