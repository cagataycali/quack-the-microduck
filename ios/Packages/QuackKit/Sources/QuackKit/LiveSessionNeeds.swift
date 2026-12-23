import Foundation

/// What a live session needs before it can start, each with the way to get it.
public struct LiveSessionNeed: Sendable, Hashable, Identifiable {
    public enum Way: Sendable, Hashable {
        /// Only time or the dashboard's owner helps.
        case none
        /// The Thinker's own switch "may gesture".
        case allowGestures
        case settings, agents
        /// The duck's controls: the notice above the stick says what helps.
        case controls
        /// This phone's own permissions.
        case microphone, camera
    }
    public enum Permission: Sendable { case granted, askable, denied, missing }
    public var id: String
    public var text: String
    public var way: Way
    public init(id: String, text: String, way: Way) { self.id = id; self.text = text; self.way = way }

    /// What is still missing, the most basic first. Empty when the session can start.
    public static func missing(_ info: AgentsInfo?, duck: Duck, settings: Settings?, whyNot: String?,
                               microphone: Permission, camera: Permission) -> [LiveSessionNeed] {
        guard let info, let settings, let thinker = info.thinkers[duck.id] else { return [.init(id: "loading", text: "Loading this duck's settings.", way: .none)] }
        if info.locked { return [.init(id: "locked", text: "This is a local preview. A live session needs your own dashboard.", way: .none)] }
        var needs: [LiveSessionNeed] = []
        func need(_ id: String, _ text: String, _ way: Way) { needs.append(.init(id: id, text: text, way: way)) }

        if !thinker.video { need("model", "Choose OpenAI and GPT-6.3 Astra as the model. Only Astra can watch and listen.", .settings) }
        else if settings.agent?.current?.hasKey == false { need("key", "Add an API key for \(settings.agent?.current?.label ?? "OpenAI").", .settings) }
        if thinker.senses { need("senses", "\(duck.name) already watches and listens by itself. Turn off its own camera and microphone for the Thinker first.", .agents) }
        else if !thinker.live.isEmpty { need("live", "\(duck.name) is live on another screen. End that session first.", .none) }
        else if thinker.thinking { need("thinking", "\(duck.name) is thinking about its last check. Wait a moment.", .none) }
        if !thinker.gestures { need("gestures", "Let the Thinker gesture with \(duck.name). It answers with an expression and never walks.", .allowGestures) }
        if duck.isReal {
            if !settings.agentCamera || !settings.agentGestures { need("allowed", "Allow agents to use the camera and to gesture.", .settings) }
            if !duck.live.camera { need("picture", "Waiting for a picture from \(duck.name)'s camera.", .none) }
        }
        if !duck.free || duck.live.control.driving || duck.live.control.busy {
            need("controls", duck.live.games.isEmpty && !duck.live.control.driving ? (whyNot ?? "\(duck.name) must stand idle with its controls on.") : "\(duck.name) is playing or being driven. End that first.", .controls)
        } else if duck.expressions.allSatisfy({ settings.withPosture.contains($0) }) {
            need("expressions", "\(duck.name) has no expression it can answer with.", .none)
        }
        // A real duck may hear through its own microphone; the dashboard only says so once the session begins.
        let hearsItself = duck.isReal && info.voice.devices.first { $0.slug == duck.id }?.connected == true
        if !hearsItself {
            if microphone == .denied { need("microphone", "Quack may not use the microphone. Allow it in the iPhone's Settings.", .microphone) }
            if microphone == .missing { need("microphone", "This device has no microphone.", .none) }
        }
        if !duck.isReal {
            if camera == .denied { need("camera", "Quack may not use the camera. A simulated duck sees through it.", .camera) }
            if camera == .missing { need("camera", "This device has no camera. A simulated duck sees through it.", .none) }
        }
        return needs
    }
}
