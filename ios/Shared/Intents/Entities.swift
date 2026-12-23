import AppIntents
import QuackKit

// Names that come from the dashboard. Every query reads the catalog in the App Group and never the network.
// Each query is a type of its own: two with the same name break the build of the metadata.

struct DuckEntity: AppEntity {
    static let typeDisplayRepresentation = TypeDisplayRepresentation(name: "Duck", numericFormat: "\(placeholder: .int) ducks")
    static let defaultQuery = DuckEntityQuery()
    let id: String
    @Property(title: "Name") var name: String
    @Property(title: "Mood") var mood: String
    @Property(title: "Battery") var battery: Int?
    @Property(title: "Online") var online: Bool
    @Property(title: "Real robot") var isReal: Bool
    init(_ duck: Catalog.Entry, bird: Glance.Bird?) {
        id = duck.id; name = duck.name; isReal = duck.isReal
        mood = bird?.mood ?? ""; battery = bird?.battery; online = bird?.online ?? false
    }
    var displayRepresentation: DisplayRepresentation {
        DisplayRepresentation(title: "\(name)", subtitle: isReal ? "Robot duck" : "Simulated duck", image: .init(systemName: "bird.fill"))
    }
    static func all() -> [DuckEntity] {
        let birds = Glance.saved()?.birds ?? []
        return Catalog.saved().ducks.map { duck in DuckEntity(duck, bird: birds.first { $0.id == duck.id }) }
    }
}
struct DuckEntityQuery: EnumerableEntityQuery, EntityStringQuery {
    func allEntities() async throws -> [DuckEntity] { DuckEntity.all() }
    func suggestedEntities() async throws -> [DuckEntity] { DuckEntity.all() }
    func entities(for identifiers: [String]) async throws -> [DuckEntity] { DuckEntity.all().filter { identifiers.contains($0.id) } }
    func entities(matching string: String) async throws -> [DuckEntity] { DuckEntity.all().filter { $0.name.localizedCaseInsensitiveContains(string) } }
    func defaultResult() async -> DuckEntity? { let all = DuckEntity.all(); return all.count == 1 ? all[0] : nil }
}

/// A name from one of the catalog's lists.
protocol NamedEntity: AppEntity where ID == String {
    init(id: String)
    static func names() -> [String]
}
/// The same query for every list of names. The concrete queries below give each its own type.
protocol NamedQuery: EnumerableEntityQuery, EntityStringQuery where Entity: NamedEntity {}
extension NamedQuery {
    func allEntities() async throws -> [Entity] { Entity.names().map(Entity.init(id:)) }
    func suggestedEntities() async throws -> [Entity] { Entity.names().map(Entity.init(id:)) }
    // A name that is gone from the list still opens in an old shortcut; the dashboard then says what is wrong.
    func entities(for identifiers: [String]) async throws -> [Entity] { identifiers.map(Entity.init(id:)) }
    func entities(matching string: String) async throws -> [Entity] {
        Entity.names().filter { $0.titled.localizedCaseInsensitiveContains(string) || string.localizedCaseInsensitiveContains($0.titled) }.map(Entity.init(id:))
    }
}

struct ExpressionEntity: NamedEntity {
    static let typeDisplayRepresentation = TypeDisplayRepresentation(name: "Expression")
    static let defaultQuery = ExpressionQuery()
    let id: String
    var displayRepresentation: DisplayRepresentation { DisplayRepresentation(title: "\(id.titled)", image: .init(systemName: "face.smiling")) }
    static func names() -> [String] { Catalog.saved().expressions }
}
struct ExpressionQuery: NamedQuery { typealias Entity = ExpressionEntity }

struct SoundEntity: NamedEntity {
    static let typeDisplayRepresentation = TypeDisplayRepresentation(name: "Sound")
    static let defaultQuery = SoundQuery()
    let id: String
    var displayRepresentation: DisplayRepresentation { DisplayRepresentation(title: "\(id.titled)", image: .init(systemName: "speaker.wave.2.fill")) }
    static func names() -> [String] { Catalog.saved().sounds }
}
struct SoundQuery: NamedQuery { typealias Entity = SoundEntity }

struct LightColorEntity: NamedEntity {
    static let typeDisplayRepresentation = TypeDisplayRepresentation(name: "Light colour")
    static let defaultQuery = LightColorQuery()
    let id: String
    var displayRepresentation: DisplayRepresentation { DisplayRepresentation(title: "\(id.titled)", image: .init(systemName: "lightbulb.fill")) }
    static func names() -> [String] { Catalog.saved().lights }
}
struct LightColorQuery: NamedQuery { typealias Entity = LightColorEntity }

struct PlaceEntity: NamedEntity {
    static let typeDisplayRepresentation = TypeDisplayRepresentation(name: "Place")
    static let defaultQuery = PlaceQuery()
    let id: String
    var displayRepresentation: DisplayRepresentation { DisplayRepresentation(title: "\(id)", subtitle: "On the duck's map", image: .init(systemName: "mappin")) }
    static func names() -> [String] { Catalog.saved().places.map(\.name) }
}
struct PlaceQuery: NamedQuery { typealias Entity = PlaceEntity }

struct MoveEntity: NamedEntity {
    static let typeDisplayRepresentation = TypeDisplayRepresentation(name: "Move")
    static let defaultQuery = MoveQuery()
    let id: String
    var move: Move? { Catalog.saved().moves.first { $0.name == id } }
    var displayRepresentation: DisplayRepresentation {
        let move = move
        return DisplayRepresentation(title: "\(move?.label ?? id.titled)", subtitle: "\(move?.about ?? "")", image: .init(systemName: "sparkles"))
    }
    static func names() -> [String] { Catalog.saved().moves.map(\.name) }
}
struct MoveQuery: NamedQuery {
    typealias Entity = MoveEntity
    func entities(matching string: String) async throws -> [MoveEntity] {
        Catalog.saved().moves.filter { $0.label.localizedCaseInsensitiveContains(string) || $0.about.localizedCaseInsensitiveContains(string) }.map { MoveEntity(id: $0.name) }
    }
}
