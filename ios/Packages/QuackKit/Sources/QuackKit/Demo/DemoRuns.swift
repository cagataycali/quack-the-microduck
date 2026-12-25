import Foundation

/// Who asked, and through what, while an agent or a person at a distance makes a duck do something.
final class DemoTurn {
    /// "chat", "voice", "thinker", "telegram", or "manual" for a hand on the controls.
    let source: String, model: String, prompt: String, group: String
    /// What it said and reasoned since its last command. The next command carries it.
    var said: [String] = [], reasoned: [String] = []
    /// The tool that acts right now.
    var tool = "", call = ""
    init(source: String, model: String = "", prompt: String = "", group: String) { self.source = source; self.model = model; self.prompt = prompt; self.group = group }
}

/// A recorded run: ten samples a second and everything that was asked. Samples are kept as the text they are sent as,
/// which takes a tenth of the memory.
struct DemoRun: Sendable {
    var id: String, group: String, duck: String, mode: String, source: String, task: String, title: String
    var model = "", prompt = "", reply = "", status = "active", outcome = "unrated", note = "", ts = 0.0
    var samples: [Data] = [], times: [Double] = [], shots: [Int: DemoShot] = [:], events: [JSON] = []

    /// The arguments the dashboard keeps of each command.
    static let fields = ["drive": "x y turn speed camera", "head": "yaw pitch roll neck alpha", "aim": "x y aspect", "pose": "height roll pitch", "mouth": "level", "express": "name", "sound": "name on",
                         "light": "name level on", "play": "name on alone", "seat": "name", "move": "name command", "combo": "steps", "photo": "", "volume": "level"]
    static let outcomes: Set<String> = ["unrated", "success", "partial", "failure"]
    /// The way each of the depth sensor's 64 zones looks.
    static let beams: JSON = .array((0..<64).map { n in
        let down = ((Double(n / 8) + 0.5) / 8 - 0.5) * DemoMap.view, side = -((Double(n % 8) + 0.5) / 8 - 0.5) * DemoMap.view
        return .readings([cos(down) * cos(side), cos(down) * sin(side), -sin(down)])
    })

    var bytes: Double { samples.reduce(0) { $0 + Double($1.count) } }
    /// The picture to know it by: from its middle, or else the first there is.
    var picture: Int? { shots.keys.filter { $0 >= samples.count / 2 }.min() ?? shots.keys.min() }
    var row: JSON {
        ["id": .string(id), "group_id": .string(group), "duck": .string(duck), "mode": .string(mode), "source": .string(source), "ts": .number(ts), "task": .string(task), "model": .string(model),
         "reply": .string(reply), "status": .string(status), "frames": .number(Double(samples.count)), "images": .number(Double(shots.count)), "seconds": .reading(times.last ?? 0), "outcome": .string(outcome),
         "note": .string(note), "title": .string(title), "prompt": .string(prompt), "footage": "{}"]
    }
    var detail: JSON {
        row.with(["footage": [:], "setup": ["camera": mode == "robot" ? ["width": 640, "height": 480, "rotate": 0] : [:], "model": ["trunk_height_m": 0.2, "tof_beams": Self.beams], "depth": mode == "robot" ? ["rows": 8, "cols": 8] : .null, "head_imu": .null]])
    }
    /// Every event with the number of the sample it belongs to.
    var story: [JSON] {
        events.map { e in e.with(["frame_index": .number(Double(max(0, (times.lastIndex { $0 <= e["t"].double ?? 0 } ?? 0))))]) }
    }
    var whole: Data {
        var out = Data("{\"run\":\(detail.compact),\"frames\":[".utf8)
        for (n, one) in samples.enumerated() { if n > 0 { out.append(44) }; out.append(one) }
        out.append(Data("],\"events\":\(JSON.array(story).compact)}".utf8))
        return out
    }
}

