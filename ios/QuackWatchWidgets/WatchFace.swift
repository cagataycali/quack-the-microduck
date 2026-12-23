import AppIntents
import QuackKit
import SwiftUI
import WidgetKit

/// Which duck a complication shows. Each duck is offered by name when a watch face is made.
struct WatchFaceDuck: WidgetConfigurationIntent {
    static let title: LocalizedStringResource = "Duck on the Watch Face"
    static let isDiscoverable = false
    /// Its id and not a `DuckEntity`: a face keeps its duck even while the list of ducks is empty.
    @Parameter(title: "Duck") var duck: String?
    init() {}
    init(duck: String?) { self.duck = duck }
}

struct WatchFaceProvider: AppIntentTimelineProvider {
    func placeholder(in context: Context) -> WatchFaceEntry { WatchFaceEntry(date: .now, bird: .sample, seen: .now) }
    func snapshot(for choice: WatchFaceDuck, in context: Context) async -> WatchFaceEntry {
        let entry = entry(Glance.saved(), choice)
        return entry.bird == nil && context.isPreview ? placeholder(in: context) : entry
    }
    func timeline(for choice: WatchFaceDuck, in context: Context) async -> Timeline<WatchFaceEntry> {
        let glance = await now()
        var entries = [entry(glance, choice)]
        // Nothing may wake this widget for hours. Then the face says so instead of showing an old number as new.
        if let seen = glance?.date, seen.timeIntervalSinceNow > -3 * 3600 {
            var late = entries[0]
            late.date = seen + 3 * 3600 + 1
            entries.append(late)
        }
        return Timeline(entries: entries, policy: .after(.now + 1200))
    }
    func recommendations() -> [AppIntentRecommendation<WatchFaceDuck>] {
        let birds = Glance.saved()?.birds ?? []
        // `Text(verbatim:)`: WidgetKit ends the extension when a description has a value filled in.
        let last = AppIntentRecommendation(intent: WatchFaceDuck(), description: birds.count == 1 ? Text(verbatim: birds[0].name) : Text("The duck last used"))
        return birds.count > 1 ? [last] + birds.map { AppIntentRecommendation(intent: WatchFaceDuck(duck: $0.id), description: Text(verbatim: $0.name)) } : [last]
    }
    func relevance() async -> WidgetRelevance<WatchFaceDuck> {
        guard let glance = Glance.saved(), glance.birds.contains(where: { $0.online && ($0.warn || !$0.doing.isEmpty) }) else { return WidgetRelevance([]) }
        return WidgetRelevance([WidgetRelevanceAttribute(configuration: WatchFaceDuck(), context: .date(range: glance.date...(glance.date + 3600), kind: .default))])
    }

    /// What the app or the phone saved a moment ago, else the dashboard's own answer over HTTPS.
    private func now() async -> Glance? {
        let saved = Glance.saved()
        guard let dashboard = Vault.load() else { return saved }
        if let saved, saved.date.timeIntervalSinceNow > -60 { return saved }
        guard let new = try? await Glance.load(API(dashboard)), !new.birds.isEmpty else { return saved }
        new.save()
        return new
    }
    private func entry(_ glance: Glance?, _ choice: WatchFaceDuck) -> WatchFaceEntry {
        let last = Vault.defaults.string(forKey: "lastDuck"), birds = glance?.birds ?? []
        let bird = choice.duck.map { id in birds.first { $0.id == id } } ?? birds.first { $0.id == last } ?? birds.first
        return WatchFaceEntry(date: .now, bird: bird, seen: glance?.date)
    }
}

struct DuckComplication: Widget {
    var body: some WidgetConfiguration {
        AppIntentConfiguration(kind: "duck", intent: WatchFaceDuck.self, provider: WatchFaceProvider()) { WatchFaceView(entry: $0) }
            .configurationDisplayName("Duck")
            .description("Its battery, its mood and what it does.")
            .supportedFamilies([.accessoryCircular, .accessoryCorner, .accessoryRectangular, .accessoryInline])
    }
}

/// Stop in Control Center, in the Smart Stack and on the Action button. It goes straight to the dashboard.
struct WatchStopControl: ControlWidget {
    var body: some ControlWidgetConfiguration {
        StaticControlConfiguration(kind: "stop") {
            ControlWidgetButton(action: StopDucks()) { Label("Stop ducks", systemImage: "stop.fill") } actionLabel: { busy in Text(busy ? "Stopping" : "Stop ducks") }
                .tint(Theme.stop)
        }
        .displayName("Stop ducks")
        .description("Ends walking, games and combos of every duck.")
    }
}
