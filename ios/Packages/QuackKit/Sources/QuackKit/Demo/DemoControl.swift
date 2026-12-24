import Foundation

/// A person's screen, or an agent, that may move ducks.
final class DemoPeer {
    let id: String
    let line: DemoLine?
    var selected: [String] = [], views: [Sense] = []
    var lastWrite: [String: Double] = [:]
    var shownFlock: JSON?, shownChips: JSON?, shownMap = ""
    init(id: String, line: DemoLine?) { self.id = id; self.line = line }
}
/// A combo under way.
final class DemoShow {
    let peer: DemoPeer, steps: [DemoStep], epoch: Int, actor: String
    var turn: DemoTurn?
    var at = 0
    /// Set when a person wants something else: the combo ends and says this.
    var over = ""
    var own = false, said: [String] = [], problem = "", done = false
    var route: [(x: Double, y: Double)] = []
    init(_ peer: DemoPeer, _ steps: [DemoStep], epoch: Int, actor: String) { self.peer = peer; self.steps = steps; self.epoch = epoch; self.actor = actor }
}
/// A drive button that somebody holds, from its first packet until they let go. `over` says why it counts no more.
struct DemoPress { var at: Double, over = "", told = false }
struct DemoControlState {
    /// How often somebody pressed Stop. What was asked for before the last one moves nothing any more.
    var epoch = 0
    /// The one switch for everybody. A real duck starts with it off.
    var off = false
    /// Whether it could move when the dashboard last looked.
    var fit = false
    var driver: DemoPeer?, presses: [String: DemoPress] = [:]
    var deadline = 0.0, byCamera = false
    var effect: String?, until = 0.0
    var show: DemoShow?
    var stance = Stance()
    var cue: (peer: String, n: Int, path: String)?
    var explored: [(x: Double, y: Double)] = []
}
struct DemoCommand {
    var action = "", epoch = -1, stamp = 0.0
    var x = 0.0, y = 0.0, turn = 0.0, speed = 0.2, camera = false
    var yaw = 0.0, pitch = 0.0, roll = 0.0, neck = 0.0, height = 0.0
    var level = 1.0, on = false, alone = false, keep = false, aspect = 1.33
    var name = "", steps: [String] = []
    static let actions: Set<String> = ["arm", "stop", "drive", "release", "head", "aim", "pose", "mouth", "express", "sound", "light", "volume", "photo", "play", "seat", "move", "combo"]

    /// Nil when a real dashboard would call it an invalid command, so that a mistake shows here too.
    init?(_ json: JSON) {
        guard let fields = json.object else { return nil }
        for (key, value) in fields where key != "id" && key != "to" {
            func set(_ path: WritableKeyPath<DemoCommand, Double>, _ range: ClosedRange<Double> = -1e6...1e6) -> Bool {
                guard let v = value.double, range.contains(v) else { return false }
                self[keyPath: path] = v; return true
            }
            func set(_ path: WritableKeyPath<DemoCommand, Bool>) -> Bool { guard let v = value.bool else { return false }; self[keyPath: path] = v; return true }
            let good: Bool = switch key {
            case "action": { action = value.string ?? ""; return Self.actions.contains(action) }()
            case "name": { name = value.string ?? ""; return value.string != nil && name.count <= 40 }()
            case "steps": { steps = value.array?.compactMap(\.string) ?? []; return value.array?.count == steps.count }()
            case "x": set(\.x, -1...1)
            case "y": set(\.y, -1...1)
            case "turn": set(\.turn, -1...1)
            case "speed": set(\.speed, 0.03...DemoStep.top)
            case "level": set(\.level, 0...1)
            case "aspect": set(\.aspect, 0.2...5)
            case "yaw": set(\.yaw)
            case "pitch": set(\.pitch)
            case "roll": set(\.roll)
            case "neck": set(\.neck)
            case "height": set(\.height)
            case "camera": set(\.camera)
            case "on": set(\.on)
            case "alone": set(\.alone)
            case "keep": set(\.keep)
            case "alpha": value.double != nil
            case "command": value.array?.count == 3
            default: false
            }
            guard good else { return nil }
        }
        guard !action.isEmpty else { return nil }
    }
    init(_ action: String) { self.action = action }
}

