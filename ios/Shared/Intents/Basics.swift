import AppIntents
import QuackKit

// How every intent of Quack is made:
// - `title` and `description` are what Siri AI chooses by, so they say what the duck does and what to say.
// - The answer is what the dashboard said, spoken and as a value for Shortcuts.
// - A person may be in another room. What moves the duck asks for an unlocked phone; Stop never does.

/// Stops every duck at once. Works from Siri, widgets, Control Center, the Action button and the watch.
struct StopDucks: AppIntent {
    static let title: LocalizedStringResource = "Stop All Ducks"
    static let description = IntentDescription(
        "Ends what the robot ducks do: walking, trips, games and combinations. A single move that already runs plays to its end, and the motors stay on. Use it for stop, halt, freeze, wait or enough.",
        categoryName: "Control", searchKeywords: ["halt", "freeze", "emergency"])
    static let supportedModes: IntentModes = .background
    static let authenticationPolicy: IntentAuthenticationPolicy = .alwaysAllowed
    @Parameter(title: "Duck", description: "Only this duck. Leave it empty to stop every duck.") var duck: DuckEntity?
    init() {}
    init(_ duck: DuckEntity?) { self.duck = duck }
    static var parameterSummary: some ParameterSummary { Summary("Stop \(\.$duck)") }
    func perform() async throws -> some IntentResult & ReturnsValue<String> & ProvidesDialog {
        let said = try await inWords { try await Remote.stop(duck?.id) }
        return .result(value: said, dialog: IntentDialog(full: "\(said)", supporting: "Stopped"))
    }
}

extension QuackError: @retroactive CustomLocalizedStringResourceConvertible {
    /// Without this Siri says only that something went wrong.
    public var localizedStringResource: LocalizedStringResource { "\(errorDescription ?? "")" }
}
/// Makes sure that whatever goes wrong inside is said in words.
func inWords<T>(_ job: () async throws -> T) async throws -> T {
    do { return try await job() } catch let error as QuackError { throw error } catch let question as Steps.Question { throw question } catch is CancellationError { throw CancellationError() } catch {
        throw QuackError.refused(error.localizedDescription)
    }
}
extension AppIntent {
    /// Runs steps that may need a yes first, because a real duck would go somewhere by itself or may fall. `duck` is what
    /// the catalog knows; the live duck is looked at too. A widget's button cannot ask, so there nothing happens.
    func asking(_ steps: [String], _ duck: Catalog.Entry?, _ run: (_ sure: Bool) async throws -> Errand) async throws -> Errand {
        func ask(_ q: Steps.Question) async throws { try await requestConfirmation(actionName: .go, dialog: "\(q.text) \(q.title)") }
        if let duck, let question = Steps.question(before: steps, on: duck) { try await ask(question); return try await run(true) }
        do { return try await run(false) } catch let question as Steps.Question { try await ask(question); return try await run(true) }
    }
}
extension Errand {
    /// The dashboard's own words when it had any; else what was done.
    func said(_ done: String) -> String { text.isEmpty ? done : text.hasSuffix(".") ? text : text + "." }
}
