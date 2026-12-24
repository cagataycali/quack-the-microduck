import Foundation

/// The dashboard's HTTP side.
extension DemoWorld {
    func answer(_ request: DemoRequest) async -> DemoAnswer {
        open()
        do { return try await route(request) }
        catch let refused as DemoRefused { return DemoAnswer(["detail": .string(refused.text)], status: refused.status) }
        catch { return DemoAnswer(["detail": "The demo stopped answering"], status: 500) }
    }
    private func route(_ r: DemoRequest) async throws -> DemoAnswer {
        let path = r.path, body = r.body
        func part(_ at: Int) -> String { path.indices.contains(at) ? path[at] : "" }
        switch (r.method, part(0), path.count) {
        case ("GET", "health", 1): return DemoAnswer(["ok": true])
        case ("GET", "state", 1): let d = try need(r.query["duck"] ?? ""); return DemoAnswer(aboutJSON(d).with(liveJSON(d, nil, detailed: true).object ?? [:]))
        case ("POST", "control", 2) where part(1) == "stop":
            let wanted = body["ducks"].array?.compactMap(\.string) ?? []
            for id in wanted { _ = try need(id) }
            let results = ducks.filter { wanted.isEmpty || wanted.contains($0.id) }.map { d in
                Outcome(id: d.id, name: d.name, ok: d.online, text: d.online ? stop(d, "operator", source: body["source"].string ?? "", release: body["release"].bool ?? false) : "Stop unconfirmed. \(blocked(d) ?? "")")
            }
            report()
            let good = results.allSatisfy(\.ok), text = JSON.string(Self.summary(results))
            return DemoAnswer(["ok": .bool(good), "message": text, "detail": text, "results": Self.json(results)], status: good ? 200 : 409)
        case ("GET", "camera", 2) where part(1) == "snapshot":
            let d = try need(r.query["duck"] ?? "")
            guard d.isReal, d.online else { throw DemoRefused("No fresh camera frame", status: 503) }
            return DemoAnswer(await Self.draw(shot(d), 640), type: "image/jpeg")
        case ("PUT", "look", 2): return DemoAnswer(try lookAnswer(r))
        case ("GET", "config", 1): return DemoAnswer(configJSON())
        case ("PUT", "config", 1): return DemoAnswer(try change(body))
        case ("GET", "log", 1): return DemoAnswer(["rows": .array(store.recent(after: Int(r.query["after"] ?? "") ?? 0).map(DemoStore.line))])
        case ("DELETE", "chips", 1): return DemoAnswer(try clearChips(r.query["duck"] ?? ""))
        case ("GET", "chat", 2) where part(1) == "history":
            return DemoAnswer(["rows": .array(store.conversation(before: Int(r.query["before"] ?? "") ?? 0, after: Int(r.query["after"] ?? "") ?? 0).map(DemoStore.json))])
        case ("GET", "chat", 3) where part(1) == "images":
            guard let data = await picture(part(2)) else { throw DemoRefused("Frame expired", status: 404) }
            return DemoAnswer(data, type: "image/jpeg")
        case (_, "agents", _), (_, "notes", _): return DemoAnswer(try await agentsAnswer(r))
        case (_, "ducks", _): return DemoAnswer(try ducksAnswer(r))
        case (_, "guests", _): return DemoAnswer(try guestsAnswer(r))
        case (_, "moves", _): return DemoAnswer(try await movesAnswer(r))
        case (_, "models", _): return DemoAnswer(try modelsAnswer(r))
        case (_, "runs", _): return try await runsAnswer(r)
        case (_, "recordings", _): return try await takesAnswer(r)
        case (_, "firmware", _): return try await firmwareAnswer(r)
        case ("GET", "sounds", 3), ("GET", "emotions", 3): return DemoAnswer(DemoSound.wav(part(1), variant: Int(part(2)) ?? 0), type: "audio/wav")
        default: throw DemoRefused("Not Found", status: 404)
        }
    }

    // MARK: Settings