/// Who may do what and when: the rules of the dashboard's `control.py`, in its words.
extension DemoWorld {
    static let small: Set<String> = ["head", "aim", "pose", "mouth", "express", "sound", "light", "volume"]
    static let alongside: Set<String> = ["head", "aim", "mouth", "sound", "light", "volume"]
    /// What takes the duck's whole body. A person's press ends the one before.
    static let body: Set<String> = ["combo", "move", "seat", "express", "photo", "play", "pose"]
    static let motionOff = "Motion is switched off. The owner can switch it on under Drive.", newer = "Something newer came first."
    /// A drive button counts as let go when nothing came from it for this long.
    static let letGo = 1.5
    static let pacing = ["head": 0.05, "pose": 0.05, "mouth": 0.05, "light": 0.05, "volume": 0.05, "aim": 0.15, "wheee": 0.1]
    static let gameNames: [GameName: String] = [.ball: "Ball game", .laser: "Laser chase", .solo: "Wander", .theremin: "Theremin", .follow: "Follow me"]

    func blocked(_ d: DemoDuck) -> String? {
        if !d.online { return "Check the robot, LAN and setup code" }
        guard d.isReal else { return nil }
        if !d.allowMotion { return "Monitoring only. Motion is off for this duck." }
        if d.fallen { return "It has fallen over" }
        if d.pickedUp { return "Picked up" }
        if d.limp { return "Limp" }
        if !d.started { return "The duck has not started. Press Start." }
        return nil
    }
    func note(_ actor: String, _ kind: String, _ text: String, _ d: DemoDuck, _ channel: String = "chat") { store.add(actor, kind, text, channel, d.name) }

    func release(_ d: DemoDuck, _ peer: DemoPeer?) {
        guard let peer, d.control.driver === peer else { return }
        d.control.driver = nil; d.control.byCamera = false
        d.twist = DemoTwist()
        event(d, "release", ["step": d.control.show.map { .number(Double($0.at)) } ?? .null])
        note("operator", "drive", "Released drive", d)
    }
    /// Ends everything at once: driving, the combo and games.
    func halt(_ d: DemoDuck, _ why: String) {
        if let show = d.control.show, show.over.isEmpty { show.over = why }
        for id in d.control.presses.keys { d.control.presses[id]!.over = "The duck was stopped. Let go and press again." }
        release(d, d.control.driver)
        level(d)
        endGames(d)
        if !d.isReal { d.control.effect = nil }
        note("system", "control", why, d)
        endRun(d, d.online ? "disarmed" : "offline")
    }
    private func endGames(_ d: DemoDuck) { if !d.games.isEmpty { d.games = [:]; d.gaze = DemoPose(); d.target = nil } }
    func level(_ d: DemoDuck) { d.height = 0; d.roll = 0; d.pitch = 0; d.beak = 0; d.control.stance = Stance() }
    /// Ends what goes on, for something newer.
    private func giveWay(_ d: DemoDuck) {
        for (id, press) in d.control.presses where press.over.isEmpty { d.control.presses[id]!.over = Self.newer }
        if let show = d.control.show, show.over.isEmpty { show.over = Self.newer }
        release(d, d.control.driver)
    }
    /// A packet from somebody who holds a drive button. The newest press has the duck, whoever makes it.
    private func steer(_ d: DemoDuck, _ peer: DemoPeer) throws {
        let old = d.control.presses[peer.id], brokeOff = old.map { real - $0.at > Self.letGo } ?? false
        var press = old ?? DemoPress(at: real)
        if old == nil || brokeOff && press.told { giveWay(d); press = DemoPress(at: real) }
        // Nobody let go, so this is no new press: the connection hung, and meanwhile somebody else may have the duck.
        else if brokeOff, press.over.isEmpty { press.over = "The connection was gone for a moment. Let go and press again." }
        press.at = real; press.told = !press.over.isEmpty
        d.control.presses[peer.id] = press
        if press.told { throw DemoRefused(press.over) }
    }
    /// What the dashboard checks all the time.
    func supervise(_ d: DemoDuck) {
        let problem = blocked(d)
        if let problem, d.control.fit { halt(d, problem) }
        d.control.fit = problem == nil
        // Nothing came from the button for a moment: it stands still until the next packet of the same hold.
        if let driver = d.control.driver, now >= d.control.deadline || !d.standing { release(d, driver) }
        if d.control.effect != nil, now >= d.control.until { d.control.effect = nil }
    }
    func leave(_ peer: DemoPeer) {
        peers[peer.id] = nil
        // A call through the duck's own microphone ends with the screen that began it.
        for (id, call) in agents.lines where call.peer === peer { endDeviceCall(id) }
        // What they hold, asked for or walk ends. A game goes on while anybody is here.
        let alone = !peers.values.contains { $0.line != nil }
        for d in ducks {
            d.control.presses[peer.id] = nil
            if let show = d.control.show, show.peer === peer, show.over.isEmpty { show.over = "Whoever asked for it left." }
            release(d, peer)
            if alone { level(d); endGames(d) }
        }
    }

