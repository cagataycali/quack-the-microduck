import Foundation
import Testing
@testable import QuackKit

/// The robot's answers as `tests/robot_answers.py` has them, one per call.
private func answers() throws -> JSON { try read("care.json") }

@Suite struct CareTests {
    @Test func health() throws {
        let h = CareHealth(try answers()["robot.health"])
        #expect(h.healthy == true && !h.degraded && h.percent == 78 && h.volts == 7.9 && h.hottest == "left_knee" && h.hottestC == 41)
        #expect(h.busText == "All motors answer" && h.balance == nil && h.late == 2 && h.more.contains(CareFact("Last tick", "6 ms ago")))
        let ill = CareHealth(["healthy": false, "reason": "hot", "bus": ["missing": [23, 24]], "imu": ["ready": false], "cpu_throttle": ["level": 2, "khz": 1_200_000]])
        #expect(ill.busText == "No answer from motor 23, 24" && ill.balance == "Warming up" && ill.slowed == 2 && ill.gigahertz == 1.2 && ill.percent == nil)
    }
    @Test func life() throws {
        let l = CareLife(try answers()["robot.vetbook"])
        #expect(l.falls == 14 && l.distance == 1830.5 && l.motors.count == 15 && l.diary.first?.text == "New left foot")
        #expect(l.motors.first { $0.id == 23 }?.cutouts == 1 && l.motors[0].joint == "Left hip yaw" && Int(l.motors[0].turns) == 639)
        #expect(l.time.map(\.name) == ["Walking", "Standing", "Sitting", "Held", "Fallen"] && l.records.contains(CareFact("Top speed", "0.31 m/s")))
        #expect(l.facts.contains(CareFact("Skills", "Kick 33×")))
        #expect(CareLife(["life": ["powered_s": 3], "motors": [], "events": []]).awake == 3)
    }
    @Test func software() throws {
        let a = try answers()
        #expect(CareProgram.list(a["update.status"]).first?.name == "Robot software")
        let offer = CareOffer(a["update.check"])
        #expect(offer.state == .ready && offer.version == "1.5.0" && offer.notes == "Better walking")
        #expect(CareRelease.list(a["update.listInstalled"]).first { $0.active }?.id == "1.4.0")
        let log = CareAttempt.list(a["update.log"])
        #expect(log[0].worked && log[1].result == "Went back" && log[1].reason == "robotd did not start" && log[1].run == nil)
        #expect(CareAttempt.transcript(a["update.show"]).first?.hasPrefix("began  component: daemon") == true)
        let os = CareSystem(a["os.status"])
        #expect(os.ready?.version == "1.2" && os.copy == "A" && os.other?.good == true && os.others.count == 2 && os.auto == true && !os.isBusy)
        #expect(CareProgress.of("daemon", in: ["progress": ["daemon": ["phase": "checking", "percent": 10]]])?.percent == 10)
        #expect(CareProgress.of("daemon", in: ["progress": [:]]) == nil)
        let set = CareEdition(a["policy.check"])
        #expect(!set.isNewest && set.suggested == "v4")
        #expect(CareUnit.list(a["system.services"]).filter(\.isBad).map(\.role) == ["Map"])
    }
    @Test func links() throws {
        let a = try answers()
        let net = CareNet(a["net.status"])
        #expect(net.ssid == "Pond" && net.ip4 == "192.168.10.148" && net.joining.isEmpty)
        #expect(CareNetwork.list(a["net.scan"]).map(\.ssid) == ["Pond", "Garden"] && CareNetwork.list(a["net.scan"])[1].open)
        #expect(CareAccount(a["account.status"]).name == "duckowner" && !CareAccount(a["account.status"]).expired)
        let login = CareAccount.Login(a["account.login"])
        #expect(login?.code == "ABCD-1234" && login?.place == "huggingface.co/device" && login?.page?.query() == "user_code=ABCD-1234")
        // A page that is not encrypted is never opened.
        #expect(CareAccount.Login(["user_code": "A", "verification_uri": "http://example.com"])?.page == nil)
        #expect(CarePad.list(a["pad.status"]["pads"]).first?.status == "Connected · Battery medium")
        #expect(CareBinding.list(a["pad.bindings"])[2].error == "no such skill")
        #expect(CarePhoto.list(a["photo.list"]).first?.bytes == 120_000)
        #expect(CareTag(a["nfc.read"], known: ["walk_mode": "Walk"]).facts == [CareFact("Text", "Walk")])
        let policies = CarePolicies(a["robot.policies"])
        #expect(!policies.roller && policies.slots.map(\.name) == ["Walking", "Standing", "Sitting and standing up", "Picking something up"])
        #expect(policies.slots[1].overridden && policies.slots[1].file == "calm.onnx" && !policies.slots[3].isOn)
        #expect(CareSkill.list(a["robot.skills"]).map(\.id) == ["hop", "missing"])
    }
    /// A newer firmware may answer anything. Nothing may crash and nothing may be made up.
    @Test func strangeAnswers() {
        for j: JSON in [.null, [], [:], "text", 3, ["slots": "no", "motors": [3], "pads": [["name": 3]], "networks": [1], "life": 2, "events": [[:]]], [["unit": 1], ["component": .null]]] {
            _ = CareHealth(j); _ = CareLife(j); _ = CarePolicies(j); _ = CareEdition(j); _ = CareOffer(j); _ = CareSystem(j); _ = CareNet(j); _ = CareAccount(j)
            _ = CareTag(j, known: [:]); _ = CareAttempt.transcript(j)
            #expect(CareProgram.list(j).isEmpty && CareUnit.list(j).isEmpty && CarePad.list(j).isEmpty && CareSkill.list(j).isEmpty && CarePhoto.list(j).isEmpty)
        }
    }

