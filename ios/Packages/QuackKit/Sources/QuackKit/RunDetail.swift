import Foundation

/// One recorded run with everything a person looks at: ten samples a second, and what was asked and done.
public struct RunDetail: Decodable, Sendable {
    public struct Media: Decodable, Hashable, Sendable {
        public var frames: Int?
        public var fps, seconds, heard, start: Double?
        enum CodingKeys: String, CodingKey { case frames, fps, seconds; case heard = "heard_s", start = "start_t" }
        public init(from decoder: Decoder) throws {
            let c = try decoder.container(keyedBy: CodingKeys.self)
            frames = c.get(.frames); fps = c.get(.fps); seconds = c.get(.seconds); heard = c.get(.heard); start = c.get(.start)
        }
    }
    public var run: Run
    /// The camera at its own frame rate and the duck's microphone, when they were recorded.
    public var video, sound: Media?
    public var samples: [RunSample]
    public var steps: [RunStep]
    public var charts: [RunChart]

    enum CodingKeys: String, CodingKey { case run, frames, events }
    struct Footage: Decodable {
        struct Files: Decodable { var video, audio: Media? }
        var footage: Files?
        init(from decoder: Decoder) throws { footage = try decoder.container(keyedBy: Name.self).get(Name("footage")) }
    }
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        run = try c.decode(Run.self, forKey: .run)
        let files = try c.decode(Footage.self, forKey: .run).footage
        video = files?.video; sound = files?.audio
        samples = c.get(.frames, [])
        steps = RunStep.list(c.get(.events, []))
        charts = RunChart.all(samples)
    }

    public var seconds: Double { max(samples.last?.t ?? 0, run.seconds) }
    /// The last sample at or before a moment.
    public func sample(at t: Double) -> RunSample? {
        guard !samples.isEmpty else { return nil }
        var low = 0, high = samples.count - 1
        while low < high {
            let middle = (low + high + 1) / 2
            if samples[middle].t <= t { low = middle } else { high = middle - 1 }
        }
        return samples[low]
    }
    /// The step under way at a moment.
    public func step(at t: Double) -> RunStep? { steps.last { $0.t <= t + 0.001 } }
    /// The duck as it was at a moment, for the 3D twin.
    public func duck(at t: Double, name: String = "", color: Shell = .cream) -> Duck {
        var live = Live()
        if let s = sample(at: t) {
            live.online = true; live.policy = s.policy; live.joints = s.joints; live.targets = s.targets; live.head = s.head
            live.simPose = s.pose; live.simBody = s.body; live.simRoom = s.room; live.games = s.games.compactMap(GameName.init)
            live.t = s.t
        }
        return Duck(about: About(id: run.duck, name: name.isEmpty ? run.duck : name, color: color, mode: run.mode == "sim" ? .sim : .robot), live: live)
    }
}

/// A tenth of a second of a run. Only what the app shows: the dashboard keeps much more.
public struct RunSample: Decodable, Sendable {
    public var t: Double
    public var policy, effect: String?
    public var joints, targets, head, pose, room: [Double]?
    public var body: [Double?]?
    public var asked, applied: [Double]
    public var limits: [String]
    public var fallen, held: Bool
    public var games, sees: [String]
    public var battery: Double?
    /// All motors together, in ampere.
    public var current: Double?
    /// The nearest thing the depth sensor saw, in metres.
    public var nearest: Double?
    /// The number of the camera picture taken then.
    public var image: Int?

    struct Safety: Decodable { var fallen, picked_up: Bool? }
    struct Box: Decodable { var label: String }
    struct Grid: Decodable { var mm: [Double?] }
    struct Place: Decodable { var position: [Double]?; var yaw: Double? }
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: Name.self)
        t = c.get(Name("t"), 0); policy = c.get(Name("policy")); effect = c.get(Name("effect"))
        joints = c.get(Name("joints")); targets = c.get(Name("targets")); head = c.get(Name("head")); room = c.get(Name("room")); body = c.get(Name("body"))
        // A real duck has no place in a room; its own odometry says where it went from where it started.
        let odom: Place? = c.get(Name("odom"))
        pose = c.get(Name("pose")) ?? odom.flatMap { o in o.position.flatMap { p in p.count >= 2 ? [p[0], p[1], o.yaw ?? 0] : nil } }
        asked = c.get(Name("requested"), []); applied = c.get(Name("applied"), []); limits = c.get(Name("limited_by"), [])
        let safety: Safety? = c.get(Name("safety"))
        fallen = safety?.fallen ?? false; held = safety?.picked_up ?? false
        games = c.get(Name("games"), []); sees = c.get(Name("detections"), [Box]()).map(\.label)
        battery = c.get(Name("battery")); image = c.get(Name("image"))
        let milliamps: [Double]? = c.get(Name("currents_ma"))
        current = milliamps.map { $0.reduce(0) { $0 + abs($1) } / 1000 }
        let depth: Grid? = c.get(Name("depth"))
        nearest = depth?.mm.compactMap { $0 }.filter { $0 > 0 }.min().map { $0 / 1000 }
    }
}

