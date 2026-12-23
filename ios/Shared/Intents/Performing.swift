import AppIntents
import QuackKit

struct ExpressDuck: AppIntent {
    static let title: LocalizedStringResource = "Show a Duck Expression"
    static let description = IntentDescription("Makes the robot duck show a feeling with its head, its beak and a sound.",
                                              categoryName: "Perform", searchKeywords: ["emotion", "feeling", "react"])
    static let supportedModes: IntentModes = .background
    static let authenticationPolicy: IntentAuthenticationPolicy = .requiresAuthentication
    @Parameter(title: "Expression", description: "The feeling to show, from the duck's list", requestValueDialog: "Which expression?") var expression: ExpressionEntity
    @Parameter(title: "Duck", description: "Which duck. Leave it empty for the one last used.") var duck: DuckEntity?
    static var parameterSummary: some ParameterSummary { Summary("Make \(\.$duck) show \(\.$expression)") }
    func perform() async throws -> some IntentResult & ReturnsValue<String> & ProvidesDialog & ShowsSnippetIntent {
        let c = Catalog.saved(), meant = c.duck(duck?.id) { $0.expressions.contains(expression.id) }
        if c.withPosture.contains(expression.id), meant?.isReal != false {
            try await requestConfirmation(actionName: .continue, dialog: "\(expression.id.titled) also sits \(meant?.name ?? "the duck") down. Go on?")
        }
        let done = try await inWords { try await Remote.run([expression.id], duck: meant?.id) }
        let said = done.said("\(done.duck): \(expression.id.titled.lowercased()).")
        return .result(value: said, dialog: "\(said)", snippetIntent: NextSnippet(said: said, duck: done.duck, again: ActionEntity(.express, expression.id)))
    }
}

struct SoundDuck: AppIntent {
    static let title: LocalizedStringResource = "Play a Duck Sound"
    static let description = IntentDescription("Makes the robot duck play one of its own sounds.", categoryName: "Perform", searchKeywords: ["quack", "noise", "voice"])
    static let supportedModes: IntentModes = .background
    @Parameter(title: "Sound", description: "The sound to play, from the duck's list", requestValueDialog: "Which sound?") var sound: SoundEntity
    @Parameter(title: "Duck", description: "Which duck. Leave it empty for the one last used.") var duck: DuckEntity?
    static var parameterSummary: some ParameterSummary { Summary("Make \(\.$duck) play \(\.$sound)") }
    func perform() async throws -> some IntentResult & ReturnsValue<String> & ProvidesDialog & ShowsSnippetIntent {
        let done = try await inWords { try await Remote.run([sound.id], duck: duck?.id) }
        let said = done.said("\(done.duck): \(sound.id).")
        return .result(value: said, dialog: "\(said)", snippetIntent: NextSnippet(said: said, duck: done.duck, again: ActionEntity(.sound, sound.id)))
    }
}

struct RunMove: AppIntent {
    static let title: LocalizedStringResource = "Run a Duck Move"
    static let description = IntentDescription("Runs one of the moves the robot duck has learned, by its name.", categoryName: "Perform", searchKeywords: ["trick", "dance", "skill"])
    static let supportedModes: IntentModes = .background
    static let authenticationPolicy: IntentAuthenticationPolicy = .requiresAuthentication
    @Parameter(title: "Move", description: "The learned move to run, from the duck's list", requestValueDialog: "Which move?") var move: MoveEntity
    @Parameter(title: "Duck", description: "Which duck. Leave it empty for one that knows the move.") var duck: DuckEntity?
    static var parameterSummary: some ParameterSummary { Summary("Make \(\.$duck) do \(\.$move)") }
    func perform() async throws -> some IntentResult & ReturnsValue<String> & ProvidesDialog & ShowsSnippetIntent {
        let meant = Catalog.saved().duck(duck?.id) { $0.moves.contains { $0.name == move.id } }
        let known = meant?.moves.first { $0.name == move.id }, label = known?.label ?? move.id.titled
        let done = try await asking([move.id], meant) { sure in try await inWords { try await Remote.run([move.id], duck: meant?.id, sure: sure) } }
        let said = done.said("\(done.duck) did \(label).")
        return .result(value: said, dialog: "\(said)", snippetIntent: NextSnippet(said: said, duck: done.duck, again: known?.trusted == false ? nil : ActionEntity(.move, move.id)))
    }
}

