import Foundation

/// What the demo's real duck knows about itself, and the photos it keeps. The answers are data in demo.json; the calls
/// below change them, so a screen that checks what it did finds it done.
final class DemoFirmware {
    struct Photo { var name: String; var taken: Double; var data: Data?; var from: (x: Double, y: Double, yaw: Double)?; var loaded = Set<Bool>() }
    var answers: [String: JSON]
    var photos: [Photo]
    /// How far an update is, for `updates` in the live state.
    var progress: [String: JSON] = [:]
    var jobs: [String: Result<JSON, Error>?] = [:]

    init(_ content: JSON) {
        let wall = Date().timeIntervalSince1970
        /// "ago:60" in the data is a time one minute ago.
        func dated(_ j: JSON) -> JSON {
            switch j {
            case .string(let v) where v.hasPrefix("ago:"): return .number((wall - (Double(v.dropFirst(4)) ?? 0)).rounded())
            case .array(let v): return .array(v.map(dated))
            case .object(let v): return .object(v.mapValues(dated))
            default: return j
            }
        }
        answers = (content["firmware"].object ?? [:]).mapValues(dated)
        photos = (content["photos"].array ?? []).map { p in
            Photo(name: p["name"].string ?? "", taken: (wall - (p["ago"].double ?? 0)).rounded(), from: (p["from"][0].double ?? 0, p["from"][1].double ?? 0, p["from"][2].double ?? 0))
        }
    }
    func change(_ call: String, _ fields: [String: JSON]) { answers[call] = (answers[call] ?? [:]).with(fields) }
    /// Changes the rows of a list for which `test` holds.
    func edit(_ call: String, _ list: String, where test: (JSON) -> Bool, _ fields: [String: JSON]) {
        change(call, [list: .array((answers[call]?[list].array ?? []).map { test($0) ? $0.with(fields) : $0 })])
    }
    func took(_ data: Data, _ name: String) { photos.insert(Photo(name: name, taken: Date().timeIntervalSince1970.rounded(), data: data), at: 0) }
}

extension DemoWorld {
    func care(_ d: DemoDuck) -> DemoFirmware {
        if let known = firmware[d.id] { return known }
        let new = DemoFirmware(d.isReal ? content.json : [:])
        if d.isReal { new.change("system.info", ["name": .string(d.name), "looks": ["colour": .string(d.color.rawValue), "pattern": "none"]]) }
        firmware[d.id] = new
        return new
    }
    static let away = "Wi-Fi management unavailable. The duck does not answer."
    static let tags: JSON = ["microduck_gamepad_pairing": "Pair a gamepad", "walk_mode": "Walk", "roller_skating_mode": "Roller skates", "laser_mode": "Laser chase", "soccer_mode": "Ball game", "autonomous_mode": "Wander", "take_photo": "Take a photo"]

    func firmwareAnswer(_ r: DemoRequest) async throws -> DemoAnswer {
        func part(_ at: Int) -> String { r.path.indices.contains(at) ? r.path[at] : "" }
        let d = try need(part(1)), f = care(d), peer = peers[r.body["peer"].string ?? ""]
        switch (r.method, part(2), r.path.count) {
        case ("GET", _, 2):
            let near = d.isReal && d.online
            return DemoAnswer(["sim": .bool(!d.isReal), "radio": .bool(near), "link": near ? "wifi" : "", "why": .string(d.isReal && !d.online ? Self.away : ""), "tags": Self.tags, "receiver": "", "host": .string(d.host), "locked": false])
        case ("POST", _, 2):
            let name = r.body["call"].string ?? "", params = r.body["params"]
            return DemoAnswer(try await run(f) { try await self.call(d, name, params, peer) })
        case ("POST", "get-up", 3): return DemoAnswer(try await run(f) { ["accepted": true, "reason": .string(try self.getUp(d, peer))] })
        case ("POST", "report", 3): return DemoAnswer(try await run(f) { try await self.report(d) })
        case ("POST", "slot", 3): return DemoAnswer(try await run(f) { try await self.use(d, r.body) })
        case ("GET", "jobs", 4): return DemoAnswer(try await wait(f, part(3)))
        case ("GET", "photos", 4):
            let small = ["1", "true"].contains(r.query["preview"] ?? "")
            guard let photo = f.photos.first(where: { $0.name == part(3) }), photo.loaded.contains(small), let data = await image(of: photo, small: small, d) else { throw DemoRefused("Load the photo first", status: 404) }
            return DemoAnswer(data, type: "image/jpeg")
        default: throw DemoRefused("Not Found", status: 404)
        }
    }
    private func image(of photo: DemoFirmware.Photo, small: Bool, _ d: DemoDuck) async -> Data? {
        if let data = photo.data { return data }
        guard let from = photo.from else { return nil }
        return await Self.draw(DemoShot(eye: DemoEye(x: from.x, y: from.y, yaw: from.yaw, down: -0.08), room: d.room), small ? 320 : 960)
    }

