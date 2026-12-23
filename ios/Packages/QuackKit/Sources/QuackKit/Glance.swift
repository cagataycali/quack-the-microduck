import Foundation

/// The flock as widgets, complications and the watch show it: small, and good enough when nothing can be loaded.
public struct Glance: Codable, Hashable, Sendable {
    public struct Bird: Codable, Hashable, Sendable, Identifiable {
        public var id, name: String
        public var color: Shell
        public var isReal, online: Bool
        public var battery: Int?
        public var mood: String
        public var warn: Bool
        /// Plays something now, or a game runs.
        public var doing: String
        public var thinker, call: Bool
        public init(_ duck: Duck, thinker: Bool = false, call: Bool = false) {
            id = duck.id; name = duck.name; color = duck.color; isReal = duck.isReal; online = duck.live.online
            battery = duck.battery; (mood, warn) = duck.mood
            doing = duck.performing.isEmpty ? (duck.live.games.first?.rawValue.titled ?? "") : duck.performing
            self.thinker = thinker; self.call = call
        }
    }
    public var dashboard: String
    public var date: Date
    public var birds: [Bird]
    public init(dashboard: String, date: Date = .now, birds: [Bird]) { self.dashboard = dashboard; self.date = date; self.birds = birds }

    static let key = "glance"
    public static func saved() -> Glance? { Vault.defaults.data(forKey: key).flatMap { try? JSONDecoder().decode(Glance.self, from: $0) } }
    public func save() { if let data = try? JSONEncoder().encode(self) { Vault.defaults.set(data, forKey: Glance.key) } }
    public static func clear() { Vault.defaults.removeObject(forKey: key) }

    /// Asks the dashboard now, over plain HTTP, so it also works on the watch and in a widget.
    public static func load(_ api: API) async throws -> Glance {
        async let agents = try? api.agents()
        var birds: [Bird] = []
        let info = await agents
        for record in try await api.duckRecords() {
            guard let duck = try? await api.state(record.id) else { continue }
            birds.append(Bird(duck, thinker: info?.thinkers[record.id]?.on ?? false,
                              call: info?.voice.devices.first { $0.slug == record.id }?.active ?? false))
        }
        return Glance(dashboard: api.dashboard.dashboard, birds: birds)
    }
}
