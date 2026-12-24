import Foundation

public enum Shell: String, Codable, CaseIterable, Sendable, Identifiable {
    case cream, sky, lavender, graphite
    public var id: String { rawValue }
}

public enum Mode: String, Codable, Sendable { case sim, robot }

/// A move the duck has learned.
public struct Move: Codable, Hashable, Sendable, Identifiable {
    public var name, label: String
    public var seconds: Double
    public var about, source: String
    /// False when it fell over in its rehearsal.
    public var trusted: Bool
    public var travel, height: Double
    /// True when it lay down on the way in its rehearsal and got up again.
    public var tipped: Bool
    public var id: String { name }

    public init(name: String, label: String, seconds: Double = 1, about: String = "", source: String = "",
                trusted: Bool = true, travel: Double = 0, height: Double = 0, tipped: Bool = false) {
        self.name = name; self.label = label; self.seconds = seconds; self.about = about
        self.source = source; self.trusted = trusted; self.travel = travel; self.height = height; self.tipped = tipped
    }
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        name = try c.decode(String.self, forKey: .name)
        label = c.get(.label, name.titled)
        seconds = c.get(.seconds, 1); about = c.get(.about, ""); source = c.get(.source, "")
        trusted = c.get(.trusted, true); travel = c.get(.travel, 0); height = c.get(.height, 0); tipped = c.get(.tipped, false)
    }
}

/// Who a duck is. Changes rarely; arrives in the `flock` message.
public struct About: Codable, Hashable, Sendable, Identifiable {
    public var id, name: String
    public var color: Shell
    public var mode: Mode
    public var allowMotion: Bool
    public var version: JSON
    /// The robot protocol the dashboard was made for; the robot's own is `version.api_version`.
    public var clientVersion: Int? = nil
    public var beacon: Int?
    public var expressions: [String]
    public var moves: [Move]

    enum CodingKeys: String, CodingKey {
        case id, name, color, mode, version, beacon, expressions, moves
        case allowMotion = "allow_motion", clientVersion = "client_version"
    }
    public init(id: String, name: String, color: Shell = .cream, mode: Mode = .sim, allowMotion: Bool = false,
                version: JSON = .null, beacon: Int? = nil, expressions: [String] = [], moves: [Move] = []) {
        self.id = id; self.name = name; self.color = color; self.mode = mode; self.allowMotion = allowMotion
        self.version = version; self.beacon = beacon; self.expressions = expressions; self.moves = moves
    }
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        name = c.get(.name, id); color = c.get(.color, .cream); mode = c.get(.mode, .robot)
        allowMotion = c.get(.allowMotion, false); version = c.get(.version, .null); clientVersion = c.get(.clientVersion); beacon = c.get(.beacon)
        expressions = c.get(.expressions, []); moves = c.get(.moves, [])
    }
}

public struct Pose: Codable, Hashable, Sendable {
    public var x, y, yaw: Double
    public init(x: Double, y: Double, yaw: Double) { self.x = x; self.y = y; self.yaw = yaw }
}
public struct Place: Codable, Hashable, Sendable, Identifiable {
    public var name: String
    public var x, y: Double
    public var id: String { name }
    public init(name: String, x: Double, y: Double) { self.name = name; self.x = x; self.y = y }
}
/// Something the camera recognised, and where on the map.
public struct Sighting: Codable, Hashable, Sendable {
    public var label: String
    public var x, y, last: Double
}
/// Something in the camera picture now. `box` is its left, top, right and bottom edge, each 0…1 of the picture.
public struct Seen: Codable, Hashable, Sendable {
    public var label: String
    public var box: [Double]
    /// How sure the camera watch is. The finder does not say.
    public var score: Double?
    public init(label: String, box: [Double], score: Double? = nil) { self.label = label; self.box = box; self.score = score }
}
/// Another duck heard over Bluetooth.
public struct Heard: Codable, Hashable, Sendable, Identifiable {
    public var id: Int
    public var rssi, age: Double?
    public var singing: Bool
}

public enum GameName: String, Codable, Sendable { case ball, laser, solo, theremin, follow }

