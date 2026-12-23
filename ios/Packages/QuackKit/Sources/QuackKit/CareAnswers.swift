import Foundation

// What the robot's firmware answers, made ready for a screen. The shapes belong to the robot and change with its
// versions, so every field may be missing and nothing here throws: a screen shows what it does understand.

/// `robot.health`
public struct CareHealth: Hashable, Sendable {
    public var healthy: Bool?
    /// Works, with a part missing or failing.
    public var degraded: Bool
    public var reason: String
    public var percent, volts, hottestC, meanC, boardC: Double?
    public var hottest: String
    /// The board slowed itself down to cool off: its level, and the speed now in GHz.
    public var slowed: Int?
    public var slowedMost: Int?
    public var gigahertz: Double?
    public var hz, targetHz: Double?
    public var late: Int?
    /// Motors that do not answer on the bus.
    public var missing: [Int]
    public var busErrors: Int?
    public var hasBus: Bool
    /// The balance sensor: ready, warming up or missing. Nil when the robot does not say.
    public var balance: String?
    /// Rarely needed numbers, in the order to show them.
    public var more: [CareFact]

    public init(_ j: JSON) {
        healthy = j["healthy"].bool; degraded = j["degraded"].bool ?? false; reason = j["reason"].string ?? ""
        percent = j["battery"]["percent"].double; volts = j["battery"]["volts"].double
        let motors = j["motors"], slow = j["cpu_throttle"], loop = j["control_loop"], bus = j["bus"], imu = j["imu"]
        hottestC = motors["max_c"].double; meanC = motors["mean_c"].double; hottest = motors["hottest"].string ?? ""
        boardC = j["cpu_temp_c"].double
        slowed = slow["level"].int; slowedMost = slow["max_level"].int; gigahertz = slow["khz"].double.map { $0 / 1e6 }
        hz = loop["achieved_hz"].double; targetHz = loop["target_hz"].double; late = loop["missed"].int
        hasBus = bus.object != nil; missing = bus["missing"].array?.compactMap(\.int) ?? []; busErrors = bus["consecutive_errors"].int
        balance = imu.object == nil ? nil : imu["missing"].bool == true ? "Missing" : imu["ready"].bool == true ? "Ready" : "Warming up"
        more = CareFact.list([
            ("Mean motor temperature", meanC.map { CareWords.number($0, "°C") }),
            ("Motor strength (PWM goal)", j["goal_pwm"].double.map { CareWords.number($0) }),
            ("Throttle level", slowed.flatMap { level in slow["max_level"].int.map { "\(level) of \($0)" } }),
            ("Loop ticks", loop["ticks"].double.map { CareWords.number($0) }),
            ("Last tick", loop["last_tick_age_ms"].double.map { CareWords.number($0, "ms ago") }),
            ("Bus startup failures", bus["startup_failures"].double.map { CareWords.number($0) }),
            ("Old balance readings", imu["stale_blocks"].double.map { CareWords.number($0) }),
            ("Old readings in a row", imu["consecutive_stale_blocks"].double.map { CareWords.number($0) }),
        ])
    }
    /// The motor bus in words, or nil when the robot does not say.
    public var busText: String? {
        guard hasBus else { return nil }
        if !missing.isEmpty { return "No answer from motor " + missing.map(String.init).joined(separator: ", ") }
        return (busErrors ?? 0) > 0 ? "\(busErrors!) failed reads in a row" : "All motors answer"
    }
}

/// A label and what it says.
public struct CareFact: Hashable, Sendable, Identifiable {
    public var label, value: String
    public var id: String { label }
    public init(_ label: String, _ value: String) { self.label = label; self.value = value }
    /// Keeps only what the robot said.
    public static func list(_ rows: [(String, String?)]) -> [CareFact] { rows.compactMap { row in row.1.map { CareFact(row.0, $0) } } }
    /// Any answer as a list, for things only an engineer asks for.
    public static func all(_ j: JSON) -> [CareFact] { (j.object ?? [:]).sorted { $0.key < $1.key }.map { CareFact(CareWords.spoken($0.key), CareWords.plain($0.value)) } }
}