/// A run that is being recorded now.
final class DemoCapture {
    var run: DemoRun
    let turn: DemoTurn?, began: Double
    var last: Double, due: Double, calls: Set<String> = []
    init(_ run: DemoRun, _ turn: DemoTurn?, _ now: Double) { self.run = run; self.turn = turn; began = now; last = now; due = now }
}
/// What may be recorded, and what a person sees of it.
struct DemoRunSettings { var enabled = true, camera = true, audio = true, text = true }
struct DemoTakes {
    struct Take: Sendable { var id: String, ts: Double, seconds: Double, name: String, samples: [Data] }
    /// When each recording under way began.
    var recording: [String: Double] = [:]
    var began: [String: Double] = [:], samples: [String: [Data]] = [:]
    var saved: [String: [Take]] = [:]
}

extension DemoWorld {
    // The dashboard ends a run after a second of rest, and starts a new one after two minutes.
    private static let tail = 1.0, segment = 120.0
    /// Enough for an evening, and little for the phone's memory.
    private static let most = 9_000

    // MARK: Recording a run

    /// Keeps a command that a duck accepted.
    func record(_ d: DemoDuck, _ cmd: DemoCommand, _ title: String, show: DemoShow?) {
        guard runSettings.enabled, let fields = DemoRun.fields[cmd.action] else { return }
        let turn = show?.turn ?? asking, source = turn?.source ?? "manual"
        if let old = captures[d.id], old.run.source != source || old.turn !== turn || turn == nil && (cmd.action == "combo" || show == nil && ["move", "seat", "express", "play"].contains(cmd.action)) { endRun(d, "next") }
        let capture = captures[d.id] ?? beginRun(d, source, turn?.group ?? random.key("group"), turn.flatMap { $0.prompt.isEmpty ? nil : $0.prompt } ?? title, title, turn)
        var args: [String: JSON] = [:]
        for name in fields.split(separator: " ").map(String.init) { args[name] = value(name, of: cmd) }
        if cmd.action == "combo" { args["steps"] = .strings(show?.steps.map(\.label) ?? cmd.steps) }
        var more: [String: JSON] = ["args": .object(args)]
        if cmd.action == "drive" { more["twist"] = .readings([d.twist.x, d.twist.y, d.twist.turn]) }
        if let show, cmd.action != "combo" { more["step"] = .number(Double(show.at)) }
        if cmd.action == "move", let known = d.moves.first(where: { $0.move.name == cmd.name }), !known.move.source.isEmpty { more["policy_source"] = .string(known.move.source) }
        if let turn, !turn.tool.isEmpty {
            capture.calls.insert(turn.call); more["tool"] = .string("duck_" + turn.tool); more["call"] = .string(turn.call)
            if !turn.said.isEmpty { more["thought"] = .string(turn.said.joined(separator: "\n\n")); turn.said = [] }
            if !turn.reasoned.isEmpty { more["reasoning"] = .string(turn.reasoned.joined(separator: "\n\n")); turn.reasoned = [] }
        }
        event(d, cmd.action, more)
    }
    private func value(_ name: String, of c: DemoCommand) -> JSON {
        switch name {
        case "x": .number(c.x)
        case "y": .number(c.y)
        case "turn": .number(c.turn)
        case "speed": .number(c.speed)
        case "camera": .bool(c.camera)
        case "yaw": .number(c.yaw)
        case "pitch": .number(c.pitch)
        case "roll": .number(c.roll)
        case "neck": .number(c.neck)
        case "height": .number(c.height)
        case "aspect": .number(c.aspect)
        case "level": .number(c.level)
        case "on": .bool(c.on)
        case "alone": .bool(c.alone)
        case "name": .string(c.name)
        case "alpha": 0.4
        case "command": [0, 0, 0]
        default: .null
        }
    }
    func event(_ d: DemoDuck, _ action: String, _ more: [String: JSON] = [:]) {
        guard let c = captures[d.id] else { return }
        c.last = now
        c.run.events.append(JSON.object(["t": .reading(now - c.began), "action": .string(action)]).with(more))
    }
    /// How an agent's tool ended, beside the commands it gave.
    func toolEnded(_ turn: DemoTurn, _ good: Bool, _ text: String) {
        for d in ducks where captures[d.id]?.calls.remove(turn.call) != nil { event(d, "tool_result", ["call": .string(turn.call), "ok": .bool(good), "result": .string(text)]) }
        turn.tool = ""; turn.call = ""
    }
    /// What the agent answered in the end belongs to every run of its turn.
    func answered(_ turn: DemoTurn, _ reply: String) {
        for c in captures.values where c.turn === turn { c.run.reply = reply }
        for n in runs.indices where runs[n].group == turn.group { runs[n].reply = reply }
    }
    @discardableResult private func beginRun(_ d: DemoDuck, _ source: String, _ group: String, _ task: String, _ title: String, _ turn: DemoTurn?) -> DemoCapture {
        let run = DemoRun(id: random.key("run"), group: group, duck: d.id, mode: d.mode.rawValue, source: source, task: task, title: title, model: turn?.model ?? "", prompt: turn?.prompt ?? "", ts: Date().timeIntervalSince1970)
        let capture = DemoCapture(run, turn, now)
        captures[d.id] = capture
        sample(d, capture)
        return capture
    }
    func endRun(_ d: DemoDuck, _ why: String) {
        guard let c = captures.removeValue(forKey: d.id) else { return }
        c.run.status = why
        runs.insert(c.run, at: 0)
        while runs.count > 1, runs.reduce(0, { $0 + $1.samples.count }) > Self.most { runs.removeLast() }
    }
    /// Ten samples a second of every duck that does something, and fifteen of one that is being recorded by hand.
    func recordAll() {
        for d in ducks {
            if takes.recording[d.id] != nil { takeSample(d) }
            if captures[d.id] == nil, takes.recording[d.id] != nil, runSettings.enabled, d.online { beginRun(d, "recording", random.key("group"), "Recording", "Recording", nil) }
            guard let c = captures[d.id], now >= c.due else { continue }
            guard d.online else { endRun(d, "offline"); continue }
            if now - c.began >= Self.segment {
                endRun(d, "continued")
                beginRun(d, c.run.source, c.run.group, c.run.task, c.run.title, c.turn).run.prompt = c.run.prompt
                event(d, "continue")
                continue
            }
            sample(d, c)
            if takes.recording[d.id] != nil || d.control.driver != nil || d.control.show != nil || d.control.effect != nil || !d.games.isEmpty || d.playing != nil { c.last = now } else if now - c.last >= Self.tail { endRun(d, "idle") }
        }
    }
    private func sample(_ d: DemoDuck, _ c: DemoCapture) {
        let live = liveJSON(d, nil, detailed: true), more = sensor(.diagnostics, d, now - began), t = now - c.began, n = c.run.samples.count
        var one: [String: JSON] = [
            "i": .number(Double(n)), "t": .reading(t), "state_age": 0.02, "robot_time": live["t"], "effect": live["control"]["effect"], "pose": live["sim_pose"], "body": live["sim_body"], "room": live["sim_room"],
            "odom": more["odom"], "imu": more["imu"], "head_imu": .null, "map_pose": .readings([d.x, d.y, d.yaw]), "map_lost": .null, "depth": ["rows": 8, "cols": 8, "mm": .array(d.depth().map { $0.map(JSON.number) ?? .null })],
            "route": d.control.show.flatMap { $0.route.isEmpty ? nil : .array($0.route.map { .readings([$0.x, $0.y]) }) } ?? .null, "sensor_frames": more["frames"], "hearing": d.isReal ? ["noises": 0, "voices": 0] : .null,
            "impact_guard": d.isReal ? .array(Array(repeating: 0, count: 15)) : .null, "requested": live["move"]["requested"], "applied": live["move"]["applied"], "limited_by": live["move"]["limited_by"], "detections": live["sees"],
            "step": d.control.show.map { .number(Double($0.at)) } ?? .null, "api_version": 79, "battery": live["health"]["battery"]["percent"], "image": .null, "image_t": .null, "apriltags": .null, "found": .null, "talking": 0,
        ]
        for name in ["policy", "joints", "head", "loop", "safety", "games", "stance", "locomotion", "targets", "velocities", "currents_ma"] { one[name] = live[name] }
        if d.isReal { c.run.shots[n] = shot(d); one["image"] = .number(Double(n)); one["image_t"] = .reading(t) }
        c.run.samples.append(Data(JSON.object(one).compact.utf8)); c.run.times.append(t)
        c.due += 0.1
    }