    static let models = ["anthropic": ["claude-opus-5-6", "claude-sonnet-5-6", "claude-haiku-5-5"], "openai": ["gpt-6.3-astra", "gpt-6.3-mini"], "gemini": ["gemini-3.8-pro", "gemini-3.8-flash"], "bedrock": ["anthropic.claude-sonnet-5-6"], "ollama": ["qwen4:8b"]]
    func generationJSON(_ provider: String, mine: Bool) -> JSON {
        ["levels": provider == "ollama" || provider == "compatible" ? [] : ["low", "medium", "high"], "output": 8192, "can_set_verbosity": .bool(provider == "openai"), "fast_supported": .bool(provider == "openai"),
         "tier": .string(mine ? preferences.tier : "auto"), "effort": .string(mine ? preferences.effort : "auto"), "verbosity": .string(mine ? preferences.verbosity : "default")]
    }
    func configJSON() -> JSON {
        let kinds = [("local", "Local commands", ""), ("anthropic", "Anthropic", "required"), ("openai", "OpenAI", "required"), ("gemini", "Google Gemini", "required"), ("bedrock", "Amazon Bedrock", "optional"), ("ollama", "Ollama", ""), ("compatible", "OpenAI-compatible", "optional")]
        let options: [JSON] = kinds.map { id, label, key in
            let mine = id == preferences.provider
            return ["id": .string(id), "label": .string(label), "model": .string(mine ? preferences.model : Self.models[id]?.first ?? ""), "key": .string(key), "has_key": .bool(id == "anthropic" || id == "openai"),
                    "url": id == "ollama" || id == "compatible" ? "" : .null, "region": id == "bedrock" ? "eu-central-1" : .null, "generation": generationJSON(id, mine: mine)]
        }
        let ranges = { (all: [String: ClosedRange<Double>]) in JSON.object(all.mapValues { [.number($0.lowerBound), .number($0.upperBound)] }) }
        return ["name": "Demo flock", "id": .string(ducks.first?.id ?? ""), "origin": .string(Dashboard.demo.url.absoluteString), "mode": .string(ducks.first?.mode.rawValue ?? "sim"), "sounds": .strings(DemoStep.sounds), "lights": .strings(DemoStep.lights),
                "preview": false, "with_posture": .strings(content.faces.filter(\.value.seats).keys.sorted()), "reach": ["head": ranges(DemoStep.head), "body": ranges(DemoStep.body), "speed": .number(DemoStep.top)],
                "guest": .null, "robot_id": .string(ducks.first?.robotID ?? ""), "allow_motion": true, "color": .string(ducks.first?.color.rawValue ?? "cream"), "model": .string(preferences.model),
                "agent": ["provider": .string(preferences.provider), "locked": false, "options": .array(options)], "personality": .string(preferences.personality),
                "agent_gestures": .bool(preferences.gestures), "agent_moves": .bool(preferences.moves), "agent_camera": .bool(preferences.camera), "agent_tags": .bool(preferences.tags)]
    }
    private func change(_ body: JSON) throws -> JSON {
        guard let personality = body["personality"].string, let gestures = body["agent_gestures"].bool else { throw DemoRefused("Invalid request", status: 422) }
        if let provider = body["agent"]["provider"].string {
            let choice = body["agent"]
            preferences.model = choice["model"].string.flatMap { $0.isEmpty ? nil : $0 } ?? Self.models[provider]?.first ?? ""
            preferences.provider = provider; preferences.effort = choice["effort"].string ?? preferences.effort; preferences.tier = choice["tier"].string ?? preferences.tier; preferences.verbosity = choice["verbosity"].string ?? preferences.verbosity
            store.add("operator", "settings", "Agent · \(provider.capitalized) · \(preferences.model)")
        }
        preferences.personality = personality.trimmingCharacters(in: .whitespacesAndNewlines); preferences.gestures = gestures
        preferences.moves = body["agent_moves"].bool ?? false; preferences.camera = body["agent_camera"].bool ?? preferences.camera; preferences.tags = body["agent_tags"].bool ?? preferences.tags
        store.add("operator", "settings", "Updated cockpit preferences")
        return configJSON()
    }
    func modelsAnswer(_ r: DemoRequest) throws -> JSON {
        let provider = r.body["provider"].string ?? ""
        guard provider == "compatible" || provider == "local" || Self.models[provider] != nil else { throw DemoRefused("Invalid request", status: 422) }
        if r.path.count == 2 { return generationJSON(provider, mine: provider == preferences.provider) }
        guard let found = Self.models[provider] else { throw DemoRefused("Type the model's name. This provider has no list.") }
        return ["models": .strings(found)]
    }

    // MARK: Ducks and friends

