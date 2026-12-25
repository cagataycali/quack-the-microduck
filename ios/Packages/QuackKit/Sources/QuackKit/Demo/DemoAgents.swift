import Foundation

struct DemoPreferences {
    var personality = "Warm, curious and brief. A little proud of its walking."
    var gestures = true, moves = true, camera = true, tags = true
    var provider = "openai", model = "gpt-6.3-astra", effort = "auto", tier = "auto", verbosity = "default"
}
struct DemoThinker {
    var on = false, minutes = 5, gestures = true, telegram = false, photos = false, senses = false, speak = true
    var next = 0.0, thinking = false, live = "", last = "", lastAt = 0.0, turn = 0
}
struct DemoAgents {
    var provider = "openai", voiceModel = "gpt-realtime-2.1", voice = "marin"
    var voiceActive = false
    var telegram = true, telegramToken = true
    var people: [TelegramInfo.Person] = []
    var thinkers: [String: DemoThinker] = [:]
    /// Ducks in a call through their own microphone.
    var calls: Set<String> = [], lines: [String: DemoCall] = [:]
    /// The thoughts it had lately, so that it does not repeat itself.
    var used: [Int] = []
    var chatting = 0
}

extension DemoWorld {
    var calls: String { ducks.filter { agents.calls.contains($0.id) }.map(\.name).joined(separator: ", ") }
    var working: String {
        (ducks.filter { agents.thinkers[$0.id]?.thinking == true }.map { "\($0.name) · Thinker" } + (agents.chatting > 0 ? ["Chat"] : [])).joined(separator: " · ")
    }

    func agentsJSON() -> JSON {
        let voices: [(String, String, String, [String], Bool)] = [
            ("openai", "OpenAI", "gpt-realtime-2.1", ["marin", "cedar", "alloy", "ash", "ballad", "coral", "echo", "sage", "shimmer", "verse"], true),
            ("gemini", "Google Gemini", "gemini-3.8-live", ["Puck", "Kore", "Aoede", "Charon", "Fenrir", "Leda", "Orus", "Zephyr"], true),
            ("nova", "Amazon Nova Sonic", "amazon.nova-2-5-sonic", ["tiffany", "matthew", "amy"], false)]
        let options: [JSON] = voices.map { id, label, model, names, key in
            let mine = id == agents.provider
            return ["id": .string(id), "label": .string(label), "model": .string(mine ? agents.voiceModel : model), "voice": .string(mine ? agents.voice : names[0]), "voices": .strings(names), "key": .bool(key), "has_key": .bool(id == "openai")]
        }
        let devices: [JSON] = ducks.filter(\.isReal).map { d in
            let call = agents.calls.contains(d.id)
            return ["slug": .string(d.id), "name": .string(d.name), "paired": true, "listening": .bool(call), "recording": .bool(call), "connected": .bool(d.online), "active": .bool(call), "error": ""]
        }
        var thinkers: [String: JSON] = [:]
        for d in ducks { thinkers[d.id] = thinkerJSON(d) }
        return ["locked": false, "model": true,
                "voice": ["provider": .string(agents.provider), "active": .bool(agents.voiceActive), "error": "", "ready": .bool(agents.provider == "openai"), "options": .array(options), "devices": .array(devices)],
                "telegram": ["on": .bool(agents.telegram), "state": agents.telegram ? "on" : "off", "error": "", "has_token": .bool(agents.telegramToken), "username": agents.telegramToken ? "demo_flock_bot" : "",
                             "people": .array(agents.people.map { ["id": .number(Double($0.id)), "name": .string($0.name), "owner": .bool($0.id == agents.people[0].id)] }), "strangers": []],
                "thinkers": .object(thinkers), "thinker": thinkers[ducks.first?.id ?? ""] ?? .null,
                "notes": .array(store.notes.map(noteJSON)), "notes_total": .number(Double(store.notes.count)), "max_notes": 300,
                "memory": ["reflect": false, "reading": false, "last_at": 0, "past": false, "piece": 0, "pieces": 0, "error": ""]]
    }
    private func noteJSON(_ note: Note) -> JSON {
        ["id": .number(Double(note.id)), "ts": .number(note.ts), "text": .string(note.text), "about": "", "confirmed": .number(note.ts), "channel": "page", "duck": "", "important": false, "private": ""]
    }
    private func thinkerJSON(_ d: DemoDuck) -> JSON {
        let t = agents.thinkers[d.id] ?? DemoThinker(), wall = Date().timeIntervalSince1970
        return ["on": .bool(t.on), "state": t.on ? "on" : "off", "error": "", "minutes": .number(Double(t.minutes)), "live": .string(t.live), "video": .bool(watches), "thinking": .bool(t.thinking),
                "gestures": .bool(t.gestures), "telegram": .bool(t.telegram), "photos": .bool(t.photos), "senses": .bool(t.senses), "speak": .bool(t.speak), "listening": .bool(t.on && t.senses || !t.live.isEmpty && d.isReal),
                "next": .number(t.on && t.minutes > 0 ? (wall + max(0, t.next - now)).rounded() : 0), "last": .string(t.last), "last_at": .number(t.lastAt), "mind": [], "set_up": .bool(t.on || !t.last.isEmpty), "thoughts": .array(store.thoughts(d.name).map(DemoStore.json))]
    }
}