/// `robot.vetbook`: the robot's whole life.
public struct CareLife: Hashable, Sendable {
    public struct Motor: Hashable, Sendable, Identifiable {
        public var id: Int
        public var joint: String
        public var turns, hottestC: Double
        /// How often it switched itself off to save itself.
        public var cutouts: Int
        public var facts: [CareFact]
        /// The motors that did this job before.
        public var retired: [[CareFact]]
    }
    public struct Entry: Hashable, Sendable, Identifiable { public var id: Int; public var date: Date; public var kind, text: String }
    /// How it spent its time, in seconds.
    public struct Time: Hashable, Sendable, Identifiable { public var name: String; public var seconds: Double; public var id: String { name } }

    public var opened: Date?
    public var awake, distance: Double
    public var falls: Int?
    public var time: [Time]
    public var facts, activity, records: [CareFact]
    public var motors: [Motor]
    /// Newest first.
    public var diary: [Entry]

    public init(_ j: JSON) {
        let life = j["life"], tallies = life["tallies"], highs = life["highs"], lows = life["lows"]
        func seconds(_ v: JSON) -> String? { v.double.map(CareWords.span) }
        func count(_ v: JSON, _ unit: String = "") -> String? { v.double.map { CareWords.number($0, unit) } }
        opened = j["opened"].double.map(Date.init(timeIntervalSince1970:))
        awake = life["powered_s"].double ?? 0; distance = life["distance_m"].double ?? 0; falls = life["falls"].int
        time = [("Walking", "walking_s"), ("Standing", "standing_s"), ("Sitting", "sitting_s"), ("Held", "in_hands_s"), ("Fallen", "fallen_s")]
            .compactMap { name, key in life[key].double.flatMap { $0 > 0 ? Time(name: name, seconds: $0) : nil } }
        let skills = (life["skills"].object ?? [:]).sorted { ($0.value.double ?? 0, $1.key) > ($1.value.double ?? 0, $0.key) }
            .map { "\(CareWords.spoken($0.key)) \(Int(near: $0.value.double ?? 0))×" }.joined(separator: ", ")
        facts = CareFact.list([
            ("Falls", count(life["falls"])), ("Picked up", count(life["pickups"])), ("Petted", count(life["pets"])),
            ("Songs", count(life["songs"])), ("Sounds", count(tallies["sounds"])), ("Beak flaps", count(tallies["beak_flaps"])),
            ("Photos", count(tallies["photos"])), ("Charges", count(life["charges"])), ("Switched on", life["boots"].int.map { "\($0) \($0 == 1 ? "time" : "times")" }),
            ("Skills", skills.isEmpty ? nil : skills),
        ])
        activity = CareFact.list([
            ("Joints powered", seconds(life["torqued_s"])), ("Theremin", seconds(life["theremin_s"])), ("Choir", seconds(life["singing_s"])),
            ("Turns while walking", life["turned_rad"].double.map { CareWords.number(($0 / 2 / .pi).rounded()) }),
            ("Controller starts", count(life["starts"])), ("Version changes", count(life["updates"])), ("Soft landings", count(life["soft_landings"])),
            ("Ground picks", count(life["ground_picks"])), ("Sat down", count(life["sit_downs"])), ("Stood up", count(life["stand_ups"])),
            ("Woke up", count(life["wake_ups"])), ("Motor restarts", count(life["motor_reboots"])), ("Shutdowns", count(life["power_offs"])),
            ("Bus drops", count(life["bus_drops"])), ("Missed ticks", count(life["missed_ticks"])), ("Upside down", seconds(tallies["upside_down_s"])),
            ("Light on", seconds(tallies["flashlight_s"])), ("Light activations", count(tallies["flashlight_on"])), ("Gait changes", count(tallies["gait_changes"])),
            ("Slowed by heat", seconds(tallies["throttled_s"])), ("Video", seconds(tallies["video_s"])), ("Media sessions", count(tallies["remote_visits"])),
            ("Floor seen", count(tallies["surface_m2"], "m²")), ("Depth frames", count(tallies["tof_frames"])),
        ])
        func positive(_ v: JSON, _ unit: String) -> String? { v.double.flatMap { $0 == 0 ? nil : CareWords.number($0, unit) } }
        records = CareFact.list([
            ("Top speed", highs["top_speed_mps"].double.map { String(format: "%.2f m/s", $0) }),
            ("Longest walk without a fall", highs["walk_streak_m"].double.flatMap { $0 > 0 ? CareWords.number($0.rounded(), "m") : nil }),
            ("Longest on one charge", seconds(highs["on_one_charge_s"])), ("Fastest spin", highs["spin_dps"].double.map { CareWords.number($0.rounded(), "°/s") }),
            ("Steepest tilt it survived", highs["tilt_survived_deg"].double.map { CareWords.number($0.rounded(), "°") }),
            ("Nearest thing seen", lows["closest_mm"].double.map { CareWords.number(($0 / 10).rounded(), "cm") }),
            ("Farthest thing seen", highs["farthest_mm"].double.map { String(format: "%.1f m", $0 / 1000) }),
            ("Warmest motor", positive(life["hottest_motor_c"], "°C")), ("Hottest board", positive(life["hottest_cpu_c"], "°C")),
            ("Lowest voltage", positive(life["lowest_volts"], "V")), ("Highest voltage", positive(life["highest_volts"], "V")),
            ("Peak current", count(highs["peak_current_a"], "A")), ("Fastest joint", count(highs["joint_speed_dps"], "°/s")),
        ])
        func wear(_ m: JSON) -> [CareFact] {
            let w = m["wear"]
            func day(_ v: JSON) -> String? { v.double.flatMap { $0 > 0 ? CareWords.day($0) : nil } }
            return CareFact.list([
                ("Installed", day(m["installed"])), ("Retired", day(m["removed"])), ("Model", count(m["identity"]["model"])), ("Firmware", count(m["identity"]["firmware"])),
                ("Powered", seconds(w["torqued_s"])), ("Charge", count(w["charge_as"], "A·s")), ("Hot", seconds(w["hot_s"])),
                ("Travel", count(w["travel_rad"], "rad")), ("Peak", count(w["hottest_c"], "°C")),
            ] + (w["trips"].object ?? [:]).sorted { $0.key < $1.key }.map { (CareWords.spoken($0.key), count($0.value)) })
        }
        motors = (j["motors"].array ?? []).enumerated().map { i, m in
            let w = m["wear"]
            return Motor(id: m["id"].int ?? -i, joint: CareWords.spoken(m["joint"].string ?? "Motor \(i + 1)"), turns: (w["travel_rad"].double ?? 0) / 2 / .pi,
                         hottestC: w["hottest_c"].double ?? 0, cutouts: Int(near: (w["trips"].object ?? [:]).values.reduce(0) { $0 + ($1.double ?? 0) }),
                         facts: wear(m), retired: (m["retired"].array ?? []).map(wear))
        }
        diary = (j["events"].array ?? []).enumerated().map { i, e in
            Entry(id: i, date: Date(timeIntervalSince1970: e["at"].double ?? 0), kind: CareWords.spoken(e["kind"].string ?? ""), text: e["text"].string ?? "")
        }.reversed()
    }
}

