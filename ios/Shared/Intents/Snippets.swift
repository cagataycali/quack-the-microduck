import AppIntents
import QuackKit
import SwiftUI

// The cards under Siri's answers. The system asks for a card again after each button, so what it shows is read
// from the App Group every time, and `perform` changes nothing.

/// What just happened, for the card that asks what is next.
struct Moment: Codable {
    var said, duck: String
    var again: String?
    static var last: Moment? {
        get { Vault.defaults.data(forKey: "moment").flatMap { try? JSONDecoder().decode(Moment.self, from: $0) } }
        set { Vault.defaults.set(try? JSONEncoder().encode(newValue), forKey: "moment") }
    }
}
struct NextSnippet: SnippetIntent {
    static let title: LocalizedStringResource = "What Next"
    static let isDiscoverable = false
    init() {}
    init(said: String, duck: String, again: ActionEntity? = nil) { Moment.last = Moment(said: said, duck: duck, again: again?.id) }
    func perform() async throws -> some IntentResult & ShowsSnippetView {
        let moment = Moment.last
        return .result(view: NextCard(moment: moment ?? Moment(said: "", duck: ""), bird: Glance.saved()?.birds.first { $0.name == moment?.duck }))
    }
}
struct StatusSnippet: SnippetIntent {
    static let title: LocalizedStringResource = "Duck Status"
    static let isDiscoverable = false
    @Parameter(title: "Duck") var duck: String?
    init() {}
    init(duck: String?) { self.duck = duck }
    func perform() async throws -> some IntentResult & ShowsSnippetView {
        let glance = Glance.saved()
        return .result(view: StatusCard(birds: (glance?.birds ?? []).filter { duck == nil || $0.id == duck }, date: glance?.date ?? .now))
    }
}
struct CameraSnippet: SnippetIntent {
    static let title: LocalizedStringResource = "Duck Camera"
    static let isDiscoverable = false
    @Parameter(title: "Duck") var duck: String
    @Parameter(title: "Name") var name: String
    @Parameter(title: "Answer") var said: String
    init() {}
    init(duck: String, name: String, said: String) { self.duck = duck; self.name = name; self.said = said }
    func perform() async throws -> some IntentResult & ShowsSnippetView {
        // The answer belongs to the picture it was given about, not to a newer one.
        let date = Album.date(of: duck), asked = Vault.defaults.object(forKey: "looked") as? Date
        let newer = asked.map { a in date.map { $0.timeIntervalSince(a) > -1 } ?? false } ?? false
        return .result(view: CameraCard(duck: duck, name: name, said: newer ? "" : said, picture: Album.image(of: duck), date: date))
    }
}
/// The camera card's button: a new picture, without asking the agent about it.
struct LookAgain: AppIntent {
    static let title: LocalizedStringResource = "Take Another Look"
    static let isDiscoverable = false
    static let supportedModes: IntentModes = .background
    static let authenticationPolicy: IntentAuthenticationPolicy = .requiresAuthentication
    @Parameter(title: "Duck") var duck: String
    init() {}
    init(duck: String) { self.duck = duck }
    func perform() async throws -> some IntentResult {
        let picture = try await inWords { try await Remote.api().snapshot(duck) }
        Album.save(picture, of: duck)
        Vault.defaults.set(Date.now, forKey: "looked")
        CameraSnippet.reload()
        return .result()
    }
}
