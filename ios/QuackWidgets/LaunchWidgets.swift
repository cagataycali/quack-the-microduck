import QuackKit
import SwiftUI
import WidgetKit

struct LaunchEntry: TimelineEntry { var date: Date; var bird: Glance.Bird? }
/// Shows only the duck's name and colour, so it asks nobody and needs no new timeline.
struct LaunchProvider: TimelineProvider {
    private var entry: LaunchEntry { LaunchEntry(date: .now, bird: News.bird(nil, in: Glance.saved())) }
    func placeholder(in context: Context) -> LaunchEntry { entry }
    func getSnapshot(in context: Context, completion: @escaping (LaunchEntry) -> Void) { completion(entry) }
    func getTimeline(in context: Context, completion: @escaping (Timeline<LaunchEntry>) -> Void) { completion(Timeline(entries: [entry], policy: .never)) }
}
struct AskWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "ask", provider: LaunchProvider()) { LaunchWidgetView(entry: $0, talk: false) }
            .configurationDisplayName("Ask")
            .description("Opens the chat with your duck.")
            .supportedFamilies([.systemSmall, .systemMedium, .accessoryCircular, .accessoryInline])
            .contentMarginsDisabled()
    }
}
struct TalkWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "talk", provider: LaunchProvider()) { LaunchWidgetView(entry: $0, talk: true) }
            .configurationDisplayName("Talk")
            .description("Opens a voice call with your duck.")
            .supportedFamilies([.systemSmall, .accessoryCircular, .accessoryInline])
            .contentMarginsDisabled()
    }
}
private struct LaunchWidgetView: View {
    var entry: LaunchEntry
    var talk: Bool
    @Environment(\.widgetFamily) private var family
    var body: some View {
        LaunchFace(talk: talk, bird: entry.bird, family: family)
            .containerBackground(for: .widget) { if [.systemSmall, .systemMedium].contains(family) { NestBackground(shell: entry.bird?.color) } }
    }
}

#Preview("Ask", as: .systemSmall) { AskWidget() } timeline: { LaunchEntry(date: .now, bird: News.example.birds[0]) }
#Preview("Ask, medium", as: .systemMedium) { AskWidget() } timeline: { LaunchEntry(date: .now, bird: News.example.birds[0]) }
#Preview("Talk", as: .systemSmall) { TalkWidget() } timeline: { LaunchEntry(date: .now, bird: News.example.birds[0]) }
