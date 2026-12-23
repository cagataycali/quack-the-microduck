import Foundation

/// A game as a person knows it. Two of them are the same game on the robot, played in different ways.
public struct DriveGame: Identifiable, Hashable, Sendable {
    public var label, about, symbol: String
    public var name: GameName
    /// It plays without a person.
    public var alone = false
    /// It walks by itself, so the floor must be clear.
    public var walks = false
    /// Only a robot has what it needs.
    public var real = false
    public var id: String { label }

    public static let all: [DriveGame] = [
        .init(label: "Play ball", about: "Finds the ball and kicks it", symbol: "soccerball", name: .ball, alone: true, walks: true),
        .init(label: "Laser chase", about: "Runs after a dot on the floor", symbol: "scope", name: .laser, walks: true),
        .init(label: "Wander", about: "Roams, maps the room and naps by itself", symbol: "point.topleft.down.to.point.bottomright.curvepath", name: .solo, walks: true),
        .init(label: "Theremin", about: "Plays notes from your hand", symbol: "hand.raised.fingers.spread", name: .theremin),
        .init(label: "Follow me", about: "Walks after the person it sees", symbol: "figure.walk", name: .follow, walks: true, real: true),
        .init(label: "Gamepad ball", about: "Kicks on its gamepad’s bumpers", symbol: "gamecontroller", name: .ball, real: true),
    ]
    public func runs(on duck: Duck) -> Bool {
        duck.live.games.contains(name) && (name != .ball || (duck.live.play["ball"]["alone"].bool ?? false) == alone)
    }
    public func canStart(on duck: Duck) -> Bool {
        duck.canWalk && (!real || duck.isReal) && !(duck.live.locomotion == "roller" && name == .solo) && !runs(on: duck)
    }

    public struct News: Hashable, Sendable { public var title, detail: String }
    /// What the running games say about themselves.
    public static func news(_ duck: Duck) -> [News] {
        let play = duck.live.play
        func away(_ target: JSON) -> String? {
            guard let x = target[0].double, let y = target[1].double else { return nil }
            return String(format: "%.2f m away", hypot(x, y))
        }
        func news(_ title: String, _ parts: String?...) -> News { News(title: title, detail: parts.compactMap { $0 }.joined(separator: " · ")) }
        var all: [News] = []
        if case .object = play["ball"] {
            let ball = play["ball"]
            if ball["alone"].bool == true {
                let phase = ball["phase"].string ?? ""
                all.append(news("Ball game", (phase.isEmpty ? "searching" : phase).titled,
                                ball["at"].isNull && ball["target"].isNull ? "no ball in sight" : away(ball["target"]),
                                ball["kicks"].int.map { "\($0) \($0 == 1 ? "kick" : "kicks")" }))
            } else { all.append(news("Gamepad ball")) }
        }
        if case .object = play["laser"] {
            let laser = play["laser"]
            all.append(news("Laser chase", laser["at"].isNull && laser["target"].isNull ? "no dot in sight" : away(laser["target"])))
        }
        if case .object = play["theremin"] {
            let t = play["theremin"], hz = t["hz"].double ?? 0
            all.append(news("Theremin", hz > 0 ? "\(Int(near: hz)) Hz" : "no hand in reach",
                            t["hand"].double.map { "hand at \(Int(near: $0 * 100)) cm" }))
        }
        if duck.live.games.contains(.solo) { all.append(news("Wander")) }
        if case .object = play["follow"] {
            let what = play["follow"]["what"].string ?? ""
            all.append(news("Follows " + (what.isEmpty ? "what it sees" : what), away(play["follow"]["target"])))
        }
        if case .object = play["chorale"] {
            all.append(news("Sings with other ducks", play["chorale"]["voices"].int.map { "\($0) voices" }))
        }
        return all
    }
}