/// `robot.policies`: the networks behind walking, standing and the rest.
public struct CarePolicies: Hashable, Sendable {
    public struct Slot: Hashable, Sendable, Identifiable {
        public var id: String
        /// The file, or "" when it is switched off.
        public var file, origin, error: String
        public var overridden: Bool
        public var isOn: Bool { !file.isEmpty }
        /// What it does for the duck. The slots belong to the firmware; an unknown one shows its own name.
        public var name: String {
            ["walk": "Walking", "stand": "Standing", "sitstand": "Sitting and standing up", "ground_pick": "Picking something up"][id] ?? CareWords.spoken(id)
        }
    }
    public var roller: Bool
    public var slots: [Slot]
    public init(_ j: JSON) {
        roller = j["mode"].string == "roller"
        slots = (j["slots"].array ?? []).compactMap { s in
            s["slot"].string.map {
                Slot(id: $0, file: s["path"].string?.split(separator: "/").last.map(String.init) ?? "", origin: s["origin"].string ?? "",
                     error: s["error"].string ?? "", overridden: s["overridden"].bool ?? false)
            }
        }
    }
}

/// `robot.skills`: one motion's own settings.
public struct CareSkill: Hashable, Sendable, Identifiable {
    public var id: String
    public var file, error: String
    public var overridden: Bool
    public var duration, gain, scale, unwindSeconds: Double?
    public var chain: Bool?
    public var command, unwind: [Double]
    public var seated: Bool
    public init?(_ s: JSON) {
        guard let name = s["name"].string else { return nil }
        id = name; file = s["path"].string?.split(separator: "/").last.map(String.init) ?? ""; error = s["error"].string ?? ""
        overridden = s["overridden"].bool ?? false; duration = s["duration"].double; gain = s["gain_ratio"].double; scale = s["action_scale"].double
        unwindSeconds = s["unwind_s"].double; chain = s["chain"].bool; seated = s["entry_pose"].string == "seated"
        command = s["command"].array?.compactMap(\.double) ?? []; unwind = s["unwind"].array?.compactMap(\.double) ?? []
    }
    public static func list(_ j: JSON) -> [CareSkill] { (j["skills"].array ?? []).compactMap(CareSkill.init) }
}

