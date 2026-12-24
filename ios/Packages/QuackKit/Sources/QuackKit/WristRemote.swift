import Foundation

/// The same one-shot commands on the watch. There they travel through the phone, because `Remote.with` needs a live
/// link that watchOS does not allow, so every intent in `Shared/Intents` works on both devices unchanged.
extension Remote {
    /// The way to the phone. Only the watch app sets it.
    public static weak var phone: (any WristPipe)?

    static func run(_ steps: [String], duck: String?, sure: Bool, through phone: any WristPipe, within seconds: Double) async throws -> Errand {
        switch try await phone.ask(.perform(duck: duck, steps: steps, sure: sure), within: seconds + 4) {
        case .errand(let duck, let text, let finished): return Errand(duck: duck, text: text, finished: finished)
        case .question(let title, let text): throw Steps.Question(title: title, text: text)
        case .failed(let why): throw QuackError.refused(why)
        default: throw QuackError.unreachable
        }
    }
    static func act(_ action: String, _ params: [String: JSON], duck: String?, through phone: any WristPipe) async throws -> String {
        guard let id = duck ?? Vault.defaults.string(forKey: "lastDuck") ?? Glance.saved()?.birds.first?.id else { throw QuackError.refused("Choose a duck first.") }
        // The phone says whether the duck may move, as for its own Siri. A real duck's motion stays as it is.
        if action != "play" || params["on"] != false { _ = try await phone.words(.enable(duck: id, keep: nil), within: 12) }
        return try await phone.words(.act(duck: id, action: action, params: params))
    }
    /// With the phone near the agent may move the duck. Without it the agent still answers, over HTTPS.
    static func ask(_ message: String, duck: String?, picture: Bool, through phone: any WristPipe) async throws -> String {
        let api = try api()
        // The phone's answer may be newer than the one here. If it has none, it asks the next time it is opened.
        if try await api.unasked(message: message) != nil, case .pairing(let news)? = try? await phone.ask(.askFirst(.messages), within: 4), news.dashboard == api.dashboard {
            api.consent.set(news.grants ?? [:], at: api.dashboard)
        }
        var peer = ""
        if case .state(let state)? = try? await phone.ask(.state, within: 4) { peer = state.peer }
        var text = message
        if let duck, let birds = Glance.saved()?.birds, birds.count > 1, let bird = birds.first(where: { $0.id == duck }) { text = "\(bird.name), \(message)" }
        var parts: [Part] = []
        for try await part in api.ask(text, peer: peer, picture: picture) { Part.add(part, to: &parts) }
        return parts.compactMap { if case .text(let t) = $0 { return t }; return nil }.joined(separator: "\n").trimmingCharacters(in: .whitespacesAndNewlines)
    }
    static func see(_ question: String, duck wanted: String?, through phone: any WristPipe) async throws -> Sight {
        let api = try api()
        let duck = try await api.state(wanted ?? Vault.defaults.string(forKey: "lastDuck") ?? "")
        guard duck.live.online else { throw QuackError.refused(duck.live.error.isEmpty ? "\(duck.name) is offline." : duck.live.error) }
        let picture = try await api.snapshot(duck.id), info = try? await api.agents()
        let words = info?.model == true && info?.locked != true
            ? try await ask(question, duck: duck.id, picture: true, through: phone) : seen(duck.live.sees)
        return Sight(duck: duck.id, name: duck.name, picture: picture, text: words)
    }
}