public struct Control: Codable, Hashable, Sendable {
    public struct Combo: Codable, Hashable, Sendable {
        public var steps: [String]
        public var at: Int
    }
    public var epoch = -1
    public var stamp = 0.0
    /// Motion is one switch for everybody and stays as somebody left it. Older dashboards gave the controls to one screen
    /// at a time, so only with them there is something to take over or to keep.
    public var shared = true
    /// This connection may move the duck.
    public var armed = false
    public var paused = false
    public var pauseReason = ""
    /// Someone else has the controls. Only with an older dashboard.
    public var busy = false
    public var holder: String?
    public var guest = false
    public var driving = false
    /// Why the duck cannot move now, in words for the person.
    public var blocked: String?
    public var effect: String?
    public var combo: Combo?
    /// A real duck's motion is on, and this person may switch it off.
    public var holding = false
    /// Motion stays on when nobody is connected, so agents may move the duck.
    public var keep = false

    enum CodingKeys: String, CodingKey {
        case epoch, stamp, armed, paused, busy, holder, guest, driving, blocked, effect, combo, holding, keep
        case pauseReason = "pause_reason"
    }
    /// Who else moves the duck now. Dashboards tell it since nobody has the controls alone.
    private enum Newer: String, CodingKey { case by }
    public init() {}
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        shared = try decoder.container(keyedBy: Newer.self).contains(.by)
        epoch = c.get(.epoch, -1); stamp = c.get(.stamp, 0); armed = c.get(.armed, false)
        paused = c.get(.paused, false); pauseReason = c.get(.pauseReason, ""); busy = c.get(.busy, false)
        holder = c.get(.holder); guest = c.get(.guest, false); driving = c.get(.driving, false)
        blocked = c.get(.blocked); effect = c.get(.effect); combo = c.get(.combo)
        holding = c.get(.holding, false); keep = c.get(.keep, false)
    }
}

public struct Health: Codable, Hashable, Sendable {
    public struct Battery: Codable, Hashable, Sendable { public var percent: Double; public var volts: Double? }
    public struct Motors: Codable, Hashable, Sendable {
        public var maxC: Double?
        public var hottest: String?
        enum CodingKeys: String, CodingKey { case hottest; case maxC = "max_c" }
    }
    public var healthy: Bool?
    public var reason: String?
    public var cpuTempC: Double?
    public var motors: Motors?
    public var battery: Battery?
    enum CodingKeys: String, CodingKey { case healthy, reason, motors, battery; case cpuTempC = "cpu_temp_c" }
    public init() {}
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        healthy = c.get(.healthy); reason = c.get(.reason); cpuTempC = c.get(.cpuTempC)
        motors = c.get(.motors); battery = c.get(.battery)
    }
}

public struct Loop: Codable, Hashable, Sendable { public var hz: Double; public var missed: Double }
public struct Motion: Codable, Hashable, Sendable {
    public var applied, requested: [Double]
    public var limitedBy: [String]
    public var source: String?
    enum CodingKeys: String, CodingKey { case applied, requested, source; case limitedBy = "limited_by" }
}
public struct Safety: Codable, Hashable, Sendable {
    public var fallen, pickedUp, limp: Bool?
    public var gravity: [Double]?
    enum CodingKeys: String, CodingKey { case fallen, limp, gravity; case pickedUp = "picked_up" }
}
public struct Readiness: Codable, Hashable, Sendable {
    public var homed, enabled, sitting: Bool?
    public init(homed: Bool? = nil, enabled: Bool? = nil, sitting: Bool? = nil) {
        self.homed = homed; self.enabled = enabled; self.sitting = sitting
    }
}
public struct Stance: Codable, Hashable, Sendable {
    public var height = 0.0, roll = 0.0, pitch = 0.0
    /// How far the beak is open, 0…1.
    public var open = 0.0
    public init() {}
}
public struct Light: Codable, Hashable, Sendable { public var on: Bool; public var color: String; public var level: Double }