    func ducksAnswer(_ r: DemoRequest) throws -> JSON {
        var added: String?
        switch (r.method, r.path.count) {
        case ("GET", 1): break
        case ("POST", 1):
            let form = try check(r.body, except: nil)
            var id = form.name.lowercased().map { $0.isASCII && ($0.isLetter || $0.isNumber) ? String($0) : "-" }.joined().split(separator: "-").joined(separator: "-")
            if id.first?.isLetter != true { id = "duck-\(id)" }
            let base = id; var n = 2
            while duck(id) != nil { id = "\(base)-\(n)"; n += 1 }
            let d = DemoDuck(id: id, name: form.name, color: form.color, mode: form.mode, battery: 86, seed: random.next())
            teachStarters(d); d.host = form.host; d.hasSetup = form.mode == .robot; d.allowMotion = form.allow_motion && form.mode == .robot
            // No robot can answer to a code typed into the demo.
            d.online = form.mode == .sim
            ducks.append(d); agents.thinkers[id] = DemoThinker(); added = id
            store.add("operator", "flock", "Added this duck", "chat", d.name)
        case ("PUT", 2):
            let d = try need(r.path[1]), form = try check(r.body, except: d)
            if form.mode != d.mode {
                let new = DemoDuck(id: d.id, name: form.name, color: form.color, mode: form.mode, battery: 86, seed: random.next())
                teachStarters(new); new.online = form.mode == .sim; new.control.epoch = d.control.epoch + 1
                ducks[ducks.firstIndex { $0 === d }!] = new
            }
            let now = try need(r.path[1])
            now.name = form.name; now.color = form.color; now.host = form.mode == .robot ? form.host : ""; now.hasSetup = form.mode == .robot; now.allowMotion = form.allow_motion && form.mode == .robot
            store.add("operator", "flock", "Changed this duck's settings", "chat", form.name)
        case ("DELETE", 2):
            let d = try need(r.path[1])
            guard ducks.count > 1 else { throw DemoRefused("Add another duck before you remove this one") }
            halt(d, "Removed from the dashboard")
            ducks.removeAll { $0 === d }; agents.thinkers[d.id] = nil
            for peer in peers.values { peer.selected.removeAll { $0 == d.id } }
            store.add("operator", "flock", "Removed this duck", "chat", d.name)
        default: throw DemoRefused("Not Found", status: 404)
        }
        let rows: [JSON] = ducks.map { d in
            ["id": .string(d.id), "name": .string(d.name), "color": .string(d.color.rawValue), "mode": .string(d.mode.rawValue), "host": .string(d.host), "robot_id": .string(d.robotID), "has_setup": .bool(d.hasSetup), "allow_motion": .bool(d.allowMotion), "locked": false]
        }
        return JSON.object(["bluetooth": false, "ducks": .array(rows)]).with(added.map { ["id": .string($0)] } ?? [:])
    }
    private func check(_ body: JSON, except: DemoDuck?) throws -> DuckForm {
        guard var form: DuckForm = try? body.decode() else { throw DemoRefused("Invalid request", status: 422) }
        form.name = form.name.split(separator: " ").joined(separator: " ")
        guard form.name.contains(where: { $0.isLetter || $0.isNumber }), form.name.count <= 32, !form.name.contains(",") else { throw DemoRefused("Use letters and numbers in the name") }
        if ["all", "everyone", "flock", "ducks", "both", "stop", "halt", "freeze"].contains(form.name.lowercased()) { throw DemoRefused("“\(form.name)” is a command. Choose another name.") }
        if ducks.contains(where: { $0 !== except && $0.name.lowercased() == form.name.lowercased() }) { throw DemoRefused("Another duck is already called \(form.name)") }
        if form.mode == .robot {
            form.host = form.host.trimmingCharacters(in: .whitespaces)
            guard form.host.range(of: "^[a-zA-Z0-9][a-zA-Z0-9.-]*$", options: .regularExpression) != nil else { throw DemoRefused("Enter the duck's name or IP address on your network, such as duck-2.local") }
            if except?.hasSetup != true || !form.setup.isEmpty {
                guard form.setup.range(of: "md1:[A-Za-z0-9_-]{1,128}:[a-fA-F0-9]{64}", options: .regularExpression) != nil else { throw DemoRefused("Paste the whole setup code. It starts with md1: and is on the duck's card.") }
            }
        }
        return form
    }
    func teachStarters(_ d: DemoDuck) { d.moves = content.library.filter { $0["official"].bool == true }.map(content.move) }

    func guestsAnswer(_ r: DemoRequest) throws -> JSON {
        var link: String?
        switch (r.method, r.path.count) {
        case ("GET", 1): break
        case ("POST", 1):
            let name = (r.body["name"].string ?? "").trimmingCharacters(in: .whitespaces), wanted = r.body["ducks"].array?.compactMap(\.string) ?? [], hours = r.body["hours"].double ?? 24
            guard !name.isEmpty, name.count <= 40, !wanted.isEmpty, [1, 24, 168, 720].contains(hours) else { throw DemoRefused("Invalid request", status: 422) }
            guard wanted.allSatisfy({ duck($0) != nil }) else { throw DemoRefused("Check the name and the ducks") }
            friends.append(Friend(id: (friends.map(\.id).max() ?? 0) + 1, name: name, ducks: wanted, control: r.body["control"].bool ?? true, supervised: r.body["supervised"].bool ?? true, hours: hours, joined: false,
                                  expires: Date().timeIntervalSince1970 + 86400, seen: 0, online: false))
            store.add("owner", "access", "Invited \(name)")
            link = "\(Dashboard.demo.url.absoluteString)/#invite=\(random.key("demo"))"
        case ("DELETE", 2):
            guard let at = friends.firstIndex(where: { "\($0.id)" == r.path[1] }) else { throw DemoRefused("That invitation is already gone", status: 404) }
            friends.remove(at: at)
        default: throw DemoRefused("Not Found", status: 404)
        }
        let rows: [JSON] = friends.map { f in
            ["id": .number(Double(f.id)), "name": .string(f.name), "ducks": .strings(f.ducks), "control": .bool(f.control), "supervised": .bool(f.supervised), "hours": .number(f.hours), "joined": .bool(f.joined), "expires": .number(f.expires), "seen": .number(f.seen), "online": .bool(f.online)]
        }
        return JSON.object(["friends": .array(rows)]).with(link.map { ["url": .string($0)] } ?? [:])
    }
}
