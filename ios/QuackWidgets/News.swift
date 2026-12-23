import QuackKit
import WidgetKit

/// Where the widgets get their news: the dashboard when it answers, else what was known last, with its true age.
enum News {
    static func load() async -> Glance? {
        guard let api = try? await Remote.api() else { return nil }
        let old = Glance.saved()
        // Several widgets are redrawn together; one question is enough for all of them.
        if let old, Date.now.timeIntervalSince(old.date) < 20 { return old }
        guard let new = try? await Glance.load(api), !new.birds.isEmpty || old == nil else { return old }
        // Forgotten while the question was under way: nothing of that dashboard may be kept.
        guard Vault.load()?.url == api.dashboard.url else { return nil }
        new.save()
        return new
    }
    /// The wanted duck, else the one last shown in the app.
    static func bird(_ wanted: String?, in glance: Glance?) -> Glance.Bird? {
        guard let birds = glance?.birds else { return nil }
        if let wanted { return birds.first { $0.id == wanted } }
        return birds.first { $0.id == Vault.defaults.string(forKey: "lastDuck") } ?? birds.first
    }
    /// One entry for each moment the age reads differently, and a new question in a quarter of an hour.
    static func timeline<E: TimelineEntry>(_ entry: (Date) -> E) -> Timeline<E> {
        Timeline(entries: Age.moments(from: .now).map(entry), policy: .after(.now + 900))
    }
    /// What the widget gallery shows to somebody who has not paired yet.
    static let example: Glance = {
        var pip = Duck(about: About(id: "example", name: "Pip", color: .sky))
        pip.live.online = true
        var bird = Glance.Bird(pip); bird.battery = 86; bird.mood = "Ready"; bird.warn = false
        return Glance(dashboard: "Quack", birds: [bird])
    }()
}