    // MARK: The list

    func runsAnswer(_ r: DemoRequest) async throws -> DemoAnswer {
        await remember()
        let key = r.path.indices.contains(1) ? r.path[1] : ""
        func fits(_ run: DemoRun) -> Bool { ["duck": run.duck, "outcome": run.outcome, "id": run.id].allSatisfy { name, own in (r.query[name] ?? "").isEmpty || r.query[name] == own } }
        func find() throws -> Int { guard let n = runs.firstIndex(where: { $0.id == key }) else { throw DemoRefused("Run unavailable", status: 404) }; return n }
        switch (r.method, key, r.path.count) {
        case ("GET", "", _):
            guard let offset = Int(r.query["offset"] ?? "0"), offset >= 0 else { throw DemoRefused("Invalid request", status: 422) }
            let found = runs.filter(fits)
            return DemoAnswer(["count": .number(Double(found.count)), "frames": .number(Double(found.reduce(0) { $0 + $1.samples.count })), "images": .number(Double(found.reduce(0) { $0 + $1.shots.count })),
                               "runs": .array(found.dropFirst(offset).prefix(20).map { $0.row.with(["picture": $0.picture.map { .number(Double($0)) } ?? .null]) }), "bytes": .number(runs.reduce(0) { $0 + $1.bytes }), "free": 64e9, "ducks": .strings(Set(runs.map(\.duck)).sorted()), "can_sync": false,
                               "enabled": .bool(runSettings.enabled), "camera": .bool(runSettings.camera), "audio": .bool(runSettings.audio), "text": .bool(runSettings.text), "error": "", "active": .strings(captures.keys.sorted())])
        case ("POST", "settings", 2):
            guard let on = r.body["enabled"].bool, let camera = r.body["camera"].bool, let audio = r.body["audio"].bool, let text = r.body["text"].bool, r.body.object?.count == 4 else { throw DemoRefused("Invalid request", status: 422) }
            runSettings = DemoRunSettings(enabled: on, camera: camera, audio: audio, text: text)
            if !on { for d in ducks { endRun(d, "paused") } }
            return DemoAnswer(["ok": true])
        case ("GET", "hub", 2): return DemoAnswer(["repo": "", "total": 0, "checked": 0, "changed": 0, "running": false, "error": ""])
        case ("POST", "hub", 2): throw DemoRefused("The demo flock shares nothing on Hugging Face", status: 403)
        case ("GET", "export", 2):
            let found = runs.filter(fits)
            guard !found.isEmpty else { throw DemoRefused(r.query["id"].map { $0.isEmpty } ?? true ? "No runs to export" : "Run unavailable", status: 404) }
            return DemoAnswer(DemoZip.pack(found.flatMap { run -> [(String, Data)] in
                func lines(_ all: [Data]) -> Data { all.reduce(into: Data()) { $0.append($1); $0.append(10) } }
                return [("episodes/\(run.id)/run.json", Data(run.detail.compact.utf8)), ("episodes/\(run.id)/frames.jsonl", lines(run.samples)), ("episodes/\(run.id)/events.jsonl", lines(run.story.map { Data($0.compact.utf8) }))]
            }), type: "application/zip")
        case ("GET", _, 2): return DemoAnswer(runs[try find()].whole, type: "application/json")
        case ("POST", _, 2):
            guard let task = r.body["task"].string, !task.isEmpty, let outcome = r.body["outcome"].string, DemoRun.outcomes.contains(outcome), let note = r.body["note"].string else { throw DemoRefused("Invalid request", status: 422) }
            let named = task.trimmingCharacters(in: .whitespacesAndNewlines), n = try find()
            guard !named.isEmpty else { throw DemoRefused("Enter a task", status: 422) }
            runs[n].task = named; runs[n].outcome = outcome; runs[n].note = note.trimmingCharacters(in: .whitespacesAndNewlines)
            return DemoAnswer(runs[n].detail)
        case ("DELETE", _, 2): runs.remove(at: try find()); return DemoAnswer(["ok": true])
        case ("GET", _, 4) where r.path[2] == "camera":
            guard let shot = runs[try find()].shots[Int(r.path[3]) ?? -1] else { throw DemoRefused("Frame unavailable", status: 404) }
            return DemoAnswer(await Self.draw(shot, 480), type: "image/jpeg")
        case ("GET", _, 3) where ["video", "sound"].contains(r.path[2]): _ = try find(); throw DemoRefused("Nothing recorded", status: 404)
        default: throw DemoRefused("Not Found", status: 404)
        }
    }