struct LightDuck: AppIntent {
    static let title: LocalizedStringResource = "Set the Duck's Light"
    static let description = IntentDescription("Switches the light on the robot duck's face on or off, in a colour and brightness.", categoryName: "Perform", searchKeywords: ["lamp", "torch", "flashlight"])
    static let supportedModes: IntentModes = .background
    @Parameter(title: "On", description: "On, or off", default: true) var on: Bool
    @Parameter(title: "Colour", description: "The light's colour, from the duck's list. Leave it empty to keep the last one.") var color: LightColorEntity?
    @Parameter(title: "Brightness", description: "How bright, in percent from 1 to 100", default: 100, inclusiveRange: (1, 100)) var percent: Int
    @Parameter(title: "Duck", description: "Which duck. Leave it empty for the one last used.") var duck: DuckEntity?
    static var parameterSummary: some ParameterSummary {
        When(\.$on, .equalTo, true) { Summary("Light on \(\.$on) for \(\.$duck)") { \.$color; \.$percent } } otherwise: { Summary("Light on \(\.$on) for \(\.$duck)") }
    }
    func perform() async throws -> some IntentResult & ReturnsValue<String> & ProvidesDialog {
        var params: [String: JSON] = ["on": .bool(on)]
        if on { params["level"] = .number(Double(percent) / 100) }
        if on, let color { params["name"] = .string(color.id) }
        // "Light · red accepted" is for a screen, not for the ear.
        _ = try await inWords { [params] in try await Remote.act("light", params, duck: duck?.id) }
        let said = !on ? "The light is off." : color.map { "The light is \($0.id)." } ?? "The light is on."
        return .result(value: said, dialog: "\(said)")
    }
}

/// Several steps one after another, for Shortcuts and for requests with "and then".
struct ComboDuck: AppIntent {
    static let title: LocalizedStringResource = "Do Several Duck Steps"
    static let description = IntentDescription(
        "Makes the robot duck do two or more things one after another, in the order they were said. For one thing, use the action made for it.",
        categoryName: "Perform", searchKeywords: ["combo", "routine", "sequence", "then"])
    static let supportedModes: IntentModes = .background
    static let authenticationPolicy: IntentAuthenticationPolicy = .requiresAuthentication
    @Parameter(title: "Steps", description: "Short steps separated by commas, in English, each one like: walk forward 2 (seconds), turn left 90 degrees, look down, sit, stand, wait 1, or the name of an expression, sound or move of the duck.",
               requestValueDialog: "Which steps, one after another?")
    var steps: String
    @Parameter(title: "Duck", description: "Which duck. Leave it empty for the one last used.") var duck: DuckEntity?
    static var parameterSummary: some ParameterSummary { Summary("Make \(\.$duck) do \(\.$steps)") }
    func perform() async throws -> some IntentResult & ReturnsValue<String> & ProvidesDialog & ShowsSnippetIntent {
        let list = Steps.split(steps)
        guard !list.isEmpty else { throw QuackError.refused("Name at least one step, such as walk forward 2.") }
        let done = try await asking(list, Catalog.saved().duck(duck?.id)) { sure in
            try await inWords { try await patiently { try await Remote.run(list, duck: duck?.id, sure: sure, within: $0, progress: $1) } }
        }
        let said = done.said("\(done.duck): \(list.joined(separator: ", ")).")
        return .result(value: said, dialog: "\(said)", snippetIntent: NextSnippet(said: said, duck: done.duck))
    }
}
