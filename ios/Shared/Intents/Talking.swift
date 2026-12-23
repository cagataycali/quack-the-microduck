import AppIntents
import QuackKit

struct TellDuck: AppIntent {
    static let title: LocalizedStringResource = "Tell the Duck Something"
    static let description = IntentDescription(
        "Passes a request or question to the robot duck's own assistant in the person's words and returns its answer. The assistant can combine movements, remember things and look around, but it is slower. Use it only when no more specific action of this app fits.",
        categoryName: "Talk", searchKeywords: ["ask", "say", "chat", "order"])
    static let supportedModes: IntentModes = .background
    static let authenticationPolicy: IntentAuthenticationPolicy = .requiresAuthentication
    @Parameter(title: "Message", description: "The person's own words for the duck, complete and in their language, without the name of the app",
               inputOptions: .init(capitalizationType: .sentences, multiline: true), requestValueDialog: "What should I tell the duck?")
    var message: String
    @Parameter(title: "Duck", description: "Which duck. Leave it empty for the one last used.") var duck: DuckEntity?
    static var parameterSummary: some ParameterSummary { Summary("Tell \(\.$duck) \(\.$message)") }
    init() {}
    init(_ message: String) { self.message = message }
    func perform() async throws -> some IntentResult & ReturnsValue<String> & ProvidesDialog & ShowsSnippetIntent {
        let words = message.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !words.isEmpty else { throw $message.needsValueError("What should I tell the duck?") }
        let said = try await inWords { try await Remote.ask(words, duck: duck?.id, moving: true) }
        let answer = said.isEmpty ? "Done." : said
        return .result(value: answer, dialog: "\(answer)", snippetIntent: NextSnippet(said: answer, duck: Catalog.saved().duck(duck?.id)?.name ?? ""))
    }
}

struct AskWhatDuckSees: AppIntent {
    static let title: LocalizedStringResource = "Ask What the Duck Sees"
    static let description = IntentDescription(
        "Takes a picture with the robot duck's camera, shows it, and answers a question about it, such as what it sees, who is there or whether a door is open.",
        categoryName: "Talk", searchKeywords: ["camera", "see", "look", "picture", "photo"])
    static let supportedModes: IntentModes = .background
    // The camera shows somebody's home.
    static let authenticationPolicy: IntentAuthenticationPolicy = .requiresAuthentication
    @Parameter(title: "Question", description: "The question about the picture, in the person's own words", default: "What do you see? Answer in one or two short sentences.") var question: String
    @Parameter(title: "Duck", description: "Which duck. Leave it empty for the one last used.") var duck: DuckEntity?
    static var parameterSummary: some ParameterSummary { Summary("Ask \(\.$duck) \(\.$question)") }
    func perform() async throws -> some IntentResult & ReturnsValue<String> & ProvidesDialog & ShowsSnippetIntent {
        let sight = try await inWords { try await Remote.see(question, duck: duck?.id) }
        Album.save(sight.picture, of: sight.duck)
        return .result(value: sight.text, dialog: "\(sight.text)", snippetIntent: CameraSnippet(duck: sight.duck, name: sight.name, said: sight.text))
    }
}

struct CheckDucks: AppIntent {
    static let title: LocalizedStringResource = "Check the Ducks"
    static let description = IntentDescription("Tells how the robot ducks are now: online or not, mood, battery and what they are doing.",
                                              categoryName: "Status", searchKeywords: ["battery", "status", "how is", "charged"])
    static let supportedModes: IntentModes = .background
    @Parameter(title: "Duck", description: "Only this duck. Leave it empty for all of them.") var duck: DuckEntity?
    static var parameterSummary: some ParameterSummary { Summary("Check \(\.$duck)") }
    init() {}
    func perform() async throws -> some IntentResult & ReturnsValue<String> & ProvidesDialog & ShowsSnippetIntent {
        let glance = try await inWords { try await Glance.load(await Remote.api()) }
        glance.save()
        let birds = glance.birds.filter { duck == nil || $0.id == duck?.id }
        let said = birds.isEmpty ? "This dashboard has no ducks yet." : birds.map(\.sentence).joined(separator: " ")
        return .result(value: said, dialog: "\(said)", snippetIntent: StatusSnippet(duck: duck?.id))
    }
}

struct SwitchThinker: SetValueIntent {
    static let title: LocalizedStringResource = "Switch the Duck's Thinker"
    static let description = IntentDescription("Switches the Thinker on or off. While it is on, the robot duck looks around and acts by itself.",
                                              categoryName: "Talk", searchKeywords: ["think", "autonomous", "by itself"])
    static let supportedModes: IntentModes = .background
    static let authenticationPolicy: IntentAuthenticationPolicy = .requiresAuthentication
    @Parameter(title: "Thinker", description: "On, or off") var value: Bool
    @Parameter(title: "Duck", description: "Which duck. Leave it empty for the one last used.") var duck: DuckEntity?
    static var parameterSummary: some ParameterSummary { Summary("Switch the Thinker of \(\.$duck) \(\.$value)") }
    init() {}
    init(duck: DuckEntity?) { self.duck = duck }
    func perform() async throws -> some IntentResult & ReturnsValue<String> & ProvidesDialog {
        let now = try await inWords { try await Remote.thinker(value, duck: duck?.id) }
        if var glance = Glance.saved(), let i = glance.birds.firstIndex(where: { $0.name == now.duck }) { glance.birds[i].thinker = now.on; glance.save() }
        let said = "\(now.duck)'s Thinker is \(now.on ? "on" : "off")."
        return .result(value: said, dialog: "\(said)")
    }
}