/// Something that was asked of the duck, or done to it, as the dashboard recorded it.
public struct RunEvent: Decodable, Sendable {
    public var t: Double
    public var action, tool, call, thought, reasoning, result: String
    public var args: JSON
    public var step: Int?
    public var ok: Bool?
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: Name.self)
        t = c.get(Name("t"), 0); action = c.get(Name("action"), ""); tool = c.get(Name("tool"), ""); call = c.get(Name("call"), "")
        thought = c.get(Name("thought"), ""); reasoning = c.get(Name("reasoning"), ""); result = c.get(Name("result"), "")
        args = c.get(Name("args"), .null); step = c.get(Name("step")); ok = c.get(Name("ok"))
    }
}

/// A line of a run's story. Driving sends ten commands a second; here they are one line from start to end.
public struct RunStep: Hashable, Sendable, Identifiable {
    public var id: Int
    public var t, end: Double
    public var action, tool, text: String
    /// How many commands this line stands for.
    public var count: Int
    /// A part of the combo above it.
    public var isPart: Bool
    /// What the agent said and reasoned before it.
    public var thought, reasoning: String
    /// What the agent's tool answered.
    public var result: String
    public var ok: Bool?
    public var seconds: Double { end - t }

    public static func list(_ events: [RunEvent]) -> [RunStep] {
        var steps: [RunStep] = [], calls: [String: Int] = [:], twist = [Double](repeating: 0, count: 3)
        let streams: Set = ["drive", "head", "aim", "pose", "mouth"]
        for e in events {
            if e.action == "tool_result" {
                if let at = calls[e.call] { steps[at].result = e.result; steps[at].ok = e.ok }
                continue
            }
            let isPart = e.step != nil
            if streams.contains(e.action), let last = steps.indices.last, steps[last].action == e.action, steps[last].isPart == isPart, steps[last].tool == e.tool, e.t - steps[last].end < 1, e.thought.isEmpty {
                steps[last].count += 1; steps[last].end = e.t
                if e.action == "drive" { twist = zip(twist, axes(e.args)).map { $0 + $1 }; steps[last].text = walk(twist) } else { steps[last].text = words(e) }
                continue
            }
            if e.action == "drive" { twist = axes(e.args) }
            if e.action == "release", let last = steps.indices.last, steps[last].action == "drive" { steps[last].end = max(steps[last].end, e.t); continue }
            if !e.call.isEmpty, calls[e.call] == nil { calls[e.call] = steps.count }
            steps.append(RunStep(id: steps.count, t: e.t, end: e.t, action: e.action, tool: e.tool, text: words(e), count: 1, isPart: isPart,
                                 thought: e.thought, reasoning: e.reasoning, result: "", ok: nil))
        }
        return steps
    }
    static func axes(_ args: JSON) -> [Double] { ["x", "y", "turn"].map { args[$0].double ?? 0 } }
    static func walk(_ v: [Double]) -> String {
        let most = v.map(abs).max() ?? 0
        guard most > 0 else { return "Stand still" }
        // A little sideways or turn beside a clear direction is not worth a word.
        func counts(_ x: Double) -> Bool { abs(x) > most * 0.3 }
        var parts: [String] = []
        if counts(v[0]) { parts.append(v[0] > 0 ? "walk forward" : "walk backward") }
        if counts(v[1]) { parts.append(v[1] > 0 ? "step left" : "step right") }
        if counts(v[2]) { parts.append(v[2] > 0 ? "turn left" : "turn right") }
        return parts.joined(separator: ", ").titled
    }
    static func words(_ e: RunEvent) -> String {
        let a = e.args, name = CareWords.spoken(a["name"].string ?? "")
        func degrees(_ keys: [String]) -> String { keys.compactMap { k in a[k].double.flatMap { $0 == 0 ? nil : "\(k) \(Int(near: $0))°" } }.joined(separator: ", ") }
        switch e.action {
        case "drive": return walk(axes(a))
        case "combo": return (a["steps"].array?.compactMap(\.string).joined(separator: ", ")).map(CareWords.spoken) ?? "Combo"
        case "head": let d = degrees(["yaw", "pitch", "roll", "neck"]); return d.isEmpty ? "Look ahead" : "Look: " + d
        case "aim": return "Look at a point in the picture"
        case "pose": let d = degrees(["roll", "pitch"]), h = a["height"].double ?? 0; return "Body: " + [h == 0 ? "" : "height \(Int(near: h)) mm", d].filter { !$0.isEmpty }.joined(separator: ", ").ifEmpty("upright")
        case "mouth": return "Beak \(Int(near: (a["level"].double ?? 0) * 100))% open"
        case "volume": return "Volume \(Int(near: (a["level"].double ?? 0) * 100))%"
        case "light": return a["on"].bool == false ? "Light off" : "Light \(name.lowercased())".trimmingCharacters(in: .whitespaces)
        case "play": return a["on"].bool == false ? "End the game" : "Play: \(name.lowercased())"
        case "sound": return a["on"].bool == false ? "Sound ends" : "Sound: \(name.lowercased())"
        case "seat": return name.isEmpty ? "Sit or stand" : name
        case "photo": return "Take a photo"
        case "stop": return "Stop"
        case "end_game": return "The game ended"
        case "release": return "Let go"
        case "continue": return "Goes on from the run before"
        case "combo_failed": return "The combo did not finish"
        default: return name.isEmpty ? CareWords.spoken(e.action) : name
        }
    }
}
private extension String { func ifEmpty(_ other: String) -> String { isEmpty ? other : self } }