    // MARK: Jobs

    /// Answers with the result, or after a while with a job to ask about again, as the dashboard does.
    private func run(_ f: DemoFirmware, _ work: @escaping () async throws -> JSON) async throws -> JSON {
        let key = random.key("job")
        f.jobs[key] = .some(nil)
        Task { do { f.jobs[key] = .success(try await work()) } catch { f.jobs[key] = .failure(error) } }
        return try await wait(f, key)
    }
    private func wait(_ f: DemoFirmware, _ key: String) async throws -> JSON {
        for _ in 0..<150 {
            guard let job = f.jobs[key] else { throw DemoRefused("That job is gone", status: 404) }
            if let done = job { f.jobs[key] = nil; return ["result": try done.get()] }
            try await Task.sleep(for: .milliseconds(30))
        }
        return ["job": .string(key)]
    }

    // MARK: Calls

    private func mayMove(_ d: DemoDuck, _ peer: DemoPeer?) throws {
        guard d.isReal else { throw DemoRefused("Only a real duck has this") }
        if !d.online || !d.allowMotion { throw DemoRefused(blocked(d) ?? "") }
        if let other = d.control.stranger { throw DemoRefused("\(other.name) has control of this duck") }
        if let owner = d.control.owner, owner !== peer { throw DemoRefused("Another tab has control of this duck") }
        if d.control.driver != nil || d.control.show != nil { throw DemoRefused("Stop the duck first") }
    }
    func getUp(_ d: DemoDuck, _ peer: DemoPeer?) throws -> String {
        guard d.isReal else { return "\(d.name) is already up" }
        try mayMove(d, peer)
        guard d.fallen || d.limp || !d.started else { return "\(d.name) is already up" }
        let fallen = d.fallen
        rise(d)
        note("operator", "care", "\(d.name) is \(fallen ? "getting up" : "starting")", d)
        return "\(d.name) is \(fallen ? "getting up" : "starting")"
    }
    private func rise(_ d: DemoDuck) { d.fallen = false; d.limp = false; d.started = true; d.sitting = false; d.falls = false }
    /// It goes away, and comes back by itself: nobody can press a power button in a demo.
    private func leaveNetwork(_ d: DemoDuck, for seconds: Double) {
        disarm(d, "Connection lost"); d.finish(); d.pace = DemoTwist(); d.online = false; d.sees = []
        Task { try? await Task.sleep(for: .seconds(seconds)); d.online = true; self.rise(d) }
    }

