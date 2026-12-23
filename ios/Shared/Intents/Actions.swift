import AppIntents
import QuackKit

/// Any one thing the duck can do, for "Make Quack …" and for the buttons people choose in widgets and controls.
/// The id is the kind and the step in the dashboard's words, such as "sound:chirp" or "step:turn left 90 degrees".
struct ActionEntity: NamedEntity {
    enum Kind: String { case step, express, sound, move }
    static let typeDisplayRepresentation = TypeDisplayRepresentation(name: "Action")
    static let defaultQuery = ActionQuery()
    let id: String
    init(id: String) { self.id = id }
    init(_ kind: Kind, _ name: String) { id = kind.rawValue + ":" + name }

    var kind: Kind { Kind(rawValue: String(id.prefix { $0 != ":" })) ?? .step }
    var step: String { String(id.drop { $0 != ":" }.dropFirst()) }
    var label: String {
        switch kind {
        case .move: Catalog.saved().moves.first { $0.name == step }?.label ?? step.titled
        case .step: Self.basics.first { $0.step == step }?.label ?? step.titled
        default: step.titled
        }
    }
    var symbol: String {
        switch kind {
        case .express: "face.smiling"
        case .sound: "speaker.wave.2.fill"
        case .move: "sparkles"
        case .step: Self.basics.first { $0.step == step }?.symbol ?? "bird.fill"
        }
    }
    var displayRepresentation: DisplayRepresentation { DisplayRepresentation(title: "\(label)", image: .init(systemName: symbol)) }

    /// Ways every duck can move, in the dashboard's words.
    static let basics: [(step: String, label: String, symbol: String)] = [
        ("sit", "Sit down", "arrow.down.to.line"), ("stand", "Stand up", "arrow.up.to.line"),
        ("turn left 90 degrees", "Turn left", "arrow.turn.up.left"), ("turn right 90 degrees", "Turn right", "arrow.turn.up.right"),
        ("turn left 180 degrees", "Turn around", "arrow.uturn.left"),
        ("look left", "Look left", "arrow.left"), ("look right", "Look right", "arrow.right"), ("look up", "Look up", "arrow.up"),
        ("look down", "Look down", "arrow.down"), ("look ahead", "Look ahead", "eye.fill"),
    ]
    /// Moves that fell in their rehearsal and expressions that sit down ask first, which a button cannot. They are left out.
    static func names() -> [String] {
        let c = Catalog.saved()
        guard !c.ducks.isEmpty else { return [] }
        let steps = basics.map(\.step).filter { !["sit", "stand"].contains($0) || c.ducks.contains(where: \.canSit) }
        return c.expressions.filter { !c.withPosture.contains($0) }.map { ActionEntity(.express, $0).id }
            + c.moves.filter(\.trusted).map { ActionEntity(.move, $0.name).id }
            + c.sounds.map { ActionEntity(.sound, $0).id } + steps.map { ActionEntity(.step, $0).id }
    }
    /// What a button does until the person chooses: what they pinned in the app, else something to hear and something small
    /// to see. The first expression in the alphabet is an angry one, so an expression is not a good guess.
    static func usual(_ place: Int) -> ActionEntity? {
        let c = Catalog.saved(), can = Set(names()), liked = (c.liked ?? []).filter(can.contains)
        if liked.indices.contains(place) { return ActionEntity(id: liked[place]) }
        let calm = (c.sounds.first.map { [ActionEntity(.sound, $0)] } ?? []) + (c.ducks.isEmpty ? [] : [ActionEntity(.step, "look up"), ActionEntity(.step, "look ahead")])
        return calm.filter { !liked.contains($0.id) }.dropFirst(place - liked.count).first
    }
}
struct ActionQuery: NamedQuery {
    typealias Entity = ActionEntity
    func entities(matching string: String) async throws -> [ActionEntity] {
        ActionEntity.names().map(ActionEntity.init(id:)).filter { $0.label.localizedCaseInsensitiveContains(string) || string.localizedCaseInsensitiveContains($0.label) }
    }
}

/// Runs one action. Siri phrases, widget buttons and controls all use it.
struct DoAction: AppIntent {
    static let title: LocalizedStringResource = "Make the Duck Do Something"
    static let description = IntentDescription("Plays one expression, move or sound, or turns, looks, sits or stands.", categoryName: "Perform")
    static let supportedModes: IntentModes = .background
    static let authenticationPolicy: IntentAuthenticationPolicy = .requiresAuthentication
    @Parameter(title: "Action", description: "What the duck does", requestValueDialog: "What should the duck do?") var action: ActionEntity
    @Parameter(title: "Duck", description: "Which duck. Leave it empty for the one last used.") var duck: DuckEntity?
    init() {}
    init(_ action: ActionEntity, duck: String?) { self.action = action; self.duck = DuckEntity.all().first { $0.id == duck } }
    static var parameterSummary: some ParameterSummary { Summary("Make \(\.$duck) do \(\.$action)") }
    func perform() async throws -> some IntentResult & ReturnsValue<String> & ProvidesDialog & ShowsSnippetIntent {
        let id = duck?.id ?? meant(action)
        let done = try await asking([action.step], Catalog.saved().duck(id)) { sure in try await inWords { try await Remote.run([action.step], duck: id, sure: sure) } }
        let said = done.said("\(done.duck): \(action.label.lowercased()).")
        return .result(value: said, dialog: "\(said)", snippetIntent: NextSnippet(said: said, duck: done.duck, again: action))
    }
    private func meant(_ action: ActionEntity) -> String? {
        action.kind == .move ? Catalog.saved().duck(nil) { $0.moves.contains { $0.name == action.step } }?.id : nil
    }
}
