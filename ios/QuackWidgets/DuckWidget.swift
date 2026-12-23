import AppIntents
import QuackKit
import SwiftUI
import WidgetKit

struct DuckWidgetSettings: WidgetConfigurationIntent {
    static let title: LocalizedStringResource = "Duck"
    static let description = IntentDescription("One duck, with two actions of your choice.")
    @Parameter(title: "Duck") var duck: DuckEntity?
    @Parameter(title: "First action") var first: ActionEntity?
    @Parameter(title: "Second action") var second: ActionEntity?
    var actions: [ActionEntity] { [first ?? ActionEntity.usual(0), second ?? ActionEntity.usual(1)].compactMap { $0 } }
}
struct DuckEntry: TimelineEntry { var date: Date; var glance: Glance?; var duck: String?; var actions: [ActionEntity] }
struct DuckProvider: AppIntentTimelineProvider {
    func placeholder(in context: Context) -> DuckEntry { DuckEntry(date: .now, glance: News.example, actions: DuckWidgetSettings().actions) }
    func snapshot(for settings: DuckWidgetSettings, in context: Context) async -> DuckEntry {
        DuckEntry(date: .now, glance: Glance.saved() ?? (context.isPreview ? News.example : nil), duck: settings.duck?.id, actions: settings.actions)
    }
    func timeline(for settings: DuckWidgetSettings, in context: Context) async -> Timeline<DuckEntry> {
        let glance = await News.load()
        return News.timeline { DuckEntry(date: $0, glance: glance, duck: settings.duck?.id, actions: settings.actions) }
    }
}
struct DuckWidget: Widget {
    var body: some WidgetConfiguration {
        AppIntentConfiguration(kind: "duck", intent: DuckWidgetSettings.self, provider: DuckProvider()) { DuckWidgetView(entry: $0) }
            .configurationDisplayName("Duck")
            .description("One duck, with Stop and two actions of your choice.")
            .supportedFamilies([.systemSmall, .systemMedium, .accessoryCircular, .accessoryRectangular, .accessoryInline])
            .contentMarginsDisabled()
    }
}
private struct DuckWidgetView: View {
    var entry: DuckEntry
    @Environment(\.widgetFamily) private var family
    var body: some View {
        let bird = News.bird(entry.duck, in: entry.glance)
        DuckFace(bird: bird, actions: entry.actions, date: entry.glance?.date ?? entry.date, now: entry.date, family: family)
            .containerBackground(for: .widget) { if [.systemSmall, .systemMedium].contains(family) { NestBackground(shell: bird?.color) } }
    }
}

#Preview("Duck", as: .systemSmall) { DuckWidget() } timeline: {
    DuckEntry(date: .now, glance: News.example, actions: [.init(.step, "look left"), .init(.step, "turn left 180 degrees")])
}
#Preview("Duck, medium", as: .systemMedium) { DuckWidget() } timeline: {
    DuckEntry(date: .now, glance: News.example, actions: [.init(.step, "look left"), .init(.step, "turn left 180 degrees")])
}