    /// What the log says when a call worked.
    private static let said = ["robot.enable": "Changed policy control", "robot.init": "Stand at home", "robot.rest": "Rest", "robot.relax": "Go limp", "robot.rebootMotors": "Restarted motors", "robot.shutdown": "Shut down", "system.reboot": "Restarted the computer",
                               "robot.setSkill": "Changed a skill", "robot.removeSkill": "Removed a skill override", "system.setName": "Renamed the robot", "system.setLooks": "Changed its looks", "telemetry.set": "Changed usage data", "account.login": "Started a Hugging Face sign-in",
                               "account.logout": "Signed out of Hugging Face", "pad.bind": "Changed a gamepad button", "pad.forget": "Forgot a gamepad", "robot.loadPolicy": "Changed policy slots", "robot.reloadPolicies": "Reloaded its policies", "policy.install": "Installed the official policies",
                               "detector.install": "Installed a detector", "os.apply": "Started a system update", "os.switch": "Started the other system", "os.set": "Changed system updates", "map.wipe": "Forgot the map", "net.connect": "Joined a Wi-Fi network", "net.forget": "Forgot a Wi-Fi network",
                               "pad.pair": "Paired a gamepad", "robot.setMode": "Changed between feet and skates", "robot.vetbookNote": "Wrote a note into the lifetime record", "vetbook.share": "Published the lifetime record", "nfc.write": "Wrote a tag", "nfc.hold": "Held back tags", "photo.delete": "Deleted a photo"]
    private static let updates: Set<String> = ["update.apply", "update.select", "update.rollback"]
    private static let moving: Set<String> = ["robot.enable", "robot.init", "robot.rest", "robot.relax", "robot.rebootMotors", "robot.shutdown", "system.reboot"]

