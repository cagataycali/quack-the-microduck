import Foundation

/// Switching agents on and off, and what they remember.
extension DemoWorld {
    func agentsAnswer(_ r: DemoRequest) async throws -> JSON {
        let body = r.body, path = r.path
        switch (r.method, path.first ?? "", path.count) {
        case ("GET", "agents", 1): break
        case ("POST", "notes", 1):
            let text = (body["text"].string ?? "").split(whereSeparator: \.isWhitespace).joined(separator: " ")
            guard !text.isEmpty else { throw DemoRefused("Invalid request", status: 422) }
            store.notes.append(Note(id: (store.notes.map(\.id).max() ?? 0) + 1, ts: Date().timeIntervalSince1970, text: text))
        case ("DELETE", "notes", 2):
            guard let at = store.notes.firstIndex(where: { "\($0.id)" == path[1] }) else { throw DemoRefused("That note is already gone", status: 404) }
            store.notes.remove(at: at)
        case ("PUT", "agents", 3) where path[1] == "thinker":
            let d = try need(path[2])
            guard let wanted: ThinkerSettings = try? body.decode(), ThinkerSettings.paces.contains(wanted.minutes) else { throw DemoRefused("Invalid request", status: 422) }
            if wanted.senses {
                guard wanted.on, wanted.minutes == 0 else { throw DemoRefused("Choose continuous mode with GPT-6.3 Astra for device audio and video.") }
                guard d.isReal else { throw DemoRefused("Only a real duck has its own microphone and camera") }
            }
            var t = agents.thinkers[d.id] ?? DemoThinker()
            if t.on != wanted.on { store.add("operator", "settings", "Turned thinker \(wanted.on ? "on" : "off")", "thinker", d.name) }
            // The first thought comes soon, so switching it on is seen to do something.
            if wanted.on, !t.on || t.minutes != wanted.minutes { t.next = now + 4 }
            t.on = wanted.on; t.minutes = wanted.minutes; t.gestures = wanted.gestures; t.telegram = wanted.telegram; t.photos = wanted.photos; t.senses = wanted.senses; t.speak = wanted.speak
            agents.thinkers[d.id] = t
        case ("POST", "agents", 4) where path[1] == "thinker" && path[3] == "now":
            let d = try need(path[2])
            guard let t = agents.thinkers[d.id], t.on, !t.thinking, t.live.isEmpty else { throw DemoRefused("This thinker is busy or off") }
            agents.thinkers[d.id]?.next = now
            return ["ok": true]
        case ("PUT", "agents", 2) where path[1] == "voice":
            let provider = body["provider"].string ?? ""
            guard ["openai", "gemini", "nova"].contains(provider) else { throw DemoRefused("Choose a voice provider") }
            if provider != agents.provider { agents.voiceModel = ""; agents.voice = "" }
            agents.provider = provider
            let usual = ["openai": ("gpt-realtime-2.1", "marin"), "gemini": ("gemini-3.8-live", "Puck"), "nova": ("amazon.nova-2-5-sonic", "tiffany")][provider]!
            agents.voiceModel = [body["model"].string ?? "", agents.voiceModel, usual.0].first { !$0.isEmpty }!
            agents.voice = [body["voice"].string ?? "", agents.voice, usual.1].first { !$0.isEmpty }!
        case ("PUT", "agents", 2) where path[1] == "telegram":
            if let token = body["token"].string { agents.telegramToken = !token.isEmpty }
            guard body["on"].bool != true || agents.telegramToken else { throw DemoRefused("Paste a bot token first") }
            agents.telegram = body["on"].bool ?? false
            store.add("operator", "settings", "Turned telegram \(agents.telegram ? "on" : "off")", "telegram")
        case ("POST", "agents", 3) where path[1] == "telegram" && path[2] == "link":
            guard agents.telegram else { throw DemoRefused("Turn Telegram on first") }
            return ["url": "https://demo.quack.invalid/telegram?start=demo", "minutes": 10]
        case ("DELETE", "agents", 4) where path[1] == "telegram":
            guard let at = agents.people.firstIndex(where: { "\($0.id)" == path[3] }) else { throw DemoRefused("That person is not connected", status: 404) }
            agents.people.remove(at: at)
        case ("POST", "agents", 4) where path[1] == "device":
            let d = try need(path[2])
            if path[3] == "start" {
                guard d.isReal else { throw DemoRefused("Only a real duck has a microphone and a speaker") }
                guard d.online else { throw DemoRefused("\(d.name) is offline") }
                try deviceCall(d, peers[body["peer"].string ?? ""])
            } else { endDeviceCall(d.id) }
        default: throw DemoRefused("Not Found", status: 404)
        }
        return agentsJSON()
    }
}
