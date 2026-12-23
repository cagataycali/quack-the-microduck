import AppIntents
import QuackKit
import SwiftUI
import WidgetKit

struct PictureWidgetSettings: WidgetConfigurationIntent {
    static let title: LocalizedStringResource = "Camera"
    static let description = IntentDescription("The last picture of a duck's camera.")
    @Parameter(title: "Duck") var duck: DuckEntity?
    // Off at first: a Home Screen is seen by others, and the picture shows somebody's home.
    @Parameter(title: "Show the camera", default: false) var show: Bool
}
struct PictureEntry: TimelineEntry { var date: Date; var bird: Glance.Bird?; var on: Bool; var picture: Image?; var taken: Date? }
struct PictureProvider: AppIntentTimelineProvider {
    func placeholder(in context: Context) -> PictureEntry { PictureEntry(date: .now, bird: News.example.birds[0], on: false) }
    func snapshot(for settings: PictureWidgetSettings, in context: Context) async -> PictureEntry { entry(settings, at: .now) }
    func timeline(for settings: PictureWidgetSettings, in context: Context) async -> Timeline<PictureEntry> {
        if settings.show, let bird = News.bird(settings.duck?.id, in: await News.load()), let new = try? await Remote.api().snapshot(bird.id) { Album.save(new, of: bird.id) }
        let first = entry(settings, at: .now)
        return News.timeline { var next = first; next.date = $0; return next }
    }
    private func entry(_ settings: PictureWidgetSettings, at date: Date) -> PictureEntry {
        let bird = News.bird(settings.duck?.id, in: Glance.saved())
        guard settings.show, let bird else { return PictureEntry(date: date, bird: bird, on: settings.show) }
        return PictureEntry(date: date, bird: bird, on: true, picture: Album.image(of: bird.id, side: 800), taken: Album.date(of: bird.id))
    }
}
struct PictureWidget: Widget {
    var body: some WidgetConfiguration {
        AppIntentConfiguration(kind: "picture", intent: PictureWidgetSettings.self, provider: PictureProvider()) { PictureWidgetView(entry: $0) }
            .configurationDisplayName("Camera")
            .description("The last picture your duck's camera took. You switch it on in the widget's settings.")
            .supportedFamilies([.systemSmall, .systemMedium, .systemLarge])
            .contentMarginsDisabled()
    }
}
private struct PictureWidgetView: View {
    var entry: PictureEntry
    @Environment(\.widgetFamily) private var family
    var body: some View {
        PictureFace(name: entry.bird?.name ?? "Your duck", picture: entry.picture, on: entry.on, date: entry.taken, now: entry.date, family: family)
            .widgetURL(entry.bird.flatMap { URL(string: "quack://duck/\($0.id)/drive") })
            .containerBackground(for: .widget) { NestBackground(shell: entry.bird?.color) }
    }
}

#Preview("Camera, off", as: .systemSmall) { PictureWidget() } timeline: { PictureEntry(date: .now, bird: News.example.birds[0], on: false) }
#Preview("Camera, nothing yet", as: .systemMedium) { PictureWidget() } timeline: { PictureEntry(date: .now, bird: News.example.birds[0], on: true) }