    func stop(_ d: DemoDuck, _ actor: String, source: String = "", release: Bool = false) -> String {
        let playing = !d.games.isEmpty
        event(d, "stop"); endRun(d, "stopped")
        d.control.epoch += 1
        if release { d.control.off = true }
        halt(d, "\(actor) \(release ? "switched motion off" : "pressed Stop")" + (source.isEmpty ? "" : " · \(source)"))
        d.falls = false; d.finish(); d.pace = DemoTwist(); d.control.effect = nil
        note(actor, "stop", "Zero velocity acknowledged", d)
        return (playing ? "Drive and games stopped." : "Drive stopped.") + (d.control.off ? " Motion is off." : "")
    }

    func perform(_ d: DemoDuck, _ peer: DemoPeer?, _ cmd: DemoCommand, actor: String = "operator", show: DemoShow? = nil) throws -> String {
        if cmd.action == "stop" { return stop(d, actor) }
        guard let peer, peers[peer.id] != nil else { throw DemoRefused("Open the dashboard to control this duck") }
        if cmd.action == "release" { d.control.presses[peer.id] = nil; if d.control.show == nil { release(d, peer) }; return "Released" }
        if cmd.action == "play", !cmd.on { endGames(d); event(d, "end_game"); note(actor, "play", "Ended the game", d); return "Game ended" }
        supervise(d)
        guard cmd.epoch == d.control.epoch else { throw DemoRefused("Controls changed. Try again.") }
        guard (-0.2...(cmd.action == "drive" ? 0.45 : 1.5)).contains(real - cmd.stamp) else { throw DemoRefused("Control packet expired") }
        if cmd.action == "arm" {
            guard actor == "operator" else { throw DemoRefused("Only a person can switch motion on") }
            if d.isReal, !d.allowMotion { throw DemoRefused(blocked(d) ?? "") }
            if d.control.off { d.control.off = false; note(actor, "control", "Motion is on", d) }
            return "Motion is on"
        }
        if d.control.off { throw DemoRefused(Self.motionOff) }
        if let why = blocked(d) { throw DemoRefused(why) }
        if let show, !show.over.isEmpty { throw DemoRefused(show.over) }
        let beside = Self.alongside.contains(cmd.action)
        /// Whether a game that runs does not go together with this.
        var inTheWay: Bool { !d.games.isEmpty && !["sound", "light", "volume", "play", "drive"].contains(cmd.action) && !(cmd.action == "move" && d.games[.solo] == nil) }
        if show == nil, actor == "operator" {
            if cmd.action == "drive" {
                try steer(d, peer)
                if d.control.show != nil { return "Waiting" }
            } else if Self.body.contains(cmd.action) {
                // The combo that ends here finds out at its next step. It lets the duck go at once.
                if d.control.show != nil || d.control.driver != nil { giveWay(d); d.control.show = nil }
                if inTheWay { endGames(d) }
            }
        }
        if let running = d.control.show, running !== show, !beside { throw DemoRefused("A combo is running. Press Stop to end it.") }
        if cmd.action == "drive", let driver = d.control.driver, driver !== peer { throw DemoRefused("Wait for the duck to be standing and idle") }
        if actor != "operator", !(Self.small.contains(cmd.action) || cmd.action == "combo" || (show != nil || cmd.action == "play" || cmd.action == "photo") && preferences.moves) { throw DemoRefused("This control is manual") }
        if inTheWay { throw DemoRefused("\(Self.gameNames[d.games.keys.first!]!) is running. End it first.") }
        let effect = d.control.effect != nil
        if cmd.action == "drive" { return try drive(d, peer, cmd, actor: actor, show: show, busy: effect) }

        if d.control.driver != nil && !beside || effect || !d.isReal && d.playing != nil { throw DemoRefused("Wait for the current action to finish") }
        let riding = cmd.action == "sound" && cmd.name == "wheee", pace = riding ? "wheee" : cmd.action
        if real - (peer.lastWrite[d.id + pace] ?? -.infinity) < Self.pacing[pace] ?? 0.35, !(riding && !cmd.on) { throw DemoRefused("Wait a moment between commands") }
        if cmd.action == "combo" { return try startCombo(d, peer, cmd.steps, actor: actor) }
        let (title, seconds, said) = try act(d, peer, cmd, actor: actor, show: show)
        peer.lastWrite[d.id + pace] = real
        if !["aim", "pose", "mouth"].contains(cmd.action), !riding { note(actor, cmd.action, title, d) }
        if seconds > 0 { d.control.effect = cmd.name.isEmpty ? cmd.action : cmd.name; d.control.until = now + seconds }
        if !d.isReal, ["sound", "express"].contains(cmd.action), !(riding && !cmd.on) {
            let fresh = !(riding && d.control.cue?.path.contains("wheee") == true && now - d.soundAt < 0.6)
            if fresh { d.control.cue = (peer.id, (d.control.cue?.n ?? 0) + 1, cmd.action == "express" ? "/api/emotions/\(cmd.name)/audio" : "/api/sounds/\(cmd.name)/\(Int.random(in: 0...1, using: &random))") }
        }
        if cmd.action == "sound", cmd.on || !riding { d.soundAt = now }
        record(d, cmd, title, show: show)
        return said ?? "\(title) accepted"
    }

