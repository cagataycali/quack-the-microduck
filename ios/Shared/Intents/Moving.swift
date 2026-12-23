import AppIntents
import QuackKit

// Walking, turning, looking and sitting. The raw values are the dashboard's own words for a direction.

enum WalkWay: String, AppEnum {
    case forward, backward, left, right
    static let typeDisplayRepresentation: TypeDisplayRepresentation = "Walking direction"
    static let caseDisplayRepresentations: [Self: DisplayRepresentation] = [
        .forward: .init(title: "forward", image: .init(systemName: "arrow.up"), synonyms: ["ahead", "straight", "forwards", "straight ahead"]),
        .backward: .init(title: "backward", image: .init(systemName: "arrow.down"), synonyms: ["back", "backwards"]),
        .left: .init(title: "left", image: .init(systemName: "arrow.left"), synonyms: ["to the left"]),
        .right: .init(title: "right", image: .init(systemName: "arrow.right"), synonyms: ["to the right"]),
    ]
}
enum TurnWay: String, AppEnum {
    case left, right, around
    static let typeDisplayRepresentation: TypeDisplayRepresentation = "Turning direction"
    static let caseDisplayRepresentations: [Self: DisplayRepresentation] = [
        .left: .init(title: "left", image: .init(systemName: "arrow.turn.up.left"), synonyms: ["to the left"]),
        .right: .init(title: "right", image: .init(systemName: "arrow.turn.up.right"), synonyms: ["to the right"]),
        .around: .init(title: "around", image: .init(systemName: "arrow.uturn.left"), synonyms: ["back", "round"]),
    ]
}
enum LookWay: String, AppEnum {
    case up, down, left, right, ahead
    static let typeDisplayRepresentation: TypeDisplayRepresentation = "Looking direction"
    static let caseDisplayRepresentations: [Self: DisplayRepresentation] = [
        .up: .init(title: "up", image: .init(systemName: "arrow.up"), synonyms: ["at the ceiling", "at me"]),
        .down: .init(title: "down", image: .init(systemName: "arrow.down"), synonyms: ["at the floor", "at the ground"]),
        .left: .init(title: "left", image: .init(systemName: "arrow.left"), synonyms: ["to the left"]),
        .right: .init(title: "right", image: .init(systemName: "arrow.right"), synonyms: ["to the right"]),
        .ahead: .init(title: "ahead", image: .init(systemName: "eye"), synonyms: ["forward", "straight", "straight ahead"]),
    ]
}
enum Posture: String, AppEnum {
    case sit, stand
    static let typeDisplayRepresentation: TypeDisplayRepresentation = "Posture"
    static let caseDisplayRepresentations: [Self: DisplayRepresentation] = [
        .sit: .init(title: "sit", image: .init(systemName: "arrow.down.to.line"), synonyms: ["sit down", "take a seat"]),
        .stand: .init(title: "stand", image: .init(systemName: "arrow.up.to.line"), synonyms: ["stand up", "get up"]),
    ]
}

struct WalkDuck: AppIntent {
    static let title: LocalizedStringResource = "Walk the Duck"
    static let description = IntentDescription(
        "Makes the robot duck walk in one direction for a short distance or time. Then it stops by itself. For a named place in the home, use the action that sends the duck to a place.",
        categoryName: "Move", searchKeywords: ["go", "step", "come", "move"])
    static let supportedModes: IntentModes = .background
    static let authenticationPolicy: IntentAuthenticationPolicy = .requiresAuthentication
    @Parameter(title: "Direction", description: "Where to walk, seen from the duck", default: .forward) var way: WalkWay
    @Parameter(title: "Metres", description: "How far to walk, in metres, from 0.1 to 4. Leave it empty when no distance was given.", inclusiveRange: (0.1, 4))
    var metres: Double?
    @Parameter(title: "Seconds", description: "How long to walk, in seconds, from 0.5 to 10. Only when a time was given and no distance.", inclusiveRange: (0.5, 10))
    var seconds: Double?
    @Parameter(title: "Duck", description: "Which duck. Leave it empty for the one last used.") var duck: DuckEntity?
    static var parameterSummary: some ParameterSummary {
        Summary("Walk \(\.$duck) \(\.$way)") { \.$metres; \.$seconds }
    }
    init() {}
    init(_ way: WalkWay, metres: Double? = nil, seconds: Double? = nil) { self.way = way; self.metres = metres; self.seconds = seconds }
    func perform() async throws -> some IntentResult & ReturnsValue<String> & ProvidesDialog & ShowsSnippetIntent {
        let speed = Catalog.saved().speed, most = Steps.reach(way.rawValue, speed: speed)
        let done = try await inWords { try await Remote.run([Steps.walk(way.rawValue, seconds: seconds, metres: metres, speed: speed)], duck: duck?.id) }
        var said = done.said("\(done.duck) walked \(way.rawValue).")
        if let metres, metres > most, done.finished {
            said += " " + "It walks at most \(most.formatted(.number.precision(.fractionLength(0...1)))) metres at a time."
        }
        return .result(value: said, dialog: "\(said)", snippetIntent: NextSnippet(said: said, duck: done.duck))
    }
}

