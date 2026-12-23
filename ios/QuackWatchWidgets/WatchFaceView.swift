import QuackKit
import SwiftUI
import WidgetKit

struct WatchFaceEntry: TimelineEntry {
    var date: Date
    var bird: Glance.Bird?
    /// When the duck was last heard of.
    var seen: Date?
    var stale: Bool { seen.map { date.timeIntervalSince($0) > 3 * 3600 } ?? true }
    /// The Smart Stack brings a duck up that needs help or does something now.
    var relevance: TimelineEntryRelevance? {
        guard let bird, bird.online, !stale else { return TimelineEntryRelevance(score: 0) }
        return TimelineEntryRelevance(score: bird.warn ? 90 : (bird.battery ?? 100) < 15 ? 80 : !bird.doing.isEmpty ? 60 : 10)
    }
}

struct WatchFaceView: View {
    var entry: WatchFaceEntry
    @Environment(\.widgetFamily) private var family
    var body: some View {
        Group {
            switch family {
            case .accessoryCorner: WatchFaceCorner(entry: entry)

            case .accessoryRectangular: WatchFaceCard(entry: entry)
            case .accessoryInline: WatchFaceLine(entry: entry)
            default: WatchFaceRing(entry: entry)
            }
        }
        .containerBackground(for: .widget) { LinearGradient(colors: [Theme.mint, Theme.stage], startPoint: .topLeading, endPoint: .bottomTrailing) }
        .widgetURL(URL(string: "quack://watch/home"))
    }
}

/// The duck inside a ring of its battery.
struct WatchFaceRing: View {
    var entry: WatchFaceEntry
    var body: some View {
        let bird = entry.bird
        ZStack {
            AccessoryWidgetBackground()
            if let percent = bird?.battery, !WatchFace.isDim(entry) {
                Gauge(value: Double(percent), in: 0...100) { Text("") }
                    .gaugeStyle(.accessoryCircularCapacity).tint(WatchFace.color(bird)).widgetAccentable()
            }
            PixelDuck(shell: bird?.color ?? .cream).padding(.horizontal, WatchFace.isDim(entry) ? 7 : 11).opacity(WatchFace.isDim(entry) ? 0.5 : 1)
            if WatchFace.needsHelp(entry) {
                Image(systemName: "exclamationmark.circle.fill").font(.system(size: 13, weight: .bold)).foregroundStyle(.black, Theme.amber)
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topTrailing)
            }
        }
        .accessibilityElement(children: .ignore).accessibilityLabel(WatchFace.spoken(entry))
    }
}

struct WatchFaceCorner: View {
    var entry: WatchFaceEntry
    var body: some View {
        PixelDuck(shell: entry.bird?.color ?? .cream).padding(5).opacity(WatchFace.isDim(entry) ? 0.45 : 1)
            .widgetLabel {
                if let bird = entry.bird, let percent = bird.battery, !WatchFace.isDim(entry) {
                    Gauge(value: Double(percent), in: 0...100) { Text(bird.name) } currentValueLabel: { Text("\(percent)%") } minimumValueLabel: { Text("\(percent)") } maximumValueLabel: { Text("") }
                        .tint(WatchFace.color(bird))
                } else {
                    Text(WatchFace.short(entry))
                }
            }
            .accessibilityElement(children: .ignore).accessibilityLabel(WatchFace.spoken(entry))
    }
}

struct WatchFaceLine: View {
    var entry: WatchFaceEntry
    var body: some View {
        ViewThatFits {
            Label(WatchFace.line(entry), systemImage: "bird.fill")
            Text(WatchFace.line(entry))
            Text(WatchFace.short(entry))
        }
        .accessibilityLabel(WatchFace.spoken(entry))
    }
}

