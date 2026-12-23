import CoreGraphics
import Foundation
import Testing
@testable import QuackKit

/// Real answers of the dashboard with one value after the other missing, empty, huge or of another kind. The app may show
/// less then, but a number that does not fit or a list that is too short must never end it.
@Suite struct OddAnswersTests {
    private static let odd: [JSON] = [.null, true, -1, 0, 1e10, 1e19, -1e300, "", "odd", [], [1], ["odd"], [:]]

    /// Calls `use` with every variation of `json`. Of a list only the first and the last items change.
    private static func vary(_ json: JSON, _ use: (JSON) -> Void) {
        for other in odd { use(other) }
        switch json {
        case .object(let all):
            for (key, value) in all {
                var less = all
                less[key] = nil
                use(.object(less))
                vary(value) { less[key] = $0; use(.object(less)) }
            }
        case .array(let all):
            for i in Set([0, 1, all.count - 1]) where all.indices.contains(i) {
                var less = all
                less.remove(at: i)
                use(.array(less)); use(.array(all + [all[i]]))
                vary(all[i]) { less = all; less[i] = $0; use(.array(less)) }
            }
        default: break
        }
    }
    private static func json(_ name: String) throws -> JSON { try read(name) }
    private static func data(_ json: JSON) -> Data { (try? JSONEncoder().encode(json)) ?? Data() }

    /// Everything the screens, the watch and the widgets ask of a duck.
    @MainActor private static func show(_ duck: Duck, grid: Grid?) -> Int {
        let live = duck.live, reach = Reach.usual
        var words = [duck.mood.text, duck.performing, "\(duck.battery ?? 0)", "\(duck.ready) \(duck.canEnable) \(duck.canWalk)"]
        words += duck.doings(calls: "Duck", working: "Duck · Thinker · Chat").map(\.detail)
        words += DriveGame.all.map { "\($0.runs(on: duck)) \($0.canStart(on: duck))" } + DriveGame.news(duck).map(\.detail)
        words += [Checkup(duck).detail, MapStatus(duck, grid: grid).title, MapLength.words(MapTrip.length(live.map?.route ?? []))]
        var readings = Readings()
        readings.add(live, at: .now); readings.add(live, at: .now + 1)
        words += Readings.Value.allCases.map { "\(readings.scale($0))" }
        words += live.limbs.flatMap(\.joints).map { "\($0.measured ?? 0)" } + ["\(live.safety?.lean?.front ?? 0)"]
        var glide = DuckGlide(DuckPose(live, rest: Array(repeating: 0, count: 15)))
        glide.aim(DuckPose(Live(), rest: Array(repeating: 0, count: 15)), at: 1)
        _ = glide.step(to: 1.02)
        let groups = SightingGroup.groups(live.map?.sightings ?? [], within: 0.3)
        words += SightingGroup.clear(groups, scale: 80) + groups.map(\.title) + live.nearby.map { $0.name(among: [duck.about], besides: "") + $0.nearness }
        words += [live.depth?.seen?.nearest?.side ?? "", MapAge.words(live.map?.age ?? 0), "\(DriveLook(live.head, within: reach))"]
        words += CareAdvice.list(duck).map(\.detail) + DriveNotice.all([duck]).map { "\($0)" }
        let bird = Glance.Bird(duck), wrist = WristDuck(duck)
        words += [bird.mood, "\(wrist)", "\(Catalog.Entry(duck, places: live.map?.places ?? []))"]
        words += [MapStatus.pose(duck, grid: grid).flatMap { pose in grid.map { "\($0.kind(at: pose.spot))" } } ?? ""]
        return words.reduce(0) { $0 + $1.count }
    }

    @Test @MainActor func ducks() throws {
        guard case .flock(let about)? = Packet.parse(try fixture("flock.json")), case .grid(_, let grid)? = Packet.parse(try fixture("grid.json")) else { Issue.record("no fixtures"); return }
        var state = try Self.json("state-driving.json")["ducks"]["duck"].object ?? [:]
        // What games, recordings and combinations add.
        state["games"] = ["ball", "laser", "theremin", "follow", "solo"]
        state["play"] = ["ball": ["alone": true, "phase": "chase", "at": [0.5, 0.5], "target": [1, 0], "kicks": 2, "r": 0.1], "laser": ["at": [0.1, 0.2], "target": [1, 1]],
                         "theremin": ["hz": 440, "hand": 0.2], "follow": ["what": "person", "target": [1, 1]], "chorale": ["voices": 3]]
        state["recording"] = 12.5
        state["sees"] = [["label": "cat", "box": [0, 0, 1, 1], "score": 0.9]]
        state["nearby"] = [["id": 7, "rssi": -60, "age": 1, "singing": true]]
        var tried = 0
        Self.vary(.object(state)) { one in
            guard let live = try? JSONDecoder().decode(Live.self, from: Self.data(one)) else { return }
            _ = Self.show(Duck(about: about[0], live: live), grid: grid)
            tried += 1
        }
        state["control"] = ["epoch": 1, "stamp": 1, "armed": true, "combo": ["steps": ["walk forward 1", "sit"], "at": 1], "effect": "curious"]
        Self.vary(state["control"]!) { one in
            state["control"] = one
            if let live = try? JSONDecoder().decode(Live.self, from: Self.data(.object(state))) { _ = Self.show(Duck(about: about[0], live: live), grid: grid) }
        }
        #expect(tried > 2000)
        Self.vary(try Self.json("flock.json")) { one in
            if case .flock(let ducks)? = Packet.parse(Self.data(one)) { for about in ducks { _ = Self.show(Duck(about: about), grid: nil) } }
        }
    }