    private func duck(_ mode: Mode = .robot, _ change: (inout Live) -> Void = { _ in }) -> Duck {
        var live = Live(); live.online = true; live.readiness = Readiness(homed: true, enabled: true)
        change(&live)
        return Duck(about: About(id: "duck", name: "Duck", mode: mode, allowMotion: true), live: live)
    }
    @Test func adviceStaysQuietWhenAllIsWell() throws {
        var r = CareAdvice.Reading()
        r.health = CareHealth(try answers()["robot.health"])
        #expect(CareAdvice.list(duck(), r).isEmpty && CareAdvice.list(duck(.sim)).isEmpty)
    }
    @Test func adviceNamesTheWorstFirst() throws {
        let a = try answers()
        var r = CareAdvice.Reading()
        r.system = CareSystem(a["os.status"]); r.units = CareUnit.list(a["system.services"]); r.health = CareHealth(["healthy": true, "battery": ["percent": 9]])
        let list = CareAdvice.list(duck(), r)
        #expect(list.map(\.id) == ["battery", "services", "system"] && list[0].level == .urgent)
        let fallen = CareAdvice.list(duck { $0.safety = Safety(fallen: true) }, r)
        #expect(fallen.first?.deed == .getUp)
        // A duck that lies down on purpose, in a move, has not fallen.
        #expect(!CareAdvice.list(duck { $0.safety = Safety(fallen: true); $0.control.effect = "roll" }, r).contains { $0.id == "fallen" })
        #expect(CareAdvice.list(duck { $0.online = false; $0.error = "Waiting for the robot" }, r).map(\.detail) == ["Waiting for the robot"])
        #expect(CareAdvice.list(duck { $0.online = false; $0.error = "Stale robot telemetry" }, r).first?.detail.hasPrefix("It stopped answering") == true)
        #expect(CareAdvice.list(duck { $0.readiness = Readiness(homed: false) }).first?.deed == .open(.power))
    }
    @Test func words() {
        #expect(CareWords.span(40) == "40 s" && CareWords.span(5400) == "1.5 h" && CareWords.span(86400 * 3) == "3 days" && CareWords.span(600) == "10 min")
        #expect(CareWords.size(120_000) == "120 kB" && CareWords.size(400_000_000) == "400 MB")
        #expect(CareWords.triple("1, 0 -0.5") == [1, 0, -0.5] && CareWords.triple("1 2") == nil && CareWords.triple("a b c") == nil)
        #expect(CareWords.number(41, "°C") == "41 °C" && CareWords.number(7.9, "V") == "7.9 V")
    }
}

/// Answers requests from a list, one after another.
private final class Script: Transport, @unchecked Sendable {
    var steps: [Result<(Int, String), QuackError>]
    var asked: [URLRequest] = []
    init(_ steps: [Result<(Int, String), QuackError>]) { self.steps = steps }
    func data(for request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        asked.append(request)
        let (status, body) = try steps.removeFirst().get()
        return (Data(body.utf8), HTTPURLResponse(url: request.url!, statusCode: status, httpVersion: nil, headerFields: nil)!)
    }
    func lines(for request: URLRequest) -> AsyncThrowingStream<String, Error> { AsyncThrowingStream { $0.finish() } }
    func socket(for request: URLRequest) -> any Socket { CareNoSocket() }
}
/// These tests only call; nothing comes over the live link.
private final class CareNoSocket: Socket {
    func send(_ frame: SocketFrame) async throws { throw QuackError.unreachable }
    func receive() async throws -> SocketFrame { throw QuackError.unreachable }
    func close() {}
}