/// A sensor the app watches: what it saw, how old that is in seconds, and what is wrong with it.
public struct Sensor<T: Codable & Hashable & Sendable>: Codable, Hashable, Sendable {
    public var seen: T?
    public var age: Double?
    public var info: JSON?
    public var trouble: String?
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        seen = c.get(.seen); age = c.get(.age); info = c.get(.info); trouble = c.get(.trouble)
    }
    public init(seen: T?, age: Double? = 0, info: JSON? = nil, trouble: String? = nil) {
        self.seen = seen; self.age = age; self.info = info; self.trouble = trouble
    }
}
public struct MapView: Codable, Hashable, Sendable {
    public struct Status: Codable, Hashable, Sendable {
        public var pose: Pose?
        public var lost: String?
        public var collecting: Bool?
        public var keyframes: Int?
    }
    public var seen: Status?
    public var age: Double?
    public var info: JSON?
    public var trouble: String?
    public var places: [Place]
    public var route: [[Double]]
    public var sightings: [Sighting]
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        seen = c.get(.seen); age = c.get(.age); info = c.get(.info); trouble = c.get(.trouble)
        places = c.get(.places, []); route = c.get(.route, []); sightings = c.get(.sightings, [])
    }
}
public struct Depth: Codable, Hashable, Sendable {
    public var rows, cols: Int
    public var mm: [Double?]
    /// Where each of them is in the camera picture, 0…1 from the top left. Nil for a simulated duck and on older dashboards.
    public var at: [CGPoint?]?
    public init(rows: Int, cols: Int, mm: [Double?], at: [CGPoint?]? = nil) { self.rows = rows; self.cols = cols; self.mm = mm; self.at = at }
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        rows = try c.decode(Int.self, forKey: .rows); cols = try c.decode(Int.self, forKey: .cols); mm = try c.decode([Double?].self, forKey: .mm)
        // Without its places the distances are still worth something.
        at = c.get(.at)
    }
}
/// The last NFC tag somebody held to a duck's head, or put into its beak.
public struct Scan: Codable, Hashable, Sendable {
    public struct Record: Codable, Hashable, Sendable { public var type, value: String }
    public var uid: String
    public var records: [Record]
    /// Seconds since 1970.
    public var at: Double
    public init(uid: String, records: [Record] = [], at: Double) { self.uid = uid; self.records = records; self.at = at }
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        uid = try c.decode(String.self, forKey: .uid); at = try c.decode(Double.self, forKey: .at); records = c.get(.records, [])
    }
    /// What it says, or its number. `known`: what the texts that the duck acts on by itself mean.
    public func words(known: [String: String] = [:]) -> String {
        let said = records.map { known[$0.value] ?? $0.value }.filter { !$0.isEmpty }.joined(separator: ", ")
        return said.isEmpty ? uid : said
    }
}
public struct Pad: Codable, Hashable, Sendable {
    public var seen: JSON?
    public var age: Double?
    public var info: JSON?
    public var trouble: String?
    public var imu: Sensor<JSON>?
}

/// How a duck is now. Arrives about 15 times a second in the `state` message.
public struct Live: Codable, Hashable, Sendable {
    public var online = false
    /// A real duck on another Wi-Fi, which the dashboard reaches over the internet.
    public var away = false
    public var error = ""
    public var policy, locomotion: String?
    /// Radians, 15 joints: left leg 0–4 (hip yaw, hip roll, hip pitch, knee, ankle), neck pitch, head pitch, head yaw,
    /// head roll, beak, right leg 10–14.
    public var joints, targets, velocities, currents: [Double]?
    public var head: [Double]?
    /// Simulated ducks only: x, y and yaw in the room.
    public var simPose: [Double]?
    /// Simulated ducks only: height or null, then the trunk's quaternion w, x, y, z.
    public var simBody: [Double?]?
    public var simRoom: [Double]?
    public var t = 0.0
    public var loop: Loop?
    public var move: Motion?
    public var safety: Safety?
    public var health = Health()
    public var readiness = Readiness()
    /// Sitting, standing, or null when it cannot sit.
    public var seat: Bool?
    public var games: [GameName] = []
    public var play: JSON = .null
    public var sees: [Seen] = []
    /// Nil without a finder. See `shownBoxes`.
    public var found: Found?
    public var scanned: Scan?
    public var nearby: [Heard] = []
    public var stance = Stance()
    public var light: Light?
    public var volume: Double?
    public var petted = false
    public var camera = false
    public var collecting = false
    public var captureError = false
    /// Seconds of the running telemetry recording.
    public var recording: Double?
    /// A number that changes with every sound, and the sound's path on the dashboard.
    public var cue: JSON?
    public var control = Control()
    // Only for the one selected duck, and only while watched.
    public var map: MapView?
    public var depth: Sensor<Depth>?
    public var pad: Pad?
    public var updates: JSON?
    public var diagnostics: JSON?
    public var imu: Sensor<JSON>?