    @Test func maps() throws {
        // A small map, so that every field can be tried.
        let small: JSON = ["type": "grid", "duck": "duck", "grid": ["res_m": 0.05, "origin": [-0.1, -0.1], "width": 3, "height": 3, "cells": "?.#...###", "keyframes": [["x": 0, "y": 0, "yaw": 0]], "pose": ["x": 0, "y": 0, "yaw": 1]]]
        var drawn = 0
        let black = CGColor(gray: 0, alpha: 1)
        func use(_ one: JSON) {
            guard case .grid(_, let grid)? = Packet.parse(Self.data(one)) else { return }
            let view = MapViewport(size: CGSize(width: 390, height: 700)), camera = MapCamera.fitting(grid.area, in: view)
            _ = (grid.floorArea, camera.lines, camera.ruler(within: 96), grid.kind(at: MapSpot(1e300, -1e300)))
            if MapPicture.draw(grid, floor: black, wall: black) != nil { drawn += 1 }
        }
        Self.vary(small, use)
        for huge in [1 << 40, Int.max] as [Int] {
            for sides in [["width": .number(Double(huge)), "height": .number(Double(huge))], ["width": .number(Double(huge))]] as [[String: JSON]] {
                use(["type": "grid", "duck": "duck", "grid": .object((small["grid"].object ?? [:]).merging(sides) { $1 })])
            }
        }
        #expect(drawn > 100)
    }

    @Test func care() throws {
        let all = try Self.json("care.json").object ?? [:]
        for (_, answer) in all {
            Self.vary(answer) { j in
                let health = CareHealth(j)
                _ = (health.busText, CareLife(j), CarePolicies(j), CareSkill.list(j), CareEdition(j).isNewest, CareProgram.list(j), CareOffer(j), CareRelease.list(j))
                _ = (CareAttempt.list(j), CareAttempt.transcript(j), CareProgress(j), CareSystem(j).ready, CareUnit.list(j).map(\.role), CareNet(j), CareNetwork.list(j))
                _ = (CareAccount(j), CarePad.list(j).map(\.status), CareBinding.list(j), CarePhoto.list(j), CareTag(j, known: [:]), CareFact.all(j), j.text)
            }
        }
    }

    @Test func recordings() throws {
        // Three moments of it say as much as all of them, and are tried in a fraction of the time.
        var whole = try Self.json("run.json").object ?? [:]
        whole["frames"] = .array(Array((whole["frames"] ?? .null).array?.prefix(3) ?? [])); whole["events"] = .array(Array((whole["events"] ?? .null).array?.prefix(3) ?? []))
        Self.vary(.object(whole)) { one in
            guard let run = try? JSONDecoder().decode(RunDetail.self, from: Self.data(one)) else { return }
            for t in [-1, 0, run.seconds / 2, run.seconds, 1e300] {
                _ = (run.duck(at: t), run.step(at: t), Replay.clock(t))
                for chart in run.charts { for line in chart.lines { _ = chart.value(line, at: t) } }
            }
        }
        let frame: JSON = ["t": 1, "joints": [0.1], "pose": [0, 0, 0], "map_pose": [1, 1, 0], "body": [.null, 1, 0, 0, 0], "policy": "walk", "effect": .null, "move": [0, 0, 0], "battery": 80]
        Self.vary([frame, frame]) { one in
            guard let frames = try? JSONDecoder().decode([Take.Frame].self, from: Self.data(one)) else { return }
            let replay = Replay(take: Take(id: "a", ts: 0, seconds: 1), frames: frames)
            _ = (replay.walked, replay.chapters(), replay.duck(About(id: "duck", name: "Duck"), at: 0.5), Replay.clock(replay.length))
        }
    }

    @Test func paths() {
        // Some of these come from the dashboard, such as the sound a duck makes now.
        let api = API(Dashboard(url: URL(string: "https://duck.invalid")!, token: "x", id: "odd"))
        for path in ["", "sounds/a.wav", "//odd", "/a b/ü?x#y", "https://odd.invalid/x", "\u{0}"] { #expect(api.request(path).url?.host() == "duck.invalid", "\(path)") }
    }

    @Test func everythingElse() throws {
        func kinds(_ j: JSON) {
            let d = JSONDecoder(), raw = Self.data(j)
            if let s = try? d.decode(Settings.self, from: raw) { for axis in ["yaw", "pitch", "odd"] { _ = (s.reach.head(axis), s.reach.body(axis)) } }
            if let a = try? d.decode(AgentsInfo.self, from: raw) {
                _ = (a.voice.words, a.voice.current, a.telegram.words, a.thinkers.values.map { ($0.words, ThinkerSettings.turnsADay($0.minutes)) }, a.voice.devices.map(\.words))
            }
            _ = (try? d.decode(Runs.self, from: raw), try? d.decode(API.Page.self, from: raw), try? d.decode(API.Rows.self, from: raw), try? d.decode(API.Links.self, from: raw), try? d.decode(API.Ducks.self, from: raw))
        }
        for name in ["config.json", "agents.json", "runs.json", "moves.json", "history.json", "firmware.json", "ducks.json"] { Self.vary(try Self.json(name), kinds) }
        let ready: JSON = ["type": "ready", "input": 16000, "output": 24000, "fps": 2, "rate": 16000, "chunk_bytes": 32768, "jpeg_bytes": 1000, "microphone": "duck"]
        Self.vary(ready) { one in
            let text = String(decoding: Self.data(one), as: UTF8.self)
            if case .ready(let input, let output)? = VoiceEvent(text) { _ = (AudioResampler(from: 48000, to: input), AudioResampler(from: output, to: 48000)) }
            if case .ready(let live)? = LiveSessionEvent(text) { var packer = LiveSessionPacker(live); _ = packer.add([0, 0, 0], rate: 48000) }
        }
    }
}