@MainActor @Suite struct CareJobTests {
    private func api(_ s: Script) -> API { API(Dashboard(url: URL(string: "http://127.0.0.1:1")!, token: ""), transport: s) }

    @Test func aLongJobSurvivesALostConnection() async throws {
        let s = Script([.success((200, #"{"job":"k"}"#)), .failure(.unreachable), .failure(.unreachable), .success((200, #"{"job":"k"}"#)), .success((200, #"{"result":{"outcome":"applied"}}"#))])
        let answer = try await api(s).patiently("duck", "update.apply", pause: .milliseconds(1))
        #expect(answer["outcome"].string == "applied" && s.asked.count == 5 && s.asked[4].url?.path == "/api/firmware/duck/jobs/k")
    }
    @Test func aLostAnswerIsNotCalledSuccess() async {
        let s = Script([.success((200, #"{"job":"k"}"#)), .failure(.unreachable), .success((404, #"{"detail":"That job is gone"}"#))])
        await #expect(throws: QuackError.refused(CareWords.away)) { try await self.api(s).patiently("duck", "net.connect", pause: .milliseconds(1)) }
    }
    @Test func theDeskKeepsJobsAndSaysHowTheyEnded() async throws {
        let s = Script([.success((200, #"{"result":{"healthy":true}}"#)), .success((409, #"{"detail":"Stop the duck first"}"#))])
        let desk = CareDesk(Flock(api(s)))
        var ended: [String] = []
        desk.onEnd = { ended.append($1.text) }
        #expect(desk.start("Asking", "duck", .health) { try await desk.ask("duck", "robot.health"); return "Well" })
        #expect(!desk.start("Again", "duck", .health) { "" } && desk.job("duck", .health)?.doing == "Asking")
        while desk.job("duck", .health) != nil { try await Task.sleep(for: .milliseconds(2)) }
        #expect(desk.note("duck", .health) == .init(text: "Well", bad: false) && desk.last("duck", "robot.health")?.json["healthy"].bool == true)
        desk.start("Shutting down", "duck", .power) { try await desk.ask("duck", "robot.shutdown"); return "" }
        while desk.job("duck", .power) != nil { try await Task.sleep(for: .milliseconds(2)) }
        #expect(desk.note("duck", .power) == .init(text: "Stop the duck first", bad: true) && ended == ["Well", "Stop the duck first"])
    }

    private func change(_ apply: String, installed: String, running: String, healthy: Bool = true, onlyCheck: Bool = false) async throws -> String {
        let s = Script([.success((200, #"{"result":\#(apply)}"#)),
                        .success((200, #"{"result":[{"version":"\#(installed)","active":true,"golden":false},{"version":"1.3.0","active":false,"golden":true}]}"#)),
                        .success((200, #"{"result":[{"component":"daemon","installed":"\#(running)","phase":"idle","healthy":\#(healthy)}]}"#)),
                        .success((200, #"{"result":[]}"#))])
        return try await CareDesk(Flock(api(s))).change("duck", "daemon", "update.apply", version: "1.5.0", onlyCheck: onlyCheck)
    }
    @Test func anUpdateIsDoneOnlyWhenTheRobotRunsIt() async throws {
        #expect(try await change(#"{"outcome":"applied","to":"1.5.0"}"#, installed: "1.5.0", running: "1.5.0") == "1.5.0 runs now")
        #expect(try await change(#"{"outcome":"already_current","version":"1.5.0","stale":["mediad"]}"#, installed: "1.5.0", running: "1.5.0") == "1.5.0 runs already. Still to restart: mediad")
        #expect(try await change(#"{"outcome":"dry_run_passed","candidate":"1.5.0"}"#, installed: "1.4.0", running: "1.4.0", onlyCheck: true) == "1.5.0 fits this robot. Nothing was changed.")
    }
    @Test func anUnconfirmedUpdateIsNeverCalledDone() async {
        // It went back, it runs the old one still, it is ill afterwards, or the connection went away.
        for (apply, installed, running, healthy) in [(#"{"outcome":"applied","to":"1.5.0"}"#, "1.4.0", "1.4.0", true), (#"{"outcome":"applied","to":"1.5.0"}"#, "1.5.0", "1.4.0", true),
                                                     (#"{"outcome":"applied","to":"1.5.0"}"#, "1.5.0", "1.5.0", false), (#"{"started":true}"#, "1.5.0", "1.5.0", true)] {
            await #expect(throws: QuackError.self) { try await self.change(apply, installed: installed, running: running, healthy: healthy) }
        }
    }
}
