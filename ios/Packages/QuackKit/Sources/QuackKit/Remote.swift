import Foundation

/// One command from outside the app's screens: Siri, a widget, Control Center, the Action button or the watch.
/// It uses the app's open link when there is one, and otherwise opens its own for as long as the command runs.
@MainActor
public enum Remote {
    /// The app's own link. The app sets it at launch; in a widget it stays nil.
    public static weak var shared: Flock?

    /// Runs `body` on a connected flock.
    public static func with<T>(_ body: (Flock) async throws -> T) async throws -> T {
        if let shared, shared.connection == .open { return try await body(shared) }
        if phone != nil { throw QuackError.refused("Do this with Quack on your iPhone.") }
        guard let dashboard = Vault.load() else { throw QuackError.refused("Pair Quack with your dashboard first.") }
        let flock = Flock(API(dashboard))
        flock.start()
        defer { flock.stop() }
        let limit = ContinuousClock.now + .seconds(8)
        while flock.connection != .open || flock.about.isEmpty {
            if flock.connection == .signedOut { throw QuackError.signedOut }
            if ContinuousClock.now > limit { throw QuackError.unreachable }
            try await Task.sleep(for: .milliseconds(50))
        }
        return try await body(flock)
    }

    /// The duck meant by a name or id; without one, the duck last shown in the app, else the first that is online.
    public static func pick(_ wanted: String?, in flock: Flock) throws -> Duck {
        if let wanted, !wanted.isEmpty {
            guard let duck = flock.ducks.first(where: { $0.id == wanted || $0.name.localizedCaseInsensitiveCompare(wanted) == .orderedSame })
            else { throw QuackError.refused("There is no duck called \(wanted).") }
            return duck
        }
        if let id = Vault.defaults.string(forKey: "lastDuck"), let duck = flock.duck(id) { return duck }
        guard let duck = flock.ducks.first(where: { $0.live.online }) ?? flock.ducks.first else { throw QuackError.refused("This dashboard has no ducks yet.") }
        return duck
    }

    /// Makes sure this connection may move the duck. It never switches a real duck's motion on: that is for everybody and
    /// for good, so a person does it on the screen that asks them to look at the floor first. An older dashboard gives
    /// motion to one screen at a time. There the owner asked, so it takes over from the owner's other screens, and the
    /// dashboard hands kept controls back to them afterwards.
    public static func takeControls(of id: String, on flock: Flock) async throws {
        for _ in 0..<3 {
            guard let duck = flock.duck(id) else { throw QuackError.refused("That duck is gone.") }
            let c = duck.live.control
            guard duck.live.online else { throw QuackError.refused(duck.live.error.isEmpty ? "\(duck.name) is offline." : duck.live.error) }
            if let blocked = c.blocked, !blocked.isEmpty { throw QuackError.refused("\(duck.name): \(blocked)") }
            if duck.ready { return }
            if c.effect != nil || c.combo != nil, c.armed { try await settle(duck, on: flock, within: 6); continue }
            if duck.isReal, c.shared, !c.armed { throw QuackError.refused("Motion is off for \(duck.name). Switch motion on in Quack first.") }
            if duck.canEnable { try await flock.enable(ids: [id]); continue }
            _ = try await flock.api.stop([id])
            await flock.nextState()
        }
        guard flock.duck(id)?.ready == true else { throw QuackError.refused(flock.duck(id)?.live.control.blocked ?? "The duck is busy. Try again in a moment.") }
    }

    /// Plays steps in the dashboard's own words, such as "walk forward 1", "look left", "curious" or "chirp",
    /// and returns what happened once they are done.
    @discardableResult
    public static func perform(_ steps: [String], duck wanted: String? = nil, wait: Double = 20) async throws -> String {
        try await with { flock in
            let duck = try pick(wanted, in: flock)
            try await takeControls(of: duck.id, on: flock)
            try await flock.send("combo", ["steps": .array(steps.map(JSON.string))], ids: [duck.id])
            // The link must stay open until the end: the duck stops when whoever moves it leaves.
            await flock.nextState()
            try await settle(duck, on: flock, within: wait)
            return steps.joined(separator: ", ").titled
        }
    }
    /// Sends one action, such as `("play", ["name": "ball", "on": true, "alone": true])`.
    @discardableResult
    public static func act(_ action: String, _ params: [String: JSON] = [:], duck wanted: String? = nil) async throws -> String {
        if let phone { return try await act(action, params, duck: wanted, through: phone) }
        return try await with { flock in
            let duck = try pick(wanted, in: flock)
            try await takeControls(of: duck.id, on: flock)
            return try await flock.send(action, params, ids: [duck.id])
        }
    }
    /// Stops every duck, or one. It works without a live link, and uses the app's link as well when there is one.
    @discardableResult
    public static func stop(_ duck: String? = nil) async throws -> String {
        if let shared { return try await shared.brake(duck.map { [$0] } ?? []) }
        guard let dashboard = Vault.load() else { throw QuackError.refused("Pair Quack with your dashboard first.") }
        return try await API(dashboard).stop(duck.map { [$0] } ?? []).message
    }
    /// Says something to the agent, which may use every tool it has, and returns its answer.
    public static func ask(_ message: String, picture: Bool = false) async throws -> String {
        try await with { flock in
            var parts: [Part] = []
            for try await part in flock.api.ask(message, peer: flock.peer, picture: picture) { Part.add(part, to: &parts) }
            return parts.compactMap { if case .text(let t) = $0 { return t }; return nil }.joined(separator: "\n").trimmingCharacters(in: .whitespacesAndNewlines)
        }
    }
    /// Whether the duck still does what it was asked. Without a link nothing is known of it, and that would look as if it were
    /// done, so a broken link throws.
    static func busy(_ duck: Duck, on flock: Flock) throws -> Bool {
        guard flock.connection == .open else { throw QuackError.refused("The link to \(duck.name) broke. It stops by itself.") }
        guard let c = flock.duck(duck.id)?.live.control else { return false }
        return c.combo != nil || c.effect != nil
    }
    static func settle(_ duck: Duck, on flock: Flock, within seconds: Double) async throws {
        let limit = ContinuousClock.now + .seconds(seconds)
        while try busy(duck, on: flock) {
            if ContinuousClock.now > limit { return }
            try await Task.sleep(for: .milliseconds(100))
        }
    }
}
