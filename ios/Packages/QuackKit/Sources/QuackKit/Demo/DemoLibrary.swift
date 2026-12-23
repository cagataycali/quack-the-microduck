import Foundation

struct DemoLibrary {}

/// Finding, rehearsing and learning moves. All of them are invented.
extension DemoWorld {
    private func policy(_ m: JSON) -> JSON {
        let id = m["id"].string ?? "", author = id.split(separator: "/").first.map(String.init) ?? ""
        return ["id": .string(id), "sha": m["sha"], "name": m["name"], "label": m["label"], "about": m["about"], "author": .string(author), "url": .string("\(Dashboard.demo.url.absoluteString)/moves/\(m["name"].string ?? "")"), "likes": m["likes"],
                "slot": .string(m["slot"].string ?? ""), "mode": .string(m["mode"].string ?? "walk"), "official": .bool(m["official"].bool ?? false), "seconds": m["seconds"], "seated": .bool(m["seated"].bool ?? false),
                "command": [0, 0, 0], "problem": .string(m["problem"].string ?? ""), "video": ""]
    }
    private func verdict(_ m: JSON) -> String {
        guard m["ok"].bool != false else { return "It fell over in the rehearsal." }
        let far = m["travel"].double ?? 0, high = m["height"].double ?? 0
        let parts = (far >= 0.05 ? [String(format: "moved %.2f m", far)] : []) + (high >= 0.01 ? ["left the floor by \(Int((high * 100).rounded())) cm"] : [])
        return "It stayed up in the rehearsal\(parts.isEmpty ? "" : " and " + parts.joined(separator: " and "))."
    }
    func findMoves(_ text: String, slot: String = "", mode: String = "walk") -> [JSON] {
        let wanted = text.lowercased().split(separator: " ").map(String.init)
        return content.library.filter { m in
            guard (m["mode"].string ?? "walk") == mode, slot.isEmpty || m["slot"].string == slot else { return false }
            let all = "\(m["label"].string ?? "") \(m["name"].string ?? "") \(m["about"].string ?? "") \(m["id"].string ?? "")".lowercased()
            return wanted.allSatisfy { all.contains($0) }
        }.sorted { ($0["official"].bool == true ? 1 : 0, $0["likes"].double ?? 0) > ($1["official"].bool == true ? 1 : 0, $1["likes"].double ?? 0) }
    }
    private func lesson(_ body: JSON) async throws -> JSON {
        guard let m = content.library.first(where: { $0["id"] == body["id"] }) else { throw DemoRefused("That move is not in the library any more") }
        if let problem = m["problem"].string, !problem.isEmpty { throw DemoRefused("\(m["label"].string ?? "It") cannot run as a move. \(problem).") }
        try await Task.sleep(for: .seconds(1.6))
        return m
    }
    func learn(_ d: DemoDuck, _ m: JSON, anyway: Bool = false, actor: String = "operator") throws -> String {
        var move = content.move(m)
        if m["seconds"].double == nil { move.move.seconds = 4 }
        if d.playing != nil || d.control.show != nil && actor == "operator" { throw DemoRefused("Wait for the current action to finish") }
        if d.isReal {
            if !d.online { throw DemoRefused(blocked(d) ?? "Offline") }
            if !move.move.trusted, !anyway || actor != "operator" { throw DemoRefused("\(move.move.label) fell over in the rehearsal, so it is not on \(d.name)") }
        }
        d.moves.removeAll { $0.move.name == move.move.name }
        d.moves.insert(move, at: 0)
        note(actor, "learn", "Learned \(move.move.label) from \((m["id"].string ?? "").split(separator: "#").first ?? "")", d)
        return "\(d.name) learned \(move.move.name). \(verdict(m))"
    }

    func movesAnswer(_ r: DemoRequest) async throws -> JSON {
        switch (r.method, r.path.count) {
        case ("GET", 1):
            let found = findMoves(r.query["q"] ?? "", slot: r.query["slot"] ?? "", mode: r.query["mode"] ?? "walk"), skip = Int(r.query["skip"] ?? "") ?? 0
            return ["moves": .array(found.dropFirst(skip).prefix(24).map(policy)), "more": .bool(found.count > skip + 24)]
        case ("GET", 2) where r.path[1] == "gallery":
            return ["generated": "2026-12-01T10:00:00.000Z", "stale": false, "policies": .array(content.library.map { m in
                ["id": .string((m["id"].string ?? "").split(separator: "#").first.map(String.init) ?? ""), "description": m["about"], "event": "", "rollers": .bool(m["mode"].string == "roller"), "mods": false, "license": "demo", "likes": m["likes"], "downloads": .number((m["likes"].double ?? 0) * 11), "modified": "2026-12-01T10:00:00.000Z", "video": "", "poster": "", "authorVideo": false, "simulator": ""]
            })]
        case ("GET", 2) where r.path[1] == "previews": return [:]
        case ("POST", 2) where r.path[1] == "rehearse":
            let m = try await lesson(r.body)
            return ["name": m["name"], "seconds": .number(m["seconds"].double ?? r.body["seconds"].double ?? 4), "ok": .bool(m["ok"].bool ?? true), "travel": m["travel"], "height": m["height"], "text": .string(verdict(m))]
        case ("POST", 1):
            let wanted = r.body["ducks"].array?.compactMap(\.string) ?? []
            guard !wanted.isEmpty else { throw DemoRefused("Choose a duck first") }
            let m = try await lesson(r.body)
            var results: [Outcome] = [], names: [String: JSON] = [:]
            for id in wanted {
                let d = try need(id)
                do { results.append(Outcome(id: d.id, name: d.name, ok: true, text: try learn(d, m, anyway: r.body["anyway"].bool ?? false))); names[id] = m["name"] }
                catch let no as DemoRefused { results.append(Outcome(id: d.id, name: d.name, ok: false, text: no.text)) }
            }
            return ["results": Self.json(results), "names": .object(names), "message": .string(Self.summary(results))]
        case ("DELETE", 3):
            let d = try need(r.path[1]), name = r.path[2].removingPercentEncoding ?? r.path[2]
            guard let at = d.moves.firstIndex(where: { $0.move.name == name }) else { throw DemoRefused("\(d.name) does not know \(name)") }
            let label = d.moves[at].move.label
            if d.isReal, content.library.first(where: { $0["name"].string == name })?["official"].bool == true { throw DemoRefused("\(label) is part of the robot's own set") }
            d.moves.remove(at: at)
            note("operator", "learn", "Forgot \(label)", d)
            return ["message": .string("\(d.name) forgot \(name)")]
        default: throw DemoRefused("Not Found", status: 404)
        }
    }
}