/// `policy.check` and `detector.check`: a published set and which version of it is on the robot.
public struct CareEdition: Hashable, Sendable {
    public var installed, newest: String?
    public var versions: [String]
    /// Why the robot could not ask for newer ones.
    public var unreachable: String
    public init(_ j: JSON) {
        installed = j["installed"].string; newest = j["available"].string
        versions = j["versions"].array?.compactMap(\.string) ?? []; unreachable = j["unreachable"].string ?? ""
    }
    /// What "Install" would mean without choosing.
    public var suggested: String? { newest ?? versions.first }
    public var isNewest: Bool { installed != nil && installed == newest }
}

/// `update.status`: one program on the robot.
public struct CareProgram: Hashable, Sendable, Identifiable {
    public var id: String
    public var installed, pinned: String?
    public var phase, reason: String
    public var healthy: Bool?
    public var checked: Date?
    public var name: String { id == "daemon" ? "Robot software" : CareWords.spoken(id) }
    public var isBusy: Bool { !phase.isEmpty && phase != "idle" }
    public static func list(_ j: JSON) -> [CareProgram] {
        (j.array ?? []).compactMap { p in
            p["component"].string.map {
                CareProgram(id: $0, installed: p["installed"].string, pinned: p["pinned"].string, phase: p["phase"].string ?? "idle", reason: p["reason"].string ?? "",
                            healthy: p["healthy"].bool, checked: p["last_checked"].double.map(Date.init(timeIntervalSince1970:)))
            }
        }
    }
}
/// `update.check`
public struct CareOffer: Hashable, Sendable {
    public enum State: Sendable { case newest, ready, unfit }
    public var state: State
    public var version, notes, reason: String
    public var needed: Bool
    public init(_ j: JSON) {
        switch j["state"].string { case "available": state = .ready; case "incompatible": state = .unfit; default: state = .newest }
        version = j["candidate"].string ?? ""; notes = j["changelog"].string ?? ""; reason = j["reason"].string ?? ""; needed = j["mandatory"].bool ?? false
    }
}
/// `update.listInstalled`: a version that is on the robot.
public struct CareRelease: Hashable, Sendable, Identifiable {
    public var id: String
    public var active, fallback: Bool
    public static func list(_ j: JSON) -> [CareRelease] {
        (j.array ?? []).compactMap { r in r["version"].string.map { CareRelease(id: $0, active: r["active"].bool ?? false, fallback: r["golden"].bool ?? false) } }
    }
}
/// `update.log`: an update that was tried.
public struct CareAttempt: Hashable, Sendable, Identifiable {
    public var id: Int
    public var date: Date
    public var from, to, result, reason: String
    public var worked: Bool
    public var run: Int?
    public static func list(_ j: JSON) -> [CareAttempt] {
        (j.array ?? []).enumerated().map { i, a in
            let kind = a["outcome"]["kind"].string ?? ""
            let words = ["success": "Worked", "rolled_back": "Went back", "aborted": "Did not start", "stuck": "Got stuck"]
            return CareAttempt(id: i, date: Date(timeIntervalSince1970: a["at"].double ?? 0), from: a["from"].string ?? "new", to: a["to"].string ?? "unknown",
                               result: words[kind] ?? CareWords.spoken(kind), reason: a["outcome"]["reason"].string ?? "", worked: kind == "success", run: a["run"].int)
        }
    }
    /// `update.show`: every step of one update, one a line.
    public static func transcript(_ j: JSON) -> [String] {
        (j["events"].array ?? []).map { e in
            let facts = (e.object ?? [:]).filter { $0.key != "at" && $0.key != "event" && !$0.value.isNull && $0.value.string != "" }.sorted { $0.key < $1.key }
            return ([e["event"].string ?? ""] + facts.map { "\($0.key): \($0.value.text)" }).joined(separator: "  ")
        }
    }
}
/// The live progress of an update, from `flock.watch(…, .updates)`.
public struct CareProgress: Hashable, Sendable {
    public var phase, detail: String
    public var percent: Double?
    public var date: Date?
    public init?(_ j: JSON) {
        guard j.object != nil else { return nil }
        phase = CareWords.spoken(j["phase"].string ?? "Working"); detail = j["detail"].string ?? ""
        percent = j["percent"].double; date = j["received"].double.map(Date.init(timeIntervalSince1970:))
    }
    /// The progress of one program in the duck's live state.
    public static func of(_ program: String, in updates: JSON?) -> CareProgress? { updates.flatMap { CareProgress($0["progress"][program]) } }
}