    private func drive(_ d: DemoDuck, _ peer: DemoPeer, _ cmd: DemoCommand, actor: String, show: DemoShow?, busy: Bool) throws -> String {
        guard !busy, d.standing else { throw DemoRefused("Wait for the duck to be standing and idle") }
        if real - (peer.lastWrite[d.id + "drive"] ?? -.infinity) < 0.048 { return "Throttled" }
        let norm = max(1, hypot(cmd.x, cmd.y)), side = DemoStep.back
        if d.control.driver == nil {
            level(d); d.gaze = d.isReal ? DemoPose() : d.gaze
            note(actor, "drive", show == nil ? "Driving by hand" : "Walking in a combo", d)
        }
        d.twist = DemoTwist(x: min(DemoStep.top, max(-DemoStep.back, cmd.x * cmd.speed / norm)), y: min(side, max(-side, cmd.y * cmd.speed / norm)), turn: cmd.turn * DemoStep.rate)
        d.driveAt = now
        d.control.driver = peer; d.control.deadline = now + 0.32; d.control.byCamera = cmd.camera
        peer.lastWrite[d.id + "drive"] = real
        record(d, cmd, "Drive", show: show)
        return "Sent"
    }

    /// Everything that is not driving: its name for the log, how long it takes, and a special answer if there is one.
    private func act(_ d: DemoDuck, _ peer: DemoPeer, _ cmd: DemoCommand, actor: String, show: DemoShow?) throws -> (String, Double, String?) {
        let degrees = Double.pi / 180, needsFeet = DemoRefused("The duck must be standing first")
        switch cmd.action {
        case "head":
            func kept(_ v: Double, _ axis: String) -> Double { let r = DemoStep.head[axis]!; return min(r.upperBound, max(r.lowerBound, v)) }
            let yaw = kept(cmd.yaw, "yaw"), pitch = kept(cmd.pitch, "pitch"), roll = kept(cmd.roll, "roll"), neck = kept(cmd.neck, "neck")
            d.gaze.neck = neck * degrees; d.gaze.nod = pitch * degrees; d.gaze.look = yaw * degrees; d.gaze.tilt = roll * degrees
            let short = DemoStep.short, far = yaw != cmd.yaw || pitch != cmd.pitch || roll != cmd.roll || neck != cmd.neck
            return ("Gaze yaw \(short(yaw))°, pitch \(short(pitch))°, roll \(short(roll))°" + (far ? ", as far as the head turns" : ""), 0, nil)
        case "aim":
            let look = d.gaze.look - atan(cmd.x * DemoEye.tangent * cmd.aspect), nod = d.gaze.nod + atan(cmd.y * DemoEye.tangent)
            d.gaze.look = min(170 * degrees, max(-170 * degrees, look)); d.gaze.nod = min(90 * degrees, max(-90 * degrees, nod))
            return ("Gaze", 0, d.gaze.look == look && d.gaze.nod == nod ? "Looking there" : "Looking as far that way as the head turns")
        case "pose":
            for (key, v) in [("height", cmd.height), ("roll", cmd.roll), ("pitch", cmd.pitch)] {
                let r = DemoStep.body[key]!
                if !r.contains(v) { throw DemoRefused("The body \(key) goes from \(Int(r.lowerBound)) to \(Int(r.upperBound)) \(key == "height" ? "millimetres" : "degrees")") }
            }
            guard d.standing else { throw needsFeet }
            d.height = cmd.height; d.roll = cmd.roll * degrees; d.pitch = cmd.pitch * degrees
            d.control.stance.height = cmd.height; d.control.stance.roll = cmd.roll; d.control.stance.pitch = cmd.pitch
            return ("Pose", 0, nil)
        case "mouth":
            d.beak = cmd.level; d.control.stance.open = cmd.level
            return ("Beak", 0, nil)
        case "sound":
            guard DemoStep.sounds.contains(cmd.name) else { throw DemoRefused("Unknown voice-bank sound") }
            return ("Sound · \(cmd.name)", 0, nil)
        case "light":
            guard cmd.name.isEmpty || DemoStep.lights.contains(cmd.name) else { throw DemoRefused("The light can be \(DemoStep.lights.joined(separator: ", "))") }
            if cmd.on { d.lightColor = cmd.name.isEmpty ? d.lightColor : cmd.name; d.lightLevel = cmd.level }
            d.light = cmd.on
            return ("Light · \(cmd.on ? d.lightColor : "off")", 0, nil)
        case "volume":
            d.volume = Int((cmd.level * 100).rounded())
            return ("Volume · \(d.volume)%", 0, "Volume \(d.volume)%")
        case "photo":
            guard d.standing else { throw needsFeet }
            guard d.isReal else { throw DemoRefused("A simulated duck has no camera of its own") }
            care(d).took(shot(d).jpeg(), "duck-\(Int(Date().timeIntervalSince1970) % 1_000_000)")
            return ("Photo", 3, nil)
        case "play":
            guard let game = GameName(rawValue: cmd.name) else { throw DemoRefused("Unknown game") }
            guard !d.sitting else { throw needsFeet }
            if game == .follow, !d.isReal { throw DemoRefused("A simulated duck has no camera to follow you with") }
            level(d)
            if game == .follow { d.friend = d.somewhere() ?? (d.x + 0.5, d.y) }
            d.games = [game: DemoGame(alone: cmd.alone, since: now)]
            return (Self.gameNames[game]!, 0, "\(Self.gameNames[game]!) started")
        case "express":
            guard let track = content.faces[cmd.name] else { throw DemoRefused("Expression unavailable on this duck") }
            if actor != "operator", track.seats, show == nil || !preferences.moves { throw DemoRefused("That expression changes posture. Use the controls.") }
            level(d); d.perform(cmd.name, track, now)
            return ("Expression · \(cmd.name)", track.seconds, nil)
        case "move":
            guard let known = d.moves.first(where: { $0.move.name == cmd.name }) else { throw DemoRefused("This duck does not have that move") }
            if actor != "operator", d.isReal, !known.move.trusted { throw DemoRefused("That move has not passed a rehearsal. Only a person can run it.") }
            guard d.sitting == known.seated, known.seated || d.standing else { throw DemoRefused(known.seated ? "Sit the duck down first" : "The duck must be standing first") }
            level(d); d.falls = !known.move.trusted && d.isReal; d.perform(cmd.name, known.track, now)
            return ("Move · \(known.move.label)", known.move.seconds, nil)
        case "seat":
            let title = d.sitting ? "Stand" : "Sit"
            guard cmd.name == title.lowercased() else { throw DemoRefused("Posture changed. Check the robot first.") }
            level(d); d.sitting.toggle()
            return (title, seatSeconds(d), nil)
        default: throw DemoRefused("Unsupported action")
        }
    }
    func seatSeconds(_ d: DemoDuck) -> Double { d.isReal ? 2.4 : 1.2 }

