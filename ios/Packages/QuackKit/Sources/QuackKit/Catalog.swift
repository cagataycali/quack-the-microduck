import Foundation

/// What each duck can do, kept in the App Group. Siri, Shortcuts and the widgets offer names from here, because a
/// question to the network while Siri fills in a sentence is too slow. The app writes it whenever something changes.
public struct Catalog: Codable, Hashable, Sendable {
    public struct Entry: Codable, Hashable, Sendable, Identifiable {
        public var id, name: String
        public var color: Shell
        public var isReal, canSit: Bool
        public var expressions: [String]
        public var moves: [Move]
        public var places: [Place]
        public init(_ duck: Duck, places: [Place] = []) {
            id = duck.id; name = duck.name; color = duck.color; isReal = duck.isReal; canSit = duck.live.seat != nil
            expressions = duck.expressions; moves = duck.moves; self.places = places
        }
    }
    public var ducks: [Entry]
    public var sounds, lights: [String]
    /// Expressions that also sit the duck down.
    public var withPosture: [String]
    /// Metres a second.
    public var speed: Double
    /// What the person pinned on the Drive screen, as "kind:step". Nil in a catalog of an older version.
    public var liked: [String]?
    public init(ducks: [Entry] = [], sounds: [String] = [], lights: [String] = [], withPosture: [String] = [], speed: Double = Reach.usual.speed) {
        self.ducks = ducks; self.sounds = sounds; self.lights = lights; self.withPosture = withPosture; self.speed = speed
    }

    static let key = "catalog"
    public static func saved() -> Catalog { Vault.defaults.data(forKey: key).flatMap { try? JSONDecoder().decode(Catalog.self, from: $0) } ?? Catalog() }
    public func save() { if let data = try? JSONEncoder().encode(self) { Vault.defaults.set(data, forKey: Catalog.key) } }
    public static func clear() { Vault.defaults.removeObject(forKey: key) }

    /// Without the descriptions, for the watch: it all travels in one message of at most 64 KB, together with the key, and
    /// one that is too big would leave the watch without its key.
    public var light: Catalog {
        var c = self
        for d in c.ducks.indices { for m in c.ducks[d].moves.indices { c.ducks[d].moves[m].about = ""; c.ducks[d].moves[m].source = "" } }
        return c
    }

    // MARK: Everything the flock knows, each name once

    public var expressions: [String] { once(ducks.flatMap(\.expressions)) { $0 } }
    public var moves: [Move] { once(ducks.flatMap(\.moves), by: \.name) }
    public var places: [Place] { once(ducks.flatMap(\.places), by: \.name) }
    private func once<T>(_ all: [T], by name: (T) -> String) -> [T] {
        var seen = Set<String>()
        return all.filter { seen.insert(name($0)).inserted }
    }

    /// The duck that is meant: the wanted one, else the one last shown in the app if it `can`, else the first that can.
    public func duck(_ wanted: String?, last: String? = Vault.defaults.string(forKey: "lastDuck"), can: (Entry) -> Bool = { _ in true }) -> Entry? {
        if let wanted { return ducks.first { $0.id == wanted } }
        return ducks.first { $0.id == last && can($0) } ?? ducks.first(where: can)
    }
}
