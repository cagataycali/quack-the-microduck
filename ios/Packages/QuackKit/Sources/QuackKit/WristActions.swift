import Foundation

/// One thing the duck can do with a tap on the watch. The list comes from the dashboard.
public struct WristAction: Codable, Hashable, Sendable, Identifiable {
    public enum Group: String, Codable, Sendable, CaseIterable, Identifiable {
        case face, move, sound, body, light, game
        public var id: String { rawValue }
        public var title: String {
            switch self {
            case .face: "Faces"
            case .move: "Moves"
            case .sound: "Sounds"
            case .body: "Body"
            case .light: "Light"
            case .game: "Games"
            }
        }
    }
    public var group: Group
    public var label: String
    public var action: String
    public var params: [String: JSON]
    /// A question a person answers first, because the duck walks, sits or may fall.
    public var question: String?
    /// Also possible while a game runs.
    public var duringGames: Bool
    public var id: String { group.rawValue + "/" + label }

    public init(_ group: Group, _ label: String, _ action: String, _ params: [String: JSON] = [:], question: String? = nil, duringGames: Bool = false) {
        self.group = group; self.label = label; self.action = action; self.params = params
        self.question = question; self.duringGames = duringGames
    }
    /// The same rule as the dashboard's.
    public func fits(_ duck: WristDuck) -> Bool {
        if action == "play", params["on"] == false { return duck.playing }
        return duringGames ? duck.ready : duck.free
    }

    /// What this duck can do now.
    public static func all(for duck: Duck, _ settings: Settings?) -> [WristAction] {
        var found = duck.about.expressions.map { name in
            WristAction(.face, name.titled, "express", ["name": .string(name)],
                        question: settings?.withPosture.contains(name) == true ? "This expression also makes \(duck.name) sit down. Is there room?" : nil)
        }
        found += duck.about.moves.map { move in
            WristAction(.move, move.label, "move", ["name": .string(move.name)],
                        question: duck.isReal && !move.trusted ? "\(move.label) fell over in its rehearsal. Run it on \(duck.name) anyway?" : nil)
        }
        found += (settings?.sounds ?? []).map { WristAction(.sound, $0.titled, "sound", ["name": .string($0), "on": true], duringGames: true) }
        if let sitting = duck.live.seat, duck.live.locomotion != "roller" || sitting {
            found.append(WristAction(.body, sitting ? "Stand up" : "Sit down", "seat", ["name": sitting ? "stand" : "sit"]))
        }
        if duck.live.light?.on == true {
            found.append(WristAction(.light, "Light off", "light", ["on": false], duringGames: true))
        }
        found += (settings?.lights ?? []).map {
            WristAction(.light, $0.titled, "light", ["on": true, "name": .string($0), "level": .number(duck.live.light?.level ?? 1)], duringGames: true)
        }
        if !duck.live.games.isEmpty {
            found.append(WristAction(.game, "End game", "play", ["on": false], duringGames: true))
        } else {
            found += games(duck)
        }
        return found
    }
    private static func games(_ duck: Duck) -> [WristAction] {
        DriveGame.all.filter { $0.canStart(on: duck) }.map { game in
            WristAction(.game, game.label, "play", ["name": .string(game.name.rawValue), "on": true, "alone": .bool(game.alone)],
                        question: game.walks && duck.isReal ? "\(duck.name) will walk without you until you end it. Is the floor clear, with no stairs or edges?" : nil,
                        duringGames: true)
        }
    }
}