    // MARK: What a screen is told

    func aboutJSON(_ d: DemoDuck) -> JSON {
        ["id": .string(d.id), "name": .string(d.name), "color": .string(d.color.rawValue), "mode": .string(d.mode.rawValue), "allow_motion": .bool(d.allowMotion),
         "version": !d.online ? [:] : ["api_version": 79, "daemon_version": d.isReal ? "1.4.0" : "simulator"], "client_version": 79,
         "beacon": d.isReal && d.online ? 20713 : .null, "expressions": .strings(d.online ? content.faces.keys.sorted() : []), "moves": .array(d.online ? d.moves.map(\.json) : [])]
    }
    func liveJSON(_ d: DemoDuck, _ peer: DemoPeer?, detailed: Bool) -> JSON {
        let c = d.control, online = d.online, t = now - began
        var data: [String: JSON] = [
            "online": .bool(online), "away": .bool(online && d.isReal && scenes.contains(.away)), "error": online ? "" : .maybe(blocked(d)), "locomotion": online ? "walk" : .null, "petted": .bool(now < d.pettedUntil), "camera": .bool(online && d.isReal),
            "glances": d.isReal ? true : .null,
            "scanned": .null,
            "beak": online ? ["open": .number(c.stance.open), "holds": d.isReal && c.stance.open == 0 ? false : .null] : .null,
            "collecting": .bool(captures[d.id] != nil), "capture_error": false, "recording": takes.recording[d.id].map { .number((now - $0).rounded(.down)) } ?? .null,
            "stance": ["height": .number(c.stance.height), "roll": .number(c.stance.roll), "pitch": .number(c.stance.pitch), "open": .number(c.stance.open)],
            "games": .strings(online ? d.games.keys.map(\.rawValue) : []), "play": online ? d.playJSON(t) : [:],
            "sees": .array(online ? d.sees.map { ["label": .string($0.label), "box": .readings($0.box), "score": .number($0.score ?? 0)] } : []),
            "nearby": online && d.isReal ? [["id": 41822, "rssi": .number((-68 + 4 * sin(t / 9)).rounded()), "age": 240, "singing": false]] : [],
            "cue": c.cue.flatMap { $0.peer == peer?.id ? [.number(Double($0.n)), .string($0.path)] : nil } ?? .null,
        ]
        data["found"] = foundJSON(d); data["scanned"] = scannedJSON(d)
        let mover = c.driver ?? c.show?.peer, other = mover?.line != nil && mover !== peer
        data["control"] = [
            "epoch": .number(Double(c.epoch)), "stamp": .number(real), "armed": .bool(!c.off), "paused": .bool(c.off), "pause_reason": .string(c.off ? "Motion is off" : ""),
            "holding": .bool(peer != nil && d.isReal && !c.off), "keep": .bool(!c.off), "busy": false, "holder": .null, "guest": false,
            "by": .maybe(other ? "Another screen" : nil), "next": .strings([]),
            "blocked": .maybe(blocked(d)), "driving": .bool(c.driver != nil), "effect": .maybe(c.effect),
            "combo": c.show.map { ["steps": .strings($0.steps.map(\.label)), "at": .number(Double($0.at))] } ?? .null,
        ]
        guard online else {
            for key in ["t", "policy", "loop", "move", "safety", "joints", "head", "sim_pose", "sim_body", "sim_room", "light", "volume", "seat"] { data[key] = .null }
            data["health"] = [:]; data["readiness"] = ["enabled": .null, "homed": .null, "sitting": .null]
            return .object(data)
        }
        data["t"] = .number(t); data["policy"] = .string(d.policy)
        data["joints"] = .readings(d.joints); data["head"] = .readings([d.head.neck, d.head.nod, d.head.look, d.head.tilt])
        data["sim_pose"] = d.isReal ? .null : .readings([d.x, d.y, d.yaw]); data["sim_body"] = d.isReal ? .null : d.bodyJSON
        data["sim_room"] = d.isReal ? .null : .readings([d.ball.x, d.ball.y, d.dot.x, d.dot.y])
        let asked = d.twist.isZero ? d.pace : d.twist, near = !d.twist.isZero && hypot(d.pace.x, d.pace.y) < 0.5 * hypot(d.twist.x, d.twist.y)
        data["move"] = ["applied": .readings([d.pace.x, d.pace.y, d.pace.turn]), "requested": .readings([asked.x, asked.y, asked.turn]), "limited_by": near ? ["ramp"] : []]
        data["loop"] = ["hz": d.isReal ? .number((499 + 2 * sin(t)).rounded() / 10) : 50, "missed": d.isReal ? .number((t / 40).rounded(.down)) : 0]
        data["safety"] = ["fallen": .bool(d.fallen), "picked_up": .bool(d.pickedUp), "limp": .bool(d.limp), "gravity": d.fallen ? [0.94, 0.1, -0.3] : .readings([sin(d.lean), sin(d.sway), -cos(d.lean)])]
        data["health"] = ["healthy": .bool(!d.limp), "battery": ["volts": .number((d.volts * 100).rounded() / 100), "percent": .number(d.battery.rounded())],
                          "motors": JSON.object(["max_c": .number((d.heat * 10).rounded() / 10)]).with(d.isReal ? ["hottest": "left_knee", "mean_c": .number((d.heat * 10 - 48).rounded() / 10)] : [:]), "cpu_temp_c": .number((d.cpu * 10).rounded() / 10)]
        data["readiness"] = ["enabled": .bool(d.started), "homed": .bool(d.started), "sitting": .bool(d.sitting)]
        data["seat"] = .bool(d.sitting); data["volume"] = .number(Double(d.volume))
        data["light"] = ["on": .bool(d.light), "color": .string(d.lightColor), "level": .reading(d.lightLevel)]
        guard detailed else { return .object(data) }
        data["targets"] = .readings(d.targets)
        data["velocities"] = d.isReal ? .readings(d.velocities) : .null
        data["currents_ma"] = d.isReal ? .array(d.velocities.enumerated().map { .number((38 + 14 * sin(t * 0.7 + Double($0.offset)) + abs($0.element) * 70).rounded()) }) : .null
        for view in peer?.views ?? [] { data[view.rawValue] = d.isReal && view == .depth ? depthJSON(d, t) : sensor(view, d, t) }
        return .object(data)
    }
    func sensor(_ view: Sense, _ d: DemoDuck, _ t: Double) -> JSON {
        func fresh(_ seen: JSON, info: JSON = .null) -> JSON { ["seen": seen, "age": 0.04, "info": info, "trouble": .null] }
        let q = [cos(d.lean / 2), 0, sin(d.lean / 2), 0]
        switch view {
        case .map:
            let here = Pose(x: d.x, y: d.y, yaw: d.yaw)
            return fresh(["pose": ["x": .reading(here.x), "y": .reading(here.y), "yaw": .reading(here.yaw)], "collecting": .bool(d.collecting), "keyframes": .number(Double(d.map.stops.count))]).with([
                "places": .array(d.places.map { ["name": .string($0.name), "x": .reading($0.x), "y": .reading($0.y)] }),
                "route": .array(d.control.show.map { $0.route.isEmpty ? [] : [.readings([d.x, d.y])] + $0.route.map { .readings([$0.x, $0.y]) } } ?? []),
                "sightings": .array(d.sightings.map { ["label": .string($0.label), "x": .reading($0.x), "y": .reading($0.y), "last": .number($0.last)] }),
            ])
        case .depth:
            return fresh(["rows": 8, "cols": 8, "mm": .array(d.depth().map { $0.map(JSON.number) ?? .null }), "at": .null], info: d.isReal ? ["seq": .number((t * 15).rounded()), "rows": 8, "cols": 8] : .null)
        case .pad:
            guard d.isReal else { return ["seen": .null, "age": .null, "info": .null, "trouble": .null, "imu": ["seen": [:], "age": .null, "info": .null, "trouble": .null]] }
            return fresh(["name": "Xbox Wireless Controller", "held": [], "last": "BTN_SOUTH", "axes": ["ABS_X": .number((300 * sin(t)).rounded()), "ABS_Y": .number((260 * cos(t * 0.8)).rounded()), "ABS_RX": 0, "ABS_RY": 0]])
                .with(["imu": ["seen": [:], "age": .null, "info": .null, "trouble": .null]])
        case .updates: return ["progress": .object(firmware[d.id]?.progress ?? [:]), "error": .null]
        case .diagnostics:
            var out: [String: JSON] = [
                "odom": ["position": .readings([d.x, d.y, 0.2]), "yaw": .reading(d.yaw)], "model": ["trunk_height_m": 0.2],
                "frames": ["tof": ["pos": [0, 0, 0], "quat": .readings([cos(d.head.look / 2), 0, sin(d.head.nod / 2), sin(d.head.look / 2)])]],
                "camera": d.isReal ? ["width": 640, "height": 480, "rotate": 0, "fps": 10] : [:], "detectors": d.isReal ? ["duck": ["took_ms": 41]] : [:], "frame_age_ms": d.isReal ? 60 : .null,
            ]
            out.merge(d.gamesJSON(now)) { $1 }
            // A simulated duck has no ears and no sensor in its chest.
            if d.isReal {
                out["imu"] = ["quat": .readings(q), "gyro": .readings([0.01 * sin(t * 3), 0.01 * cos(t * 2), d.pace.turn]), "accel": .readings([0.1 * sin(t * 5), 0.05, 9.81])]
                out["hearing"] = ["level": .reading(0.04 + 0.03 * abs(sin(t * 1.7))), "petting": .bool(now < d.pettedUntil), "voice": false]
                out["sample_time_ms"] = .number((Date().timeIntervalSince1970 * 1000).rounded())
            }
            return .object(out)
        case .imu:
            guard d.isReal else { return ["seen": .null, "age": .null, "info": .null, "trouble": .null] }
            return fresh(["quat": .readings([cos(d.head.look / 2), 0, sin(d.head.nod / 2), sin(d.head.look / 2)]), "gyro": .readings([0.01 * sin(t * 4), 0.02 * cos(t * 3), 0]), "accel": .readings([9.81 * sin(d.head.nod), 0, 9.81 * cos(d.head.nod)]), "t_ns": .number((now * 1e9).rounded())])
        }
    }
}