/// `os.status`: the operating system, in two copies.
public struct CareSystem: Hashable, Sendable {
    public struct Build: Hashable, Sendable, Identifiable {
        public var id, version, channel: String
        public var bytes: Double
    }
    public var installed: String?
    public var copy: String
    public var newest: Build?
    /// The copy that is not in use: its build, and whether it started last time.
    public var other: (build: String?, good: Bool)?
    public var others: [Build]
    public var phase, message, last: String
    public var progress: Double
    public var auto: Bool?
    public var ring: String?
    public var isBusy: Bool { !phase.isEmpty && phase != "idle" }
    /// A newer system than the one in use.
    public var ready: Build? { newest.flatMap { $0.id == installed ? nil : $0 } }
    public init(_ j: JSON) {
        func build(_ b: JSON) -> Build? { b["build"].string.map { Build(id: $0, version: b["version"].string ?? $0, channel: b["channel"].string ?? "", bytes: b["size"].double ?? 0) } }
        let installed = j["installed_build"].string
        self.installed = installed; copy = j["slot"].string ?? ""; newest = build(j["available"])
        other = j["other"].object == nil ? nil : (j["other"]["build"].string, j["other"]["good"].bool ?? true)
        others = (j["builds"].array ?? []).compactMap(build).filter { $0.id != installed }.reversed()
        phase = j["phase"].string ?? "idle"; message = j["message"].string ?? ""; last = j["last_result"].string ?? ""
        progress = j["progress"].double ?? 0; auto = j["auto_updates"].bool; ring = j["ring"].string
    }
    public static func == (a: Self, b: Self) -> Bool { a.key == b.key }
    public func hash(into h: inout Hasher) { h.combine(key) }
    private var key: [String] {
        ["\(String(describing: installed)) \(copy) \(phase) \(message) \(last) \(progress) \(String(describing: auto)) \(String(describing: ring))",
         "\(String(describing: newest))", "\(String(describing: other))"] + others.map(\.id)
    }
}

/// `system.services`: one program and whether it runs.
public struct CareUnit: Hashable, Sendable, Identifiable {
    public var id, state, version: String
    public var name: String { id.replacingOccurrences(of: ".service", with: "") }
    /// What the program does for the duck.
    public var role: String {
        ["robotd": "Movement", "mediad": "Camera and link", "configd": "Settings", "updaterd": "Updates", "btd": "Bluetooth", "padd": "Gamepad",
         "netpadd": "Network gamepad", "autod": "Wander", "tofd": "Depth sensor", "nfcd": "Tags and photos", "mapd": "Map"][name] ?? name
    }
    public var isBad: Bool { state == "failed" || state == "restarting" }
    public var isThere: Bool { state != "absent" }
    public static func list(_ j: JSON) -> [CareUnit] {
        (j.array ?? []).compactMap { u in u["unit"].string.map { CareUnit(id: $0, state: u["state"].string ?? "", version: u["identity"]["version"].string ?? "") } }
    }
}

/// `net.status`
public struct CareNet: Hashable, Sendable {
    public var ssid, joining, state, address, mac: String
    public var ip4: String?
    public var signal: Double?
    public init(_ j: JSON) {
        ssid = j["ssid"].string ?? ""; joining = j["joining"]["ssid"].string ?? ""; state = CareWords.spoken(j["state"].string ?? "Unknown")
        ip4 = j["ip4"].string; address = ip4 ?? j["ip6"].string ?? ""; mac = j["mac"].string ?? ""; signal = j["signal"].double
    }
}
/// `net.scan`: a Wi-Fi network in reach of the duck.
public struct CareNetwork: Hashable, Sendable, Identifiable {
    public var ssid: String
    public var signal: Double
    public var open, saved: Bool
    public var id: String { ssid + (open ? "·open" : "") }
    /// Strongest first, each name once.
    public static func list(_ j: JSON) -> [CareNetwork] {
        var seen = Set<String>()
        return (j["networks"].array ?? []).map {
            CareNetwork(ssid: $0["ssid"].string ?? "", signal: $0["signal"].double ?? 0, open: $0["security"].string == "open", saved: $0["saved"].bool ?? false)
        }.sorted { $0.signal > $1.signal }.filter { seen.insert($0.id).inserted }
    }
}