    // MARK: Recordings by hand

    func takesAnswer(_ r: DemoRequest) async throws -> DemoAnswer {
        await remember()
        let d = try need(r.query["duck"] ?? ""), key = r.path.indices.contains(1) ? r.path[1] : ""
        func find() throws -> Int { guard let n = takes.saved[d.id]?.firstIndex(where: { $0.id == key }) else { throw DemoRefused("That recording is gone", status: 404) }; return n }
        switch (r.method, key) {
        case ("GET", ""): break
        case ("POST", ""):
            guard takes.recording[d.id] == nil else { throw DemoRefused("Already recording") }
            guard d.online else { throw DemoRefused("Nothing to record while the duck is offline") }
            takes.recording[d.id] = now; takes.began[d.id] = Date().timeIntervalSince1970.rounded(.down); takes.samples[d.id] = []
            note("operator", "record", "Started a recording", d)
        case ("POST", "stop"):
            guard takes.recording[d.id] != nil else { throw DemoRefused("Not recording") }
            endTake(d)
        case ("GET", _):
            let take = takes.saved[d.id]![try find()]
            var out = Data("{\"name\":\(JSON.string(take.name).compact),\"ts\":\(Int64(take.ts)),\"frames\":[".utf8)
            for (n, one) in take.samples.enumerated() { if n > 0 { out.append(44) }; out.append(one) }
            out.append(Data("]}".utf8))
            return DemoAnswer(out, type: "application/json")
        case ("DELETE", _): takes.saved[d.id]!.remove(at: try find())
        default: throw DemoRefused("Not Found", status: 404)
        }
        return DemoAnswer(["takes": .array((takes.saved[d.id] ?? []).map { ["id": .string($0.id), "ts": .number($0.ts), "seconds": .number($0.seconds)] })])
    }
    private func takeSample(_ d: DemoDuck) {
        guard let start = takes.recording[d.id] else { return }
        guard now - start < 600 else { return endTake(d) }
        guard d.online else { return }
        let live = liveJSON(d, nil, detailed: false), more = sensor(.diagnostics, d, now - began)
        takes.samples[d.id, default: []].append(Data(JSON.object([
            "t": .number(((now - start) * 100).rounded() / 100), "joints": live["joints"], "pose": live["sim_pose"], "body": live["sim_body"], "policy": live["policy"], "effect": live["control"]["effect"],
            "move": live["move"]["applied"], "battery": live["health"]["battery"]["percent"], "odom": more["odom"], "imu": more["imu"], "map_pose": .readings([d.x, d.y, d.yaw]),
        ]).compact.utf8))
    }
    func endTake(_ d: DemoDuck) {
        guard let start = takes.recording.removeValue(forKey: d.id), let ts = takes.began.removeValue(forKey: d.id), let samples = takes.samples.removeValue(forKey: d.id), !samples.isEmpty else { return }
        let seconds = max(1, (now - start).rounded())
        takes.saved[d.id, default: []].insert(.init(id: "\(Int64(ts))-\(Int(seconds))", ts: ts, seconds: seconds, name: d.name, samples: samples), at: 0)
        note("operator", "record", "Saved a recording of \(Int(seconds)) seconds", d)
    }
}
