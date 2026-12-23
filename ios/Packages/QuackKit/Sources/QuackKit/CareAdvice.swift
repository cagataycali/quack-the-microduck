import Foundation

/// The pages of Care.
public enum CareTopic: String, CaseIterable, Identifiable, Codable, Sendable {
    case health, power, lifetime, diagnostics
    case policies, gamepad, photos, tags, recognition
    case looks, wifi, account
    case updates, system, services, report
    public var id: String { rawValue }
    /// A simulated duck has a body and a life, but no board, radio or programs.
    public var needsRobot: Bool { self != .health && self != .lifetime }
}

/// One thing about a duck that a person should know, and what to do about it. The first is the one thing to do now.
public struct CareAdvice: Hashable, Sendable, Identifiable {
    public enum Level: Int, Sendable { case urgent, soon, idea }
    public enum Deed: Hashable, Sendable { case open(CareTopic), getUp, reconnect, nothing }
    public var id: String
    public var level: Level
    public var title, detail, button: String
    public var deed: Deed

    /// What was read from the robot. Leave out what is not known yet: nothing is guessed.
    public struct Reading: Sendable {
        public var links: API.Links?
        public var health: CareHealth?
        public var programs: [CareProgram] = []
        public var system: CareSystem?
        public var units: [CareUnit] = []
        public var policies: CarePolicies?
        public init() {}
    }

    public static func list(_ duck: Duck, _ r: Reading = Reading()) -> [CareAdvice] {
        var out: [CareAdvice] = []
        func add(_ id: String, _ level: Level, _ title: String, _ detail: String, _ button: String, _ deed: Deed) {
            out.append(CareAdvice(id: id, level: level, title: title, detail: detail, button: button, deed: deed))
        }
        let name = duck.name, live = duck.live
        guard live.online else {
            add("offline", .urgent, "\(name) is offline", CareWords.offline(live.error), "Check again", .reconnect)
            // The management link has its own way in, so its state still helps.
            if duck.isReal, let links = r.links, links.radio {
                add("radio", .idea, "Its settings still answer", "The dashboard reaches \(name) over \(links.link == "bluetooth" ? "Bluetooth" : "Wi-Fi") management.", "Look at its Wi-Fi", .open(.wifi))
            }
            return out
        }
        let health = r.health
        let performing = live.control.effect != nil || live.control.combo != nil
        if duck.fallen, !performing { add("fallen", .urgent, "\(name) has fallen", "It can stand up by itself when there is room around it.", "Help it up", .getUp) }
        if let percent = health?.percent ?? live.health.battery?.percent, percent < 30 {
            let text = "\(Int(near: percent))% left" + ((health?.volts ?? live.health.battery?.volts).map { String(format: " at %.1f V", $0) } ?? "") + "."
            percent < 15 ? add("battery", .urgent, "Charge it now", text + " Let it rest first.", "See its health", .open(.health))
                : add("battery", .soon, "Charge it soon", text, "See its health", .open(.health))
        }
        if health?.degraded == true { add("health", .soon, "Something works less well", health!.reason.isEmpty ? "A part of its hardware is missing or failing." : health!.reason, "See its health", .open(.health)) }
        else if (health?.healthy ?? live.health.healthy) == false {
            let why = health?.reason ?? live.health.reason ?? ""
            add("health", .urgent, "\(name) is not well", why.isEmpty ? "It says something is wrong." : why, "See its health", .open(.health))
        }
        if let missing = health?.missing, !missing.isEmpty {
            add("bus", .urgent, missing.count == 1 ? "A motor does not answer" : "\(missing.count) motors do not answer", health!.busText! + ". Restarting the motors often brings them back.", "Open Power", .open(.power))
        }
        if live.safety?.limp == true, !duck.fallen { add("limp", .soon, "\(name) is limp", "Its joints have no power. Start it when it stands on the floor.", "Open Power", .open(.power)) }
        else if duck.isReal, live.readiness.homed == false || live.readiness.enabled == false {
            add("asleep", .soon, "\(name) has not started", "Its joints are not ready to walk yet.", "Open Power", .open(.power))
        }
        guard duck.isReal else { return out }

        for program in r.programs where program.healthy == false {
            add("program-" + program.id, .urgent, "\(program.name) has a problem", program.reason.isEmpty ? "It is not healthy." : program.reason, "Open updates", .open(.updates))
        }
        let bad = r.units.filter(\.isBad)
        if !bad.isEmpty {
            add("services", .soon, bad.count == 1 ? "\(bad[0].role) is not running" : "\(bad.count) programs are not running",
                bad.count == 1 ? "The program \(bad[0].name) \(bad[0].state == "failed" ? "stopped with an error" : "keeps restarting"). Its log says why." : bad.map(\.role).joined(separator: ", ") + ".", "See the log", .open(.services))
        }
        for slot in r.policies?.slots ?? [] where !slot.error.isEmpty {
            add("slot-" + slot.id, .soon, "\(slot.name) could not be loaded", slot.error, "Open policies", .open(.policies))
        }
        if let level = health?.slowed, level > 0 { add("slow", .soon, "The board is hot", "It slowed itself down to cool off. A short rest helps.", "See its health", .open(.health)) }
        if let links = r.links, !links.radio {
            add("radio", .soon, "Some settings cannot be changed", links.why.isEmpty ? "The management link does not answer." : links.why, "Check again", .reconnect)
        }
        if let build = r.system?.ready, r.system?.isBusy != true {
            add("system", .idea, "A system update is ready", "Version \(build.version)" + (build.bytes > 0 ? ", \(CareWords.size(build.bytes))" : "") + ". \(name) restarts for it.", "See the update", .open(.system))
        }
        if !duck.allowMotion { add("motion", .idea, "Movement is off", "\(name) may not move until you allow it in its settings on the Flock tab.", "", .nothing) }
        return out.enumerated().sorted { ($0.element.level.rawValue, $0.offset) < ($1.element.level.rawValue, $1.offset) }.map(\.element)
    }
}