struct TurnDuck: AppIntent {
    static let title: LocalizedStringResource = "Turn the Duck"
    static let description = IntentDescription("Turns the whole robot duck on the spot, to the left, to the right or around. To move only its head, use the action that makes it look.",
                                              categoryName: "Move", searchKeywords: ["rotate", "spin"])
    static let supportedModes: IntentModes = .background
    static let authenticationPolicy: IntentAuthenticationPolicy = .requiresAuthentication
    @Parameter(title: "Direction", description: "Which way to turn", default: .left) var way: TurnWay
    @Parameter(title: "Degrees", description: "How far to turn, in degrees, from 10 to 360. Leave it empty when no angle was given.", inclusiveRange: (10, 360))
    var degrees: Double?
    @Parameter(title: "Duck", description: "Which duck. Leave it empty for the one last used.") var duck: DuckEntity?
    static var parameterSummary: some ParameterSummary { Summary("Turn \(\.$duck) \(\.$way)") { \.$degrees } }
    init() {}
    init(_ way: TurnWay, degrees: Double? = nil) { self.way = way; self.degrees = degrees }
    func perform() async throws -> some IntentResult & ReturnsValue<String> & ProvidesDialog & ShowsSnippetIntent {
        let step = way == .around ? Steps.turn("left", degrees: 180) : Steps.turn(way.rawValue, degrees: degrees)
        let done = try await inWords { try await Remote.run([step], duck: duck?.id) }
        let said = done.said("\(done.duck) turned \(way.rawValue).")
        return .result(value: said, dialog: "\(said)", snippetIntent: NextSnippet(said: said, duck: done.duck))
    }
}

struct LookDuck: AppIntent {
    static let title: LocalizedStringResource = "Turn the Duck's Head"
    static let description = IntentDescription("Points the robot duck's head up, down, left, right or straight ahead. Its feet stay where they are.",
                                              categoryName: "Move", searchKeywords: ["look", "head", "face"])
    static let supportedModes: IntentModes = .background
    @Parameter(title: "Direction", description: "Where to look", requestValueDialog: "Where should it look?") var way: LookWay
    @Parameter(title: "Degrees", description: "How far to turn the head, in degrees. Leave it empty when no angle was given.", inclusiveRange: (1, 170))
    var degrees: Double?
    @Parameter(title: "Duck", description: "Which duck. Leave it empty for the one last used.") var duck: DuckEntity?
    static var parameterSummary: some ParameterSummary { Summary("Make \(\.$duck) look \(\.$way)") { \.$degrees } }
    init() {}
    init(_ way: LookWay) { self.way = way }
    func perform() async throws -> some IntentResult & ReturnsValue<String> & ProvidesDialog & ShowsSnippetIntent {
        let done = try await inWords { try await Remote.run([Steps.look(way.rawValue, degrees: degrees)], duck: duck?.id) }
        let said = done.said("\(done.duck) looks \(way.rawValue).")
        return .result(value: said, dialog: "\(said)", snippetIntent: NextSnippet(said: said, duck: done.duck))
    }
}

struct SeatDuck: AppIntent {
    static let title: LocalizedStringResource = "Sit or Stand the Duck"
    static let description = IntentDescription("Makes the robot duck sit down or stand up.", categoryName: "Move", searchKeywords: ["sit", "stand", "rest", "get up"])
    static let supportedModes: IntentModes = .background
    static let authenticationPolicy: IntentAuthenticationPolicy = .requiresAuthentication
    @Parameter(title: "Posture", description: "Sit down or stand up", requestValueDialog: "Sit or stand?") var posture: Posture
    @Parameter(title: "Duck", description: "Which duck. Leave it empty for the one last used.") var duck: DuckEntity?
    static var parameterSummary: some ParameterSummary { Summary("Make \(\.$duck) \(\.$posture)") }
    init() {}
    init(_ posture: Posture) { self.posture = posture }
    func perform() async throws -> some IntentResult & ReturnsValue<String> & ProvidesDialog & ShowsSnippetIntent {
        let done = try await inWords { try await Remote.run([posture.rawValue], duck: duck?.id) }
        let said = done.said(posture == .sit ? "\(done.duck) sits." : "\(done.duck) stands.")
        return .result(value: said, dialog: "\(said)", snippetIntent: NextSnippet(said: said, duck: done.duck))
    }
}
