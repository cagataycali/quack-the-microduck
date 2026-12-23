import Foundation

/// What became of steps somebody asked for from outside the app.
public struct Errand: Sendable, Equatable {
    public var duck: String
    /// The dashboard's own words about how it went, such as "Arrived at the door…", or "" when it had nothing to add.
    public var text: String
    /// False when time ran out before the duck was done.
    public var finished = true
}

extension Remote {
    /// The paired dashboard, for things that need no live link.
    public static func api() throws -> API {
        if let shared { return shared.api }
        guard let dashboard = Vault.load() else { throw QuackError.refused("Pair Quack with your dashboard first.") }
        return API(dashboard)
    }

    /// Like `perform`, but it tells how it really went: a step that failed throws with the dashboard's reason.
    /// `progress` gets the step under way and how many there are. When the caller is cancelled, the duck stops.
    /// Unless the caller is `sure`, a real duck that would go somewhere by itself or may fall throws `Steps.Question`.
    public static func run(_ steps: [String], duck wanted: String? = nil, sure: Bool = false, within seconds: Double = 24,
                           progress: (@MainActor (Int, Int) -> Void)? = nil) async throws -> Errand {
        if let phone { return try await run(steps, duck: wanted, sure: sure, through: phone, within: seconds) }
        return try await with { flock in
            let duck = try pick(wanted, in: flock)
            if !sure, let question = Steps.question(before: steps, on: duck) { throw question }
            // A new dashboard has no rows yet, which is not the same as not being able to read them.
            let before = (try? await flock.api.log()).map { $0.last?.id ?? 0 }
            try await takeControls(of: duck.id, on: flock)
            try await flock.send("combo", ["steps": .array(steps.map(JSON.string))], ids: [duck.id])
            await flock.nextState()
            let limit = ContinuousClock.now + .seconds(seconds)
            do {
                while let c = flock.duck(duck.id)?.live.control, c.combo != nil || c.effect != nil {
                    if let combo = c.combo { progress?(combo.at, combo.steps.count) }
                    if ContinuousClock.now > limit { return try await late(duck, on: flock) }
                    guard flock.connection == .open else { throw QuackError.refused("The link to \(duck.name) broke. It stops by itself.") }
                    try await Task.sleep(for: .milliseconds(100))
                }
            } catch is CancellationError {
                let api = flock.api
                // This task is over, so the stop needs one of its own.
                Task.detached { _ = try? await api.stop([duck.id]) }
                throw CancellationError()
            }
            guard let before, let rows = try? await flock.api.log(after: before) else { return Errand(duck: duck.name, text: "") }
            return Errand(duck: duck.name, text: try outcome(rows, of: duck.name))
        }
    }
    /// What the log says about steps that just ended.
    nonisolated static func outcome(_ rows: [Row], of duck: String) throws -> String {
        let mine = rows.filter { $0.duck == duck || $0.duck.isEmpty }
        if let failed = mine.last(where: { $0.kind == "warning" && $0.actor == "system" && $0.text.hasPrefix("Stopped at") }) { throw QuackError.refused(failed.text) }
        // Turns and trips say how far they came. The rest of these rows only say that the duck walked.
        return mine.filter { $0.kind == "drive" && !["Walking in a combo", "Driving by hand", "Released drive"].contains($0.text) }
            .map(\.text).joined(separator: ". ")
    }
    private static func late(_ duck: Duck, on flock: Flock) async throws -> Errand {
        let now = flock.duck(duck.id)?.performing ?? ""
        let still = "\(duck.name) is still busy" + (now.isEmpty ? "." : " with step \(now).")
        // The app's own link goes on holding the controls. A link made for this errand ends now, and the duck with it.
        if flock === shared { return Errand(duck: duck.name, text: still, finished: false) }
        _ = try? await flock.api.stop([duck.id])
        return Errand(duck: duck.name, text: still + " Time ran out, so I stopped it. Open Quack for longer trips.", finished: false)
    }

    /// Says something to the agent about one duck, with its camera picture when wanted, and returns the answer.
    /// `moving` first takes the controls when it can, so that the agent may move a real duck for this phone.
    public static func ask(_ message: String, duck wanted: String?, picture: Bool = false, moving: Bool = false) async throws -> String {
        if let phone { return try await ask(message, duck: wanted, picture: picture, through: phone) }
        return try await with { flock in
            let duck = try pick(wanted, in: flock)
            // Before anything moves or changes hands.
            try await flock.api.permit(message: message)
            var text = message
            if flock !== shared {
                // The agent means the ducks this link has chosen.
                flock.show(duck.id)
                await flock.nextState()
            } else if wanted != nil, flock.about.count > 1, flock.focus?.id != duck.id {
                text = "\(duck.name), \(message)"
            }
            // An offline or blocked duck can still answer questions.
            if moving { try? await takeControls(of: duck.id, on: flock) }
            var parts: [Part] = []
            for try await part in flock.api.ask(text, peer: flock.peer, picture: picture) { Part.add(part, to: &parts) }
            let said = parts.compactMap { if case .text(let t) = $0 { return t }; return nil }.joined(separator: "\n")
            return said.trimmingCharacters(in: .whitespacesAndNewlines)
        }
    }

    /// Switches a duck's Thinker on or off and leaves its other settings alone. Nil turns it over.
    @discardableResult
    public static func thinker(_ on: Bool?, duck wanted: String? = nil) async throws -> (duck: String, on: Bool) {
        let api = try api()
        let records = try await api.duckRecords()
        let id = wanted ?? Vault.defaults.string(forKey: "lastDuck")
        guard let duck = records.first(where: { $0.id == id }) ?? (wanted == nil ? records.first : nil) else { throw QuackError.refused("That duck is gone.") }
        guard var settings = try await api.agents().thinkers[duck.id]?.settings else { throw QuackError.refused("\(duck.name) has no Thinker.") }
        settings.on = on ?? !settings.on
        let now = try await api.set(thinker: settings, for: duck.id).thinkers[duck.id]?.on ?? settings.on
        return (duck.name, now)
    }
}

/// What the duck sees, in a picture and in words.
public struct Sight: Sendable, Equatable {
    public var duck, name: String
    public var picture: Data
    public var text: String
}
extension Remote {
    /// Takes the camera picture and asks the agent about it. Without a model it says what the duck itself recognised.
    public static func see(_ question: String, duck wanted: String? = nil) async throws -> Sight {
        if let phone { return try await see(question, duck: wanted, through: phone) }
        return try await with { flock in
            let duck = try pick(wanted, in: flock)
            guard duck.live.online else { throw QuackError.refused(duck.live.error.isEmpty ? "\(duck.name) is offline." : duck.live.error) }
            let picture = try await flock.api.snapshot(duck.id)
            let info = try? await flock.api.agents()
            let words = info?.model == true && info?.locked != true
                ? try await ask(question, duck: duck.id, picture: true)
                : seen(flock.duck(duck.id)?.live.sees ?? [])
            return Sight(duck: duck.id, name: duck.name, picture: picture, text: words)
        }
    }
    nonisolated static func seen(_ things: [Seen]) -> String {
        var names: [String] = []
        for thing in things where !names.contains(thing.label) { names.append(thing.label) }
        guard !names.isEmpty else { return "Here is the picture. I do not recognise anything in it." }
        return "I see " + names.map { ("aeiou".contains($0.prefix(1).lowercased()) ? "an " : "a ") + $0 }.formatted(.list(type: .and).locale(Locale(identifier: "en_US"))) + "."
    }
}