    private func call(_ d: DemoDuck, _ name: String, _ params: JSON, _ peer: DemoPeer?) async throws -> JSON {
        let f = care(d)
        guard Self.said[name] != nil || Self.updates.contains(name) || ["photo.list", "photo.get", "os.check"].contains(name) || content.json["firmware"][name].isNull == false else { throw DemoRefused("Unknown call", status: 404) }
        if Self.moving.contains(name) { try mayMove(d, peer) }
        else if !d.isReal && !["robot.vetbook", "robot.health", "map.wipe"].contains(name) { throw DemoRefused("Only a real duck has this") }
        if !d.online { throw DemoRefused(Self.away) }
        let result: JSON
        do { result = Self.moving.contains(name) ? try await move(d, name, params) : try await change(d, f, name, params) }
        catch let no as DemoRefused { if let said = Self.said[name] { note("operator", "warning", "\(said) did not work. \(no.text)", d) }; throw no }
        if Self.updates.contains(name) { note("operator", "care", "\(name) · \(result["outcome"].text)", d) } else if let said = Self.said[name] { note("operator", "care", said, d) }
        return result
    }
    private func move(_ d: DemoDuck, _ name: String, _ params: JSON) async throws -> JSON {
        d.finish(); d.games = [:]
        switch name {
        case "robot.enable": if params["on"].bool ?? true { rise(d) } else { d.started = false }
        case "robot.init": rise(d)
        case "robot.rest": d.sitting = true; try await Task.sleep(for: .seconds(1.6)); d.started = false
        case "robot.relax": d.limp = true; disarm(d, "The motors are off")
        case "robot.rebootMotors": try await Task.sleep(for: .seconds(1.2))
        case "robot.shutdown": d.sitting = true; try await Task.sleep(for: .seconds(1.6)); leaveNetwork(d, for: 25)
        default: leaveNetwork(d, for: 12)
        }
        return ["accepted": true]
    }
    private func change(_ d: DemoDuck, _ f: DemoFirmware, _ name: String, _ params: JSON) async throws -> JSON {
        let wall = Date().timeIntervalSince1970.rounded()
        func text(_ key: String) -> String { params[key].string ?? "" }
        func mac(_ row: JSON) -> Bool { row["mac"].string?.lowercased() == text("mac").lowercased() }
        switch name {
        case "robot.health":
            let live = liveJSON(d, nil, detailed: false)["health"]
            return d.isReal ? (f.answers[name] ?? [:]).with(live.object ?? [:]) : live
        case "robot.vetbook":
            if d.isReal { return f.answers[name] ?? [:] }
            let up = max(1, now - began)
            return ["schema": 1, "opened": .number((wall - up).rounded()), "life": ["powered_s": .number(up), "walking_s": .number(up * 0.3), "standing_s": .number(up * 0.7), "sitting_s": 0, "theremin_s": 0, "distance_m": .number(up * 0.03), "turned_rad": .number(up * 0.05), "boots": 1, "sit_downs": 0, "stand_ups": 0, "skills": [:], "tallies": ["sounds": 0]], "motors": [], "events": []]
        case "robot.vetbookNote":
            f.change("robot.vetbook", ["events": .array((f.answers["robot.vetbook"]?["events"].array ?? []) + [["at": .number(wall), "kind": "note", "text": .string(text("text"))]])])
        case "vetbook.share":
            try await Task.sleep(for: .seconds(1.5))
            return ["url": "https://demo.quack.invalid/lifetime", "image": "", "dataset": "demo-pond/lifetime", "card": "walker", "listed": .bool(params["listed"].bool ?? false), "pending": false]
        case "map.wipe": let n = d.map.stops.count; d.map.wipe(); d.places = []; d.sightings = []; return ["keyframes": .number(Double(n))]
        case "map.status": return (f.answers[name] ?? [:]).with(["state": ["collecting": .bool(d.collecting), "keyframes": .number(Double(d.map.stops.count))]])

        case "system.info": return (f.answers[name] ?? [:]).with(["uptime_seconds": .number((18_400 + now - began).rounded())])
        case "system.setName": f.change("system.info", ["name": params["name"]]); return ["name": params["name"]]
        case "system.setLooks": f.change("system.info", ["looks": params]); return params
        case "system.logs": return (f.answers[name] ?? [:]).with(["unit": params["unit"]]).with(text("unit") == "robotd.service" ? [:] : ["lines": [.string("\(text("unit").replacingOccurrences(of: ".service", with: "")) 1.4.0 started"), "ready"]])

        case "net.scan": try await Task.sleep(for: .seconds(1.4))
        case "net.connect":
            try await Task.sleep(for: .seconds(2))
            guard let network = f.answers["net.scan"]?["networks"].array?.first(where: { $0["ssid"] == params["ssid"] }) else { throw DemoRefused("Nothing was found.") }
            // Eight letters is the shortest password such a network can have.
            guard network["security"] == "open" || network["saved"] == true && params["psk"].isNull || text("psk").count >= 8 else { throw DemoRefused("The password is wrong.") }
            f.edit("net.scan", "networks", where: { $0["ssid"] == params["ssid"] }, ["saved": true])
            f.change("net.status", ["ssid": params["ssid"], "signal": network["signal"]])
            return ["outcome": "connected"]
        case "net.forget": f.edit("net.scan", "networks", where: { $0["ssid"] == params["ssid"] }, ["saved": false]); return ["removed": true]
        case "telemetry.set": f.answers["telemetry.status"] = ["enabled": params["enabled"], "active": params["enabled"]]; return f.answers["telemetry.status"]!
        case "account.login":
            let login: JSON = ["user_code": "DUCK-2026", "verification_uri": "https://demo.quack.invalid/device", "verification_uri_complete": "https://demo.quack.invalid/device?user_code=DUCK-2026", "expires_in": 900, "interval": 5]
            f.change("account.status", ["login": login]); return login
        case "account.logout": let was = f.answers["account.status"]?["account"]["username"] ?? .null; f.answers["account.status"] = ["account": .null, "login": .null, "last_error": .null]; return ["was": was]

        case "pad.bind": f.edit("pad.bindings", "bindings", where: { $0["button"] == params["button"] }, ["skill": params["skill"].isNull ? "" : params["skill"], "overridden": .bool(!params["skill"].isNull)])
        case "pad.forget": f.change("pad.status", ["pads": .array((f.answers["pad.status"]?["pads"].array ?? []).filter { !mac($0) })]); return ["removed": true]
        case "pad.pair":
            try await Task.sleep(for: .seconds(3))
            let pad: JSON = ["mac": "02:00:5e:00:53:10", "name": "Xbox Wireless Controller", "paired": true, "trusted": true, "connected": true, "battery": ["level": "medium", "charging": false]]
            f.change("pad.status", ["pads": [pad]]); return ["outcome": "paired", "pad": pad]

        case "robot.policies": return (f.answers[name] ?? [:]).with(["enabled": .bool(d.started), "homed": .bool(d.started), "sitting": .bool(d.sitting)])
        case "robot.loadPolicy":
            try await Task.sleep(for: .seconds(1.5))
            let all = params["reset_all"] == true, off = params["disable"] == true
            f.edit("robot.policies", "slots", where: { all || $0["slot"] == params["slot"] }, ["overridden": .bool(off), "origin": off ? .null : "official"])
            f.change("robot.policies", ["slots": .array((f.answers["robot.policies"]?["slots"].array ?? []).map { s in all || s["slot"] == params["slot"] ? s.with(["path": off ? .null : .string("/data/policies/\(s["slot"].string ?? "").onnx")]) : s })])
        case "robot.reloadPolicies": try await Task.sleep(for: .seconds(1.5))
        case "robot.setMode": try await Task.sleep(for: .seconds(2)); f.change("robot.policies", ["mode": params["mode"]]); f.answers["robot.mode"] = ["mode": params["mode"]]
        case "robot.setSkill":
            try await Task.sleep(for: .seconds(1.2))
            f.edit("robot.skills", "skills", where: { $0["name"] == params["name"] }, (params.object ?? [:]).merging(["overridden": true]) { $1 })
            if let at = d.moves.firstIndex(where: { $0.move.name == text("name") }) { d.moves[at].move.trusted = false }
        case "robot.removeSkill":
            guard f.answers["robot.skills"]?["skills"].array?.contains(where: { $0["name"] == params["name"] && $0["overridden"] == true }) == true else { throw DemoRefused("Choose an existing skill or override") }
            try await Task.sleep(for: .seconds(1.2))
            f.edit("robot.skills", "skills", where: { $0["name"] == params["name"] }, ["overridden": false, "gain_ratio": 1, "action_scale": 1])
        case "policy.search":
            try await Task.sleep(for: .seconds(0.8))
            return ["models": .array(findMoves(text("query")).map { ["id": .string(($0["id"].string ?? "").split(separator: "#").first.map(String.init) ?? ""), "description": $0["about"], "origin": "community", "likes": $0["likes"], "downloads": .number(($0["likes"].double ?? 0) * 11)] })]
        case "policy.check", "detector.check", "update.check", "os.check":
            try await Task.sleep(for: .seconds(1))
            return f.answers[name == "os.check" ? "os.status" : name] ?? [:]
        case "policy.install", "detector.install":
            try await Task.sleep(for: .seconds(4))
            let check = name.replacingOccurrences(of: "install", with: "check"), old = f.answers[check]?["installed"] ?? .null, new = params["version"].isNull ? f.answers[check]?["available"] ?? .null : params["version"]
            f.change(check, ["installed": new]); return ["installed": new, "previous": old, "reloaded": true]

        case "os.set": f.change("os.status", params.object ?? [:]); return f.answers["os.status"] ?? [:]
        case "os.apply", "os.switch": leaveNetwork(d, for: 15); return ["started": true]
        case "update.apply", "update.select", "update.rollback": return try await update(d, f, name, params)

        case "media.stream": if params["action"] == "start" || params["action"] == "stop" { throw DemoRefused("No trusted frame receiver configured") }
        case "nfc.write": try await Task.sleep(for: .seconds(2)); return ["written": true, "uid": "04:a1:22:7c"]
        case "nfc.read": try await Task.sleep(for: .seconds(2))
        case "photo.list": return ["photos": .array(f.photos.map { ["name": .string($0.name), "bytes": .number(Double($0.data?.count ?? 118_000)), "taken_s": .number($0.taken)] })]
        case "photo.get":
            guard let at = f.photos.firstIndex(where: { $0.name == text("name") }) else { throw DemoRefused("The robot did not send that photo") }
            let small = params["preview"].bool ?? false
            try await Task.sleep(for: .seconds(small ? 0.3 : 1.2))
            if f.photos.indices.contains(at) { f.photos[at].loaded.insert(small) }
            return ["name": params["name"], "preview": .bool(small)]
        case "photo.delete": f.photos.removeAll { $0.name == text("name") }; return ["deleted": true]
        default: break
        }
        return f.answers[name] ?? ["accepted": true]
    }