/// `account.status`: the Hugging Face account the robot itself is signed in to.
public struct CareAccount: Hashable, Sendable {
    public struct Login: Hashable, Sendable {
        public var code: String
        public var page: URL?
        public var place: String
        public init?(_ j: JSON) {
            guard let code = j["user_code"].string else { return nil }
            self.code = code
            let bare = j["verification_uri"].string ?? "", whole = j["verification_uri_complete"].string ?? bare
            page = [whole, bare].compactMap(URL.init(string:)).first { $0.scheme == "https" }
            place = bare.replacingOccurrences(of: "https://", with: "")
        }
    }
    public var name: String?
    public var expired: Bool
    public var login: Login?
    public var error: String
    public init(_ j: JSON) {
        name = j["account"]["username"].string; login = Login(j["login"]); error = j["last_error"].string ?? ""
        expired = (j["account"]["token_expires_in"].double ?? 0) < 0 && j["account"]["refreshable"].bool != true
    }
}

/// `pad.status`: a gamepad that talks to the robot itself.
public struct CarePad: Hashable, Sendable, Identifiable {
    public var id, name: String
    public var connected: Bool
    public var paired, trusted: Bool?
    public var battery: String
    public init?(_ p: JSON) {
        guard let mac = p["mac"].string else { return nil }
        id = mac; name = p["name"].string ?? "Gamepad"; connected = p["connected"].bool ?? false; paired = p["paired"].bool; trusted = p["trusted"].bool
        battery = p["battery"]["level"].string.map { "Battery \($0)" + (p["battery"]["charging"].bool == true ? ", charging" : "") } ?? ""
    }
    public var status: String {
        [connected ? "Connected" : "Away", paired == false ? "not paired" : "", trusted == false ? "not trusted" : "", battery].filter { !$0.isEmpty }.joined(separator: " · ")
    }
    public static func list(_ j: JSON) -> [CarePad] { (j.array ?? []).compactMap(CarePad.init) }
    /// "BTN_SOUTH" → "A"
    public static func button(_ key: String) -> String {
        ["BTN_SOUTH": "A", "BTN_EAST": "B", "BTN_NORTH": "X", "BTN_WEST": "Y", "BTN_TL": "LB", "BTN_TR": "RB", "BTN_SELECT": "Select", "BTN_START": "Start",
         "BTN_MODE": "Home"][key] ?? key.replacingOccurrences(of: "BTN_", with: "")
    }
}
/// `pad.bindings`: what a button of that gamepad does.
public struct CareBinding: Hashable, Sendable, Identifiable {
    public var id, skill, error: String
    public var overridden: Bool
    public static func list(_ j: JSON) -> [CareBinding] {
        (j["bindings"].array ?? []).compactMap { b in
            b["button"].string.map { CareBinding(id: $0, skill: b["skill"].string ?? "", error: b["error"].string ?? "", overridden: b["overridden"].bool ?? false) }
        }
    }
}

/// `photo.list`: a picture the duck took and keeps.
public struct CarePhoto: Hashable, Sendable, Identifiable {
    public var id: String
    public var bytes: Double
    public var date: Date
    /// Newest first.
    public static func list(_ j: JSON) -> [CarePhoto] {
        (j["photos"].array ?? []).compactMap { p in
            p["name"].string.map { CarePhoto(id: $0, bytes: p["bytes"].double ?? 0, date: Date(timeIntervalSince1970: p["taken_s"].double ?? 0)) }
        }.sorted { $0.date > $1.date }
    }
}

/// `nfc.read`
public struct CareTag: Hashable, Sendable {
    public var id, reason: String
    public var facts: [CareFact]
    /// `known`: what each text on a tag makes the duck do, from the dashboard.
    public init(_ j: JSON, known: [String: String]) {
        id = j["uid"].string ?? ""; reason = j["reason"].string ?? ""
        facts = (j["records"].array ?? []).map { r in
            let value = r["value"].string ?? ""
            return CareFact(CareWords.spoken(r["type"].string ?? "Text"), known[value] ?? value)
        }
    }
}
