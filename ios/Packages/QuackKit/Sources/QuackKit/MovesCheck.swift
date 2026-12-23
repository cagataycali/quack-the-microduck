import Foundation

/// Whether a duck can learn something now. The dashboard asks the same before it installs a move.
public enum MoveLesson: Hashable, Sendable {
    case ready
    case offline(String)
    /// Its motors sleep: the walking software has not started.
    case asleep(String)
    /// It lies on the floor, or has not found its joints yet. Getting up helps.
    case down(String)
    case playing
    case busy(String)
    case blocked(String)

    public init(_ duck: Duck) {
        let c = duck.live.control, why = c.blocked ?? ""
        if !duck.live.online { self = .offline(duck.live.error.isEmpty ? "Offline" : duck.live.error) }
        else if duck.isReal, !why.isEmpty {
            if duck.allowMotion, duck.readiness.enabled == false { self = .asleep(why) }
            else if duck.allowMotion, duck.fallen || duck.readiness.homed == false { self = .down(why) }
            else { self = .blocked(why) }
        }
        else if duck.isReal, !duck.games.isEmpty { self = .playing }
        else if c.effect != nil || c.combo != nil { self = .busy(duck.performing) }
        else if duck.isReal, c.driving { self = .busy("Walking") }
        else { self = .ready }
    }
    /// Nil when it can learn.
    public var reason: String? {
        switch self {
        case .ready: nil
        case .offline(let why), .asleep(let why), .down(let why), .blocked(let why): why
        case .playing: "Playing a game"
        case .busy(let what): what.isEmpty ? "Busy" : "Busy: \(what)"
        }
    }
}

/// Whether a duck can run a move it knows now, and what helps when it cannot.
public enum MoveCheck: Hashable, Sendable {
    case go
    /// Untrusted on a real duck: ask first.
    case ask
    case unknown
    case enable
    case stand, sit
    case blocked(String)

    /// `seated` is nil when nobody said how the move starts; the dashboard then decides.
    public init(_ duck: Duck, move: Move?, seated: Bool?) {
        guard let move else { self = .unknown; return }
        if let why = MoveLesson(duck).reason, MoveLesson(duck) != .playing { self = .blocked(why); return }
        if let why = duck.live.control.blocked, !why.isEmpty { self = .blocked(why); return }
        // Every other game lets a move interrupt it. Wandering steers the duck itself.
        if duck.games.contains(.solo) { self = .blocked("Playing a game"); return }
        guard duck.live.control.armed else { self = duck.canEnable ? .enable : .blocked("Another screen has the controls"); return }
        if seated == false, duck.seat == true { self = .stand }
        else if seated == true, duck.seat != true { self = duck.seat == nil ? .blocked("It cannot sit down, and this move starts sitting") : .sit }
        else { self = duck.isReal && !move.trusted ? .ask : .go }
    }
    public var canRun: Bool { self == .go || self == .ask }
}

/// A move some of the chosen ducks know. The same name can hide different versions, so each duck keeps its own.
public struct KnownMove: Hashable, Sendable, Identifiable {
    public var move: Move
    /// By duck.
    public var versions: [String: Move]
    public var id: String { move.name }
    /// It fell in its rehearsal on at least one of them.
    public var trusted: Bool { versions.values.allSatisfy(\.trusted) }

    /// In the ducks' own order: what they learned last comes first.
    public static func all(of ducks: [About]) -> [KnownMove] {
        var found: [KnownMove] = [], at: [String: Int] = [:]
        for duck in ducks {
            for move in duck.moves {
                if let i = at[move.name] { found[i].versions[duck.id] = move } else {
                    at[move.name] = found.count
                    found.append(KnownMove(move: move, versions: [duck.id: move]))
                }
            }
        }
        return found
    }
}

extension Flock {
    /// Who the chosen ducks are. Unlike `targets` it does not change with every state message, so a list may read it.
    public var chosen: [About] {
        if about.count == 1 { return about }
        if let open, let one = about.first(where: { $0.id == open }) { return [one] }
        return about.filter { !left.contains($0.id) }
    }
}