/// A measurement over a run, thinned out so that a chart draws quickly without losing its peaks.
public struct RunChart: Hashable, Sendable, Identifiable {
    public struct Point: Hashable, Sendable, Identifiable { public var t, value: Double; public var id: Double { t } }
    public struct Line: Hashable, Sendable, Identifiable { public var name: String; public var points: [Point]; public var id: String { name } }
    public var id: String { title }
    public var title, unit: String
    public var lines: [Line]
    public func value(_ line: Line, at t: Double) -> Double? { line.points.last { $0.t <= t + 0.001 }?.value ?? line.points.first?.value }

    static let most = 240
    static func all(_ samples: [RunSample]) -> [RunChart] {
        func line(_ name: String, _ value: (RunSample) -> Double?) -> Line { Line(name: name, points: thin(samples.compactMap { s in value(s).map { Point(t: s.t, value: $0) } })) }
        func axis(_ v: [Double], _ i: Int, _ scale: Double = 1) -> Double? { v.indices.contains(i) ? v[i] * scale : nil }
        let degrees = 180 / Double.pi
        let charts = [
            RunChart(title: "Speed", unit: "m/s", lines: [line("Forward") { axis($0.applied, 0) }, line("To the left") { axis($0.applied, 1) }]),
            RunChart(title: "Turning", unit: "°/s", lines: [line("Left") { axis($0.applied, 2, degrees) }]),
            RunChart(title: "Head", unit: "°", lines: [line("To the left") { axis($0.head ?? [], 2, degrees) }, line("Down") { axis($0.head ?? [], 1, degrees) }]),
            RunChart(title: "Nearest thing", unit: "m", lines: [line("Distance") { $0.nearest }]),
            RunChart(title: "Motor current", unit: "A", lines: [line("All motors") { $0.current }]),
        ]
        // A flat line at nothing says less than no chart.
        return charts.filter { $0.lines.contains { $0.points.count > 1 && $0.points.contains { abs($0.value) > 0.001 } } }
    }
    /// Keeps the lowest and highest value of each stretch.
    static func thin(_ points: [Point]) -> [Point] {
        guard points.count > most else { return points }
        let size = Int((Double(points.count) / Double(most / 2)).rounded(.up))
        return stride(from: 0, to: points.count, by: size).flatMap { start -> [Point] in
            let part = points[start..<min(start + size, points.count)]
            guard let low = part.min(by: { $0.value < $1.value }), let high = part.max(by: { $0.value < $1.value }) else { return [] }
            return low == high ? [low] : low.t < high.t ? [low, high] : [high, low]
        }
    }
}