    enum CodingKeys: String, CodingKey {
        case online, away, error, policy, locomotion, joints, targets, velocities, head, t, loop, move, safety, health
        case readiness, seat, games, play, sees, found, scanned, nearby, stance, light, volume, petted, camera, collecting
        case recording, cue, control, map, depth, pad, updates, diagnostics, imu
        case currents = "currents_ma", simPose = "sim_pose", simBody = "sim_body", simRoom = "sim_room"
        case captureError = "capture_error"
    }
    public init() { control.blocked = "Waiting for the dashboard" }
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        online = c.get(.online, false); away = c.get(.away, false); error = c.get(.error, ""); policy = c.get(.policy); locomotion = c.get(.locomotion)
        joints = c.get(.joints); targets = c.get(.targets); velocities = c.get(.velocities); currents = c.get(.currents)
        head = c.get(.head); simPose = c.get(.simPose); simBody = c.get(.simBody); simRoom = c.get(.simRoom)
        t = c.get(.t, 0); loop = c.get(.loop); move = c.get(.move); safety = c.get(.safety)
        health = c.get(.health, Health()); readiness = c.get(.readiness, Readiness()); seat = c.get(.seat)
        games = (c.get(.games, [String]())).compactMap(GameName.init); play = c.get(.play, .null)
        sees = c.get(.sees, []); found = c.get(.found); scanned = c.get(.scanned); nearby = c.get(.nearby, []); stance = c.get(.stance, Stance())
        light = c.get(.light); volume = c.get(.volume); petted = c.get(.petted, false); camera = c.get(.camera, false)
        collecting = c.get(.collecting, false); captureError = c.get(.captureError, false)
        recording = c.get(.recording); cue = c.get(.cue); control = c.get(.control, Control())
        map = c.get(.map); depth = c.get(.depth); pad = c.get(.pad); updates = c.get(.updates)
        diagnostics = c.get(.diagnostics); imu = c.get(.imu)
    }
}

/// A duck as the app shows it: who it is and how it is now.
@dynamicMemberLookup
public struct Duck: Hashable, Sendable, Identifiable {
    public var about: About
    public var live: Live
    public var id: String { about.id }
    public var name: String { about.name }
    public init(about: About, live: Live = Live()) { self.about = about; self.live = live }
    public subscript<T>(dynamicMember path: KeyPath<About, T>) -> T { about[keyPath: path] }
    public subscript<T>(dynamicMember path: KeyPath<Live, T>) -> T { live[keyPath: path] }

    public var isReal: Bool { about.mode == .robot }
    /// May act now. The same rule as the dashboard's `ready`.
    public var ready: Bool {
        let c = live.control
        return live.online && c.armed && (c.blocked ?? "").isEmpty && c.effect == nil && c.combo == nil
    }
    public var canWalk: Bool { ready && live.seat != true }
    /// Ready, and no game is running.
    public var free: Bool { ready && live.games.isEmpty }
    /// Motion can be switched on from here.
    public var canEnable: Bool {
        let c = live.control
        return live.online && !c.armed && (c.blocked ?? "").isEmpty && (!c.busy || c.guest)
    }
    public var battery: Int? { live.health.battery.map { Int(near: $0.percent) } }
    public var fallen: Bool { live.safety?.fallen == true }

    /// One word for how it is doing. `warn` when a person should look.
    public var mood: (text: String, warn: Bool) {
        let c = live.control
        guard live.online else { return ("Offline", true) }
        let performing = c.effect != nil || c.combo != nil
        if fallen, !performing { return ("Fallen", true) }
        if live.safety?.pickedUp == true { return ("Held", true) }
        if live.safety?.limp == true { return ("Limp", true) }
        if c.paused { return ("Motion off", true) }
        if live.petted { return ("Petted", false) }
        let policy = live.policy ?? ""
        return (about.moves.first { $0.name == policy }?.label ?? (policy.isEmpty ? "Ready" : policy.titled), false)
    }
    /// What it is performing now, or "".
    public var performing: String {
        if let combo = live.control.combo, combo.steps.indices.contains(combo.at) {
            return "\(combo.at + 1) of \(combo.steps.count) · \(combo.steps[combo.at])"
        }
        if let effect = live.control.effect { return about.moves.first { $0.name == effect }?.label ?? effect.titled }
        return ""
    }
}

extension String {
    /// "ground_pick" → "Ground pick".
    public var titled: String { prefix(1).uppercased() + dropFirst().replacingOccurrences(of: "_", with: " ") }
}