/// The microphone needs the app in front, so this one opens it.
struct TalkWithDuck: AppIntent {
    static let title: LocalizedStringResource = "Talk with the Duck"
    static let description = IntentDescription("Opens Quack and starts a voice call with the robot duck, for a conversation.",
                                              categoryName: "Talk", searchKeywords: ["call", "voice", "conversation", "speak"])
    static let supportedModes: IntentModes = .foreground(.immediate)
    static let authenticationPolicy: IntentAuthenticationPolicy = .requiresAuthentication
    init() {}
    func perform() async throws -> some IntentResult {
        await AppDoor.call()
        return .result()
    }
}

enum QuackScreen: String, AppEnum {
    case duck, drive, map, talk, flock, live, agents, care, moves, runs, friends, settings, telemetry, call
    static let typeDisplayRepresentation: TypeDisplayRepresentation = "Screen"
    static let caseDisplayRepresentations: [Self: DisplayRepresentation] = [
        .duck: .init(title: "Duck", image: .init(systemName: "bird.fill")), .drive: .init(title: "Drive", image: .init(systemName: "gamecontroller.fill")),
        .map: .init(title: "Map", image: .init(systemName: "map.fill")), .talk: .init(title: "Talk", image: .init(systemName: "bubble.left.and.bubble.right.fill"), synonyms: ["Chat"]),
        .flock: .init(title: "Flock", image: .init(systemName: "square.grid.2x2.fill"), synonyms: ["All ducks"]),
        .live: .init(title: "Live session", image: .init(systemName: "eye.fill")), .agents: .init(title: "Agents and memory", image: .init(systemName: "brain")),
        .care: .init(title: "Care", image: .init(systemName: "cross.case.fill"), synonyms: ["Health"]), .moves: .init(title: "Moves", image: .init(systemName: "sparkles")),
        .runs: .init(title: "Runs", image: .init(systemName: "film")), .friends: .init(title: "Friends", image: .init(systemName: "person.2.fill")),
        .settings: .init(title: "Settings", image: .init(systemName: "gearshape.fill")), .telemetry: .init(title: "Telemetry", image: .init(systemName: "waveform.path.ecg")),
        .call: .init(title: "Voice call", image: .init(systemName: "phone.fill")),
    ]
}
struct OpenQuack: OpenIntent {
    static let title: LocalizedStringResource = "Open a Quack Screen"
    static let description = IntentDescription("Opens one screen of the Quack app, such as the map, the camera with the driving controls, or settings.", categoryName: "Open")
    static let supportedModes: IntentModes = .foreground(.immediate)
    @Parameter(title: "Screen", description: "The screen to open") var target: QuackScreen
    init() {}
    init(_ screen: QuackScreen) { target = screen }
    static var parameterSummary: some ParameterSummary { Summary("Open \(\.$target)") }
    func perform() async throws -> some IntentResult {
        await AppDoor.open(target)
        return .result()
    }
}

/// The way from an intent to the app's own screens. Intents that open the app always run inside it;
/// in the widgets and on the watch there is nothing behind the door.
@MainActor enum AppDoor {
    static func open(_ screen: QuackScreen, duck: String? = nil) {
        #if os(iOS) && !QUACK_EXTENSION
        let model = AppModel.shared
        if let duck { model.show(duck: duck) }
        if let screen = Screen(rawValue: screen.rawValue) { model.go(screen) }
        #endif
    }
    static func call() {
        #if os(iOS) && !QUACK_EXTENSION
        open(.call)
        if AppModel.shared.flock != nil, !AppModel.shared.voice.isOn { AppModel.shared.voice.start() }
        #endif
    }
    /// Waits until the app's own link is open, because only that one lasts after the intent.
    static func linked() async throws {
        #if os(iOS) && !QUACK_EXTENSION
        guard let flock = AppModel.shared.flock else { throw QuackError.refused("Pair Quack with your dashboard first.") }
        flock.start()
        let limit = ContinuousClock.now + .seconds(8)
        while flock.connection != .open || flock.about.isEmpty {
            if flock.connection == .signedOut { throw QuackError.signedOut }
            if ContinuousClock.now > limit { throw QuackError.unreachable }
            try await Task.sleep(for: .milliseconds(50))
        }
        #endif
    }
}
extension Glance.Bird {
    /// "Pip is fine: ready, battery 86 percent."
    var sentence: String {
        guard online else { return "\(name) is offline." }
        var parts = [!doing.isEmpty ? "\(name) is busy: \(doing.lowercased())" : warn ? "\(name): \(mood.lowercased())" : "\(name) is fine: \(mood.lowercased())"]
        if let battery { parts.append("battery \(battery) percent") }
        if thinker { parts.append("the Thinker is on") }
        return parts.joined(separator: ", ") + "."
    }
}