/// On a face and in the Smart Stack, where it also has Stop.
struct WatchFaceCard: View {
    var entry: WatchFaceEntry
    @Environment(\.showsWidgetContainerBackground) private var inStack
    var body: some View {
        HStack(spacing: 8) {
            if let bird = entry.bird {
                VStack(alignment: .leading, spacing: 2) {
                    HStack(spacing: 6) {
                        PixelDuck(shell: bird.color).frame(width: 27, height: 17).opacity(WatchFace.isDim(entry) ? 0.45 : 1)
                        Text(bird.name).font(.system(.headline, design: .rounded, weight: .bold)).lineLimit(1).minimumScaleFactor(0.7).widgetAccentable()
                    }
                    Text(WatchFace.mood(entry)).font(.system(.footnote, weight: .medium)).lineLimit(1).minimumScaleFactor(0.75)
                        .foregroundStyle(WatchFace.needsHelp(entry) ? Theme.amberText : Theme.sub)
                    if let percent = bird.battery, !WatchFace.isDim(entry) {
                        HStack(spacing: 6) {
                            WatchFaceBar(level: Double(percent) / 100, color: WatchFace.color(bird))
                            Text("\(percent)%").font(.system(.footnote, design: .rounded, weight: .semibold)).monospacedDigit()
                        }
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .accessibilityElement(children: .ignore).accessibilityLabel(WatchFace.spoken(entry))
                if inStack, bird.online {
                    Button(intent: StopDucks()) {
                        RoundedRectangle(cornerRadius: 3).fill(.white).frame(width: 13, height: 13)
                            .frame(width: 40, height: 40).background(Theme.stop, in: .circle)
                    }
                    .buttonStyle(.plain).accessibilityLabel("Stop all ducks")
                }
            } else {
                PixelDuck().frame(width: 38, height: 24)
                Text(WatchFace.short(entry)).font(.system(.footnote, weight: .medium)).lineLimit(3).frame(maxWidth: .infinity, alignment: .leading)
            }
        }
    }
}

struct WatchFaceBar: View {
    var level: Double, color: Color
    var body: some View {
        GeometryReader { space in
            Capsule().fill(.white.opacity(0.18))
            Capsule().fill(color).frame(width: max(space.size.height, space.size.width * level)).widgetAccentable()
        }
        .frame(height: 6)
    }
}

/// The words and colours of all sizes.
enum WatchFace {
    static func isDim(_ entry: WatchFaceEntry) -> Bool { entry.stale || entry.bird?.online != true }
    static func needsHelp(_ entry: WatchFaceEntry) -> Bool { !isDim(entry) && entry.bird?.warn == true }
    static func color(_ bird: Glance.Bird?) -> Color {
        guard let percent = bird?.battery else { return Theme.green }
        return percent < 15 ? Theme.stop : percent < 30 ? Theme.amber : Theme.green
    }
    static func mood(_ entry: WatchFaceEntry) -> String {
        guard let bird = entry.bird else { return "" }
        if entry.stale { return entry.seen.map { "Seen \($0.formatted(.relative(presentation: .numeric, unitsStyle: .abbreviated)))" } ?? "Not seen yet" }
        return !bird.online || bird.doing.isEmpty ? bird.mood : bird.doing
    }
    static func line(_ entry: WatchFaceEntry) -> String {
        guard let bird = entry.bird, !isDim(entry) else { return short(entry) }
        return [bird.name, bird.battery.map { "\($0)%" }, mood(entry)].compactMap { $0 }.joined(separator: " ")
    }
    static func short(_ entry: WatchFaceEntry) -> String {
        guard let bird = entry.bird else { return Vault.load() == nil ? "Open Quack on your iPhone" : "No ducks yet" }
        if isDim(entry) { return "\(bird.name) \(entry.stale ? "not seen" : "offline")" }
        return [bird.name, bird.battery.map { "\($0)%" }].compactMap { $0 }.joined(separator: " ")
    }
    static func spoken(_ entry: WatchFaceEntry) -> String {
        guard let bird = entry.bird else { return short(entry) }
        return [bird.name, mood(entry), isDim(entry) ? nil : bird.battery.map { "battery \($0) percent" }].compactMap { $0 }.joined(separator: ", ")
    }
}
extension Glance.Bird {
    /// For the gallery of complications, before a duck is known.
    static var sample: Glance.Bird {
        let json = #"{"id":"duck","name":"Duck","color":"cream","isReal":true,"online":true,"battery":86,"mood":"Ready","warn":false,"doing":"","thinker":false,"call":false}"#
        return try! JSONDecoder().decode(Glance.Bird.self, from: Data(json.utf8))
    }
}
