import Foundation

/// The runs and recordings of the last days. They are acted out by the same ducks with the same rules, in a world of
/// their own whose clock does not wait, so they look like runs that really happened. Nobody asks for them at the start,
/// so they are made on the first look at the list.
extension DemoWorld {
    struct Past: Sendable { var runs: [DemoRun] = [], takes: [String: [DemoTakes.Take]] = [:] }

    func remember() async {
        guard !remembered, !rushed, !scenes.contains(.fresh) else { return }
        let task = past ?? Task { await DemoWorld(seed: seed &+ 7, scenes: [], rushed: true).actOut() }
        past = task
        let old = await task.value
        guard !remembered else { return }
        remembered = true; past = nil
        runs += old.runs
        for (id, all) in old.takes { takes.saved[id, default: []] += all }
    }

    private func actOut() async -> Past {
        open()
        let wall = Date().timeIntervalSince1970, everyone = ducks, peer = DemoPeer(id: "past", line: nil)
        peers[peer.id] = peer
        var all: [DemoRun] = []
        for spec in content.json["runs"].array ?? [] {
            guard let d = everyone.first(where: { $0.id == spec["duck"].string }) else { continue }
            ducks = [d]; runs = []
            (d.x, d.y, d.yaw) = (spec["at"][0].double ?? 0, spec["at"][1].double ?? 0, spec["at"][2].double ?? 0)
            d.battery = spec["battery"].double ?? d.battery
            let ts = wall - (spec["ago"].double ?? 0) * 60, source = spec["source"].string ?? "manual", take = spec["take"] == true
            if d.isReal { d.control.owner = peer }
            d.control.paused = false
            // A new duck needs a moment to find its feet.
            for _ in 0..<12 { _ = await nextBeat() }
            if take { takes.recording[d.id] = now; takes.began[d.id] = ts.rounded(.down); takes.samples[d.id] = [] }
            var turn: DemoTurn?
            if source != "manual", source != "guest" {
                turn = DemoTurn(source: source, model: spec["model"].string ?? preferences.model, prompt: spec["prompt"].string ?? "", group: random.key("group"))
                turn!.tool = "perform"; turn!.call = random.key("call")
                turn!.said = [spec["thought"].string].compactMap { $0 }; turn!.reasoned = [spec["reasoning"].string].compactMap { $0 }
            }
            if let stop = spec["stop"].double { stopAt = now + stop }
            for leg in spec["hand"].array ?? [] {
                let until = now + (leg[3].double ?? 0)
                while now < until {
                    var c = DemoCommand("drive")
                    c.x = leg[0].double ?? 0; c.y = leg[1].double ?? 0; c.turn = leg[2].double ?? 0; c.speed = 0.25; c.epoch = d.control.epoch; c.stamp = real
                    _ = try? perform(d, peer, c)
                    _ = await nextBeat()
                }
            }
            release(d, peer)
            var problem = ""
            if let steps = spec["steps"].array?.compactMap(\.string) {
                var c = DemoCommand("combo")
                c.steps = steps; c.epoch = d.control.epoch; c.stamp = real
                asking = turn
                do { _ = try perform(d, peer, c, actor: turn == nil ? "operator" : "agent") } catch { problem = (error as? DemoRefused)?.text ?? "" }
                asking = nil
                if let show = d.control.show { await run(show, d); problem = show.problem }
                if let turn { toolEnded(turn, problem.isEmpty, problem.isEmpty ? "Finished " + steps.joined(separator: ", ") : problem); answered(turn, spec["reply"].string ?? problem) }
            }
            for _ in 0..<60 where captures[d.id] != nil && !take { _ = await nextBeat() }
            stopAt = nil
            // A recording is only that: its run would tell the same twice.
            if take { endTake(d); endRun(d, "idle"); continue }
            all += runs.map { run in
                var run = run
                run.ts = ts; run.source = source
                run.outcome = spec["outcome"].string ?? "unrated"; run.note = spec["note"].string ?? ""
                return run
            }
        }
        return Past(runs: all.sorted { $0.ts > $1.ts }, takes: takes.saved)
    }
}

/// The plainest ZIP there is: files one after another, not packed smaller.
enum DemoZip {
    private static let table: [UInt32] = (0..<256).map { n in (0..<8).reduce(UInt32(n)) { c, _ in c & 1 == 1 ? 0xEDB8_8320 ^ (c >> 1) : c >> 1 } }
    static func sum(_ data: Data) -> UInt32 { ~data.reduce(~UInt32(0)) { table[Int(($0 ^ UInt32($1)) & 0xFF)] ^ ($0 >> 8) } }
    static func pack(_ files: [(name: String, data: Data)]) -> Data {
        var out = Data(), index = Data()
        func put(_ n: UInt32, _ bytes: Int, _ to: inout Data) { for k in 0..<bytes { to.append(UInt8(truncatingIfNeeded: n >> (8 * UInt32(k)))) } }
        for (name, data) in files {
            let at = UInt32(out.count), size = UInt32(data.count), label = Data(name.utf8)
            // Version, flags, method, time and date are the same for every file: 1 January 2026.
            func head(_ to: inout Data) {
                put(20, 2, &to); put(0x800, 2, &to); put(0, 2, &to); put(0, 2, &to); put(0x5C21, 2, &to)
                put(sum(data), 4, &to); put(size, 4, &to); put(size, 4, &to); put(UInt32(label.count), 2, &to); put(0, 2, &to)
            }
            put(0x0403_4B50, 4, &out); head(&out); out.append(label); out.append(data)
            put(0x0201_4B50, 4, &index); put(20, 2, &index); head(&index); put(0, 2, &index); put(0, 2, &index); put(0, 2, &index); put(0, 4, &index); put(at, 4, &index); index.append(label)
        }
        let start = UInt32(out.count)
        out.append(index)
        put(0x0605_4B50, 4, &out); put(0, 2, &out); put(0, 2, &out); put(UInt32(files.count), 2, &out); put(UInt32(files.count), 2, &out); put(UInt32(index.count), 4, &out); put(start, 4, &out); put(0, 2, &out)
        return out
    }
}