    private func update(_ d: DemoDuck, _ f: DemoFirmware, _ name: String, _ params: JSON) async throws -> JSON {
        let part = params["component"].string ?? "daemon", list = f.answers["update.listInstalled"]?.array ?? [], old = list.first { $0["active"] == true }?["version"].string ?? ""
        let new = name == "update.rollback" ? list.first { $0["active"] != true }?["version"].string ?? old : params["version"].string ?? f.answers["update.check"]?["candidate"].string ?? old
        if params["dry_run"] == true { try await Task.sleep(for: .seconds(1.5)); return ["outcome": "dry_run_passed", "candidate": .string(new)] }
        guard new != old else { return ["outcome": "already_current", "version": .string(old), "stale": []] }
        defer { f.progress[part] = nil }
        for (phase, from, to) in name == "update.apply" ? [("downloading", 0, 60), ("checking", 60, 70), ("installing", 70, 90), ("restarting", 90, 100)] : [("installing", 0, 70), ("restarting", 70, 100)] {
            for percent in stride(from: from, to: to, by: 5) {
                f.progress[part] = ["phase": .string(phase), "percent": .number(Double(percent)), "detail": .string("\(old) → \(new)"), "received": .number(Date().timeIntervalSince1970)]
                try await Task.sleep(for: .milliseconds(350))
            }
        }
        let wall = JSON.number(Date().timeIntervalSince1970.rounded()), run = Double(8 + (f.answers["update.log"]?.array?.count ?? 0))
        f.answers["update.listInstalled"] = .array((list.contains { $0["version"].string == new } ? [] : [["version": .string(new), "active": true, "golden": false, "source_revision": .null]]) + list.map { $0.with(["active": .bool($0["version"].string == new)]) })
        f.answers["update.status"] = .array((f.answers["update.status"]?.array ?? []).map { $0["component"].string == part ? $0.with(["installed": .string(new), "last_checked": wall]) : $0 })
        f.answers["update.log"] = .array([["at": wall, "component": .string(part), "from": .string(old), "to": .string(new), "outcome": ["kind": "success"], "run": .number(run)]] + (f.answers["update.log"]?.array ?? []))
        f.change("update.check", ["installed": .string(new), "state": .string(new == f.answers["update.check"]?["candidate"].string ? "up_to_date" : "available")])
        return ["outcome": "applied", "from": .string(old), "to": .string(new)]
    }
    private func use(_ d: DemoDuck, _ body: JSON) async throws -> JSON {
        guard d.isReal else { throw DemoRefused("Only a real duck has this") }
        guard let policy = content.library.first(where: { $0["id"] == body["id"] }), policy["slot"] == body["slot"] else { throw DemoRefused("Choose a compatible policy for this slot and driving mode") }
        try await Task.sleep(for: .seconds(2))
        let slot = body["slot"].string ?? "", name = policy["name"].string ?? ""
        care(d).edit("robot.policies", "slots", where: { $0["slot"].string == slot }, ["path": .string("/data/policies/library/\(name).onnx"), "origin": "community", "overridden": true])
        note("operator", "care", "Uses \((policy["id"].string ?? "").split(separator: "#").first ?? "") for \(slot)", d)
        return ["text": .string("\(d.name) now uses \(name) for \(slot)")]
    }
    /// A report for the makers of the robot, without anything private in it.
    private func report(_ d: DemoDuck) async throws -> JSON {
        guard d.isReal else { throw DemoRefused("Choose a real duck") }
        guard d.online else { throw DemoRefused(Self.away) }
        try await Task.sleep(for: .seconds(2))
        let f = care(d), parts = ["greeting": "hello", "health": "robot.health", "services": "system.services", "os_status": "os.status", "policies": "robot.policies", "mode": "robot.mode"]
        return ["kind": "microduck-report", "version": 1, "source": "quack-demo", "created_at": .string(ISO8601DateFormatter().string(from: Date())), "robot": .object(parts.mapValues { f.answers[$0] ?? .null }),
                "logs": ["robotd.service": f.answers["system.logs"]?["lines"] ?? []], "logs_previous_boot": [:], "errors": [:]]
    }
}
