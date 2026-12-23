import AppIntents
import QuackKit

struct SendDuck: AppIntent {
    static let title: LocalizedStringResource = "Send the Duck to a Place"
    static let description = IntentDescription("Makes the robot duck walk by itself to a named place on its own map of the home, around furniture.",
                                              categoryName: "Move", searchKeywords: ["go to", "walk to", "map", "room"])
    static let supportedModes: IntentModes = .background
    static let authenticationPolicy: IntentAuthenticationPolicy = .requiresAuthentication
    @Parameter(title: "Place", description: "The named place, from the duck's map", requestValueDialog: "Where should it go?") var place: PlaceEntity
    @Parameter(title: "Duck", description: "Which duck. Leave it empty for one that knows the place.") var duck: DuckEntity?
    static var parameterSummary: some ParameterSummary { Summary("Send \(\.$duck) to \(\.$place)") }
    func perform() async throws -> some IntentResult & ReturnsValue<String> & ProvidesDialog & ShowsSnippetIntent {
        let meant = Catalog.saved().duck(duck?.id) { $0.places.contains { $0.name == place.id } }
        guard let spot = meant?.places.first(where: { $0.name == place.id }) else {
            throw QuackError.refused("\(meant?.name ?? "The duck") has no place called \(place.id). Name places on the map in Quack.")
        }
        let asks = meant?.isReal != false
        if asks {
            try await requestConfirmation(actionName: .go, dialog: "\(meant?.name ?? "The duck") will walk to \(place.id) by itself. Is the floor clear, with no stairs or edges?")
        }
        let done = try await inWords { try await patiently { try await Remote.run([Steps.go(to: spot)], duck: meant?.id, sure: asks, within: $0, progress: $1) } }
        let said = done.said("\(done.duck) went to \(place.id).")
        return .result(value: said, dialog: "\(said)", snippetIntent: NextSnippet(said: said, duck: done.duck))
    }
}

enum GameChoice: String, AppEnum {
    case ball, laser, solo, theremin, follow
    static let typeDisplayRepresentation: TypeDisplayRepresentation = "Game"
    static let caseDisplayRepresentations: [Self: DisplayRepresentation] = [
        .ball: .init(title: "Play ball", subtitle: "Finds the ball and kicks it", image: .init(systemName: "soccerball"), synonyms: ["ball", "football", "soccer"]),
        .laser: .init(title: "Laser chase", subtitle: "Runs after a dot on the floor", image: .init(systemName: "scope"), synonyms: ["laser", "chase the dot"]),
        .solo: .init(title: "Wander", subtitle: "Roams, maps the room and naps", image: .init(systemName: "map"), synonyms: ["roam", "play by itself", "explore"]),
        .theremin: .init(title: "Theremin", subtitle: "Plays notes from your hand", image: .init(systemName: "hand.raised"), synonyms: ["music"]),
        .follow: .init(title: "Follow me", subtitle: "Walks after the person it sees", image: .init(systemName: "figure.walk"), synonyms: ["follow", "come with me"]),
    ]
    var game: DriveGame { DriveGame.all.first { $0.name.rawValue == rawValue }! }
}

/// A game ends when the phone that started it leaves, so this opens the app, which then holds the link.
struct PlayWithDuck: AppIntent {
    static let title: LocalizedStringResource = "Play a Game with the Duck"
    static let description = IntentDescription("Opens Quack and starts a game with the robot duck. It goes on until somebody ends it or leaves the app.",
                                              categoryName: "Play", searchKeywords: ["game", "ball", "laser", "follow", "wander"])
    static let supportedModes: IntentModes = .foreground(.immediate)
    static let authenticationPolicy: IntentAuthenticationPolicy = .requiresAuthentication
    @Parameter(title: "Game", description: "Which game to play", requestValueDialog: "Which game?") var game: GameChoice
    @Parameter(title: "Duck", description: "Which duck. Leave it empty for the one last used.") var duck: DuckEntity?
    static var parameterSummary: some ParameterSummary { Summary("Play \(\.$game) with \(\.$duck)") }
    func perform() async throws -> some IntentResult & ReturnsValue<String> & ProvidesDialog {
        let meant = Catalog.saved().duck(duck?.id)
        if game.game.real, meant?.isReal == false { throw QuackError.refused("Only a real duck can play \(game.game.label).") }
        await AppDoor.open(.drive, duck: meant?.id)
        if game.game.walks, meant?.isReal != false {
            try await requestConfirmation(actionName: .play, dialog: "\(meant?.name ?? "The duck") will walk without you until you end the game or leave Quack. Is the floor clear, with no stairs or edges?")
        }
        let said = try await inWords {
            try await AppDoor.linked()
            return try await Remote.act("play", ["name": .string(game.rawValue), "on": true, "alone": .bool(game.game.alone)], duck: meant?.id)
        }
        return .result(value: said, dialog: "\(said)")
    }
}

struct EndGame: AppIntent {
    static let title: LocalizedStringResource = "End the Duck's Game"
    static let description = IntentDescription("Ends the game the robot duck is playing. The controls stay on.", categoryName: "Play")
    static let supportedModes: IntentModes = .background
    @Parameter(title: "Duck", description: "Which duck. Leave it empty to end every game.") var duck: DuckEntity?
    static var parameterSummary: some ParameterSummary { Summary("End the game of \(\.$duck)") }
    @MainActor func perform() async throws -> some IntentResult & ReturnsValue<String> & ProvidesDialog {
        let said = try await inWords {
            // The watch has no live link; its phone ends the game.
            if Remote.phone != nil { return try await Remote.act("play", ["on": false], duck: duck?.id) }
            return try await Remote.with { flock in
                let playing = flock.ducks.filter { $0.live.online && !$0.live.games.isEmpty && (duck == nil || $0.id == duck?.id) }.map(\.id)
                guard !playing.isEmpty else { return "No duck is playing a game." }
                return try await flock.send("play", ["on": false], to: { _ in true }, ids: playing)
            }
        }
        return .result(value: said, dialog: "\(said)")
    }
}
