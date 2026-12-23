import Foundation

// What the agents' settings mean in words, and which switch is missing when something cannot work.

extension API {
    /// Lets a duck's audio bridge in. Returns its key, which the dashboard shows only this once.
    public func pairAudio(_ duck: String) async throws -> String {
        (try await call("POST", "/api/agents/device/\(duck)/pair") as JSON)["key"].string ?? ""
    }
    /// What to run on the duck's own computer to give the dashboard its microphone and speaker.
    public func audioBridge(for slug: String) -> String {
        let secure = dashboard.url.scheme == "https", host = dashboard.url.host() ?? "", port = dashboard.url.port.map { ":\($0)" } ?? ""
        return "python3 duck_audio.py \(secure ? "wss" : "ws")://\(host)\(port)/ws/duck-audio/\(slug)"
    }
    public func unpairAudio(_ duck: String) async throws -> AgentsInfo { try await call("DELETE", "/api/agents/device/\(duck)") }
}

extension DuckAudio {
    /// How the duck's microphone and speaker are.
    public var words: String {
        if active { return !connected ? "Reconnecting" : listening ? "In a call, and the Thinker listens" : "In a call" }
        if listening { return "The Thinker listens" }
        if recording { return "Recording a run" }
        return connected ? "Connected" : paired ? "Waiting for the duck’s audio bridge" : "Not paired"
    }
    /// Its microphone is open.
    public var hears: Bool { active || listening || recording }
}
extension VoiceInfo {
    public var words: String {
        let calls = devices.filter(\.active).count
        if !error.isEmpty { return "Check setup" }
        if calls > 0 { return calls == 1 ? "1 duck in a call" : "\(calls) ducks in a call" }
        return active ? "In a call" : ready ? "Ready" : "Needs a key"
    }
    public var current: VoiceOption? { options.first { $0.id == provider } ?? options.first }
}
extension TelegramInfo {
    public var words: String {
        if !on { return "Off" }
        if !error.isEmpty { return "Check setup" }
        if state != "on" { return "Connecting" }
        return people.isEmpty ? "Nobody yet" : people.count == 1 ? "1 person" : "\(people.count) people"
    }
}
extension ThinkerInfo {
    public var words: String {
        if !live.isEmpty { return "Live" }
        if !on { return "Off" }
        if !error.isEmpty { return "Check setup" }
        if thinking { return "Thinking" }
        if listening { return "Watching and listening" }
        guard state == "on" else { return "Starting" }
        return minutes == 0 || next <= Date.now.timeIntervalSince1970 ? "On" : "Next " + Date(timeIntervalSince1970: next).formatted(date: .omitted, time: .shortened)
    }
}
extension ThinkerSettings {
    /// How many turns the provider may bill in a day. Continuous starts one every four seconds.
    public static func turnsADay(_ minutes: Int) -> Int { minutes == 0 ? 86_400 / 4 : 1440 / minutes }
}

/// The rules of docs/agents.md for one duck's Thinker: what is missing, and who can fix it.
public struct ThinkerRules: Sendable {
    public enum Fix: Hashable, Sendable {
        /// The model, or what agents may do: Settings.
        case settings
        case voice, telegram
        /// Keep this duck's controls on.
        case controls
    }
    public struct Hint: Hashable, Sendable {
        public var text: String
        public var fix: Fix?
    }
    public var agents: AgentsInfo
    public var duck: Duck
    public var settings: Settings?
    public init(agents: AgentsInfo, duck: Duck, settings: Settings?) { self.agents = agents; self.duck = duck; self.settings = settings }

    public var thinker: ThinkerInfo? { agents.thinkers[duck.id] }
    public var audio: DuckAudio? { agents.voice.devices.first { $0.slug == duck.id } }

    /// Why it cannot think in the background.
    public var think: Hint? {
        agents.model ? nil : Hint(text: "Thinking needs a model provider. Local commands cannot think.", fix: .settings)
    }
    /// Why it cannot watch and listen live. The live screen says the same and helps with the rest.
    public var live: String? {
        LiveSessionNeed.missing(agents, duck: duck, settings: settings, whyNot: nil, microphone: .granted, camera: .granted).first?.text
    }
    /// It may gesture, but still cannot move.
    public var gestures: Hint? {
        guard duck.isReal, thinker?.gestures == true else { return nil }
        if let settings, !settings.agentGestures { return Hint(text: "Gestures by agents are off for the whole dashboard.", fix: .settings) }
        if !duck.live.control.keep { return Hint(text: "\(duck.name) only moves by itself while its controls are kept on. They are not.", fix: .controls) }
        if let settings, !settings.agentMoves { return Hint(text: "It makes faces and gestures. Learned moves and walks by agents are off.", fix: .settings) }
        return nil
    }
    /// How its voice gets out.
    public var speak: Hint? {
        guard thinker?.speak == true, !agents.voice.active, audio?.active != true else { return nil }
        if audio?.connected == true { return Hint(text: "\(duck.name) speaks through its own speaker, without a call. Each spoken line is billed.") }
        return duck.isReal ? Hint(text: "To hear \(duck.name), start a call or connect its audio bridge.", fix: .voice)
            : Hint(text: "To hear \(duck.name), start a call.", fix: .voice)
    }
    /// The duck's own camera and microphone: only a real duck has them, and only the continuous Thinker uses them.
    public var showsSenses: Bool { duck.isReal && (thinker?.senses == true || thinker?.video == true && thinker?.minutes == 0) }
    public var senses: Hint? {
        guard let thinker, !thinker.senses else { return nil }
        if audio?.connected != true { return Hint(text: "Connect \(duck.name)’s audio bridge first.", fix: .voice) }
        if let settings, !settings.agentCamera { return Hint(text: "Allow agents the camera in Settings.", fix: .settings) }
        if !thinker.live.isEmpty { return Hint(text: "End the live session first.") }
        return nil
    }
    public var telegram: Hint? {
        guard thinker?.telegram == true, agents.telegram.people.isEmpty else { return nil }
        return Hint(text: "Nobody is connected on Telegram yet.", fix: .telegram)
    }
    /// What a person should agree to before a change: a bill that grows by itself, or a real duck that moves by itself.
    public func question(before new: ThinkerSettings) -> String? {
        guard let old = thinker, new.on else { return nil }
        var parts: [String] = []
        if new.minutes == 0, !old.on || old.minutes != 0 || new.senses != old.senses {
            parts.append("\(duck.name) will think all the time: up to \(ThinkerSettings.turnsADay(0).formatted()) turns a day, also while Quack is closed. Your provider bills each one.")
        }
        if duck.isReal, new.gestures, !old.on || !old.gestures {
            parts.append("\(duck.name) will move and walk by itself while its controls are kept on. Clear the floor and stay near.")
        }
        return parts.isEmpty ? nil : parts.joined(separator: "\n\n")
    }
    /// The dashboard takes "think now" only from a Thinker that waits for its next turn.
    public var canThinkNow: Bool {
        guard let thinker else { return false }
        return thinker.on && thinker.state == "on" && !thinker.thinking && !thinker.listening && thinker.live.isEmpty
    }
}
