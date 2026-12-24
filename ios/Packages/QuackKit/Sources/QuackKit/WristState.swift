import Foundation

/// How a duck is, as much as the watch shows.
public struct WristDuck: Codable, Hashable, Sendable, Identifiable {
    /// The way out of what blocks the duck.
    public enum Way: String, Codable, Sendable { case enable, resume, takeBack, takeOver, getUp, start, endGame, care }
    public var bird: Glance.Bird
    public var ready, canWalk, free: Bool
    /// Why it cannot act now, in words, or "".
    public var why: String
    public var way: Way?
    /// Sitting, standing, or nil when it cannot sit.
    public var seat: Bool?
    public var playing: Bool
    /// Its motion is on, and stays on when nobody is connected.
    public var holding, keep: Bool
    /// See `Control.shared`. Nil from a phone with an older Quack.
    public var shared: Bool?
    /// Where the head points, in whole degrees. Left and down are positive.
    public var yaw, pitch: Double
    public var id: String { bird.id }
    public var name: String { bird.name }

    public init(_ duck: Duck, thinker: Bool = false, call: Bool = false) {
        bird = Glance.Bird(duck, thinker: thinker, call: call)
        ready = duck.ready; canWalk = duck.canWalk; free = duck.free
        seat = duck.live.seat; playing = !duck.live.games.isEmpty
        holding = duck.live.control.holding; keep = duck.live.control.keep; shared = duck.live.control.shared
        let look = DriveLook(duck.live.head, within: .usual)
        pitch = look.pitch; yaw = look.yaw
        (why, way) = Self.obstacle(duck)
    }

    /// The same words and ways out as on the phone's Drive screen, and what keeps an enabled duck busy.
    static func obstacle(_ duck: Duck) -> (String, Way?) {
        guard duck.live.online else { return (duck.live.error.isEmpty ? "\(duck.name) is offline." : duck.live.error, nil) }
        guard let notice = DriveNotice.all([duck]).first else { return (duck.performing.isEmpty ? "" : "Busy: \(duck.performing)", nil) }
        let way: Way? = switch notice.way {
        case .enable: duck.isReal ? .enable : .resume
        case .takeBack: .takeBack
        case .takeOver: .takeOver
        case .endGame: .endGame
        case .getUp: .getUp
        case .start: .start
        case .openCare: .care
        case nil: nil
        }
        return (notice.reason, way)
    }
}

/// Everything the phone knows that the watch shows.
public struct WristState: Codable, Hashable, Sendable {
    public enum Link: String, Codable, Sendable { case off, connecting, open, signedOut }
    public var link: Link
    /// The phone's name on the dashboard. The agent needs it to move a duck; see `API.ask`.
    public var peer: String
    /// The duck both the phone and the watch show.
    public var chosen: String?
    public var ducks: [WristDuck]
    /// The duck walks because the watch asks for it.
    public var walking: Bool
    /// Why the last walk ended by itself.
    public var trouble: String?
    /// Which dashboard these ducks live on, as `Dashboard.id`. The key travels only with a pairing.
    public var board: String?
    public init(link: Link = .off, peer: String = "", chosen: String? = nil, ducks: [WristDuck] = [], walking: Bool = false, trouble: String? = nil, board: String? = nil) {
        self.link = link; self.peer = peer; self.chosen = chosen; self.ducks = ducks; self.walking = walking; self.trouble = trouble; self.board = board
    }
}
