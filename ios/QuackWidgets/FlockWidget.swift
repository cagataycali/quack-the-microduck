import QuackKit
import SwiftUI
import WidgetKit

struct FlockEntry: TimelineEntry { var date: Date; var glance: Glance? }
struct FlockProvider: TimelineProvider {
    func placeholder(in context: Context) -> FlockEntry { FlockEntry(date: .now, glance: News.example) }
    func getSnapshot(in context: Context, completion: @escaping (FlockEntry) -> Void) {
        completion(FlockEntry(date: .now, glance: Glance.saved() ?? (context.isPreview ? News.example : nil)))
    }
    func getTimeline(in context: Context, completion: @escaping (Timeline<FlockEntry>) -> Void) {
        Task {
            let glance = await News.load()
            completion(News.timeline { FlockEntry(date: $0, glance: glance) })
        }
    }
}
struct FlockWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "flock", provider: FlockProvider()) { FlockWidgetView(entry: $0) }
            .configurationDisplayName("Flock")
            .description("How all your ducks are doing.")
            .supportedFamilies([.systemSmall, .systemMedium, .systemLarge, .accessoryCircular, .accessoryRectangular, .accessoryInline])
            .contentMarginsDisabled()
    }
}
private struct FlockWidgetView: View {
    var entry: FlockEntry
    @Environment(\.widgetFamily) private var family
    var body: some View {
        FlockFace(glance: entry.glance, now: entry.date, family: family)
            .containerBackground(for: .widget) {
                if [.systemSmall, .systemMedium, .systemLarge].contains(family) { NestBackground(shell: entry.glance?.birds.count == 1 ? entry.glance?.birds.first?.color : nil) }
            }
    }
}

#Preview("Flock", as: .systemSmall) { FlockWidget() } timeline: {
    FlockEntry(date: .now, glance: News.example)
    FlockEntry(date: .now + 7200, glance: News.example)
    FlockEntry(date: .now, glance: nil)
}
#Preview("Flock, medium", as: .systemMedium) { FlockWidget() } timeline: { FlockEntry(date: .now, glance: News.example) }
#Preview("Flock, large", as: .systemLarge) { FlockWidget() } timeline: { FlockEntry(date: .now, glance: News.example) }
#Preview("Flock, Lock Screen", as: .accessoryRectangular) { FlockWidget() } timeline: { FlockEntry(date: .now, glance: News.example) }
