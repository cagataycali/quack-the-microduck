#if os(iOS)
import AppIntents
import QuackKit
import SwiftUI
import WidgetKit

/// The Flock widget: every duck at a glance.
struct FlockFace: View {
    var glance: Glance?
    var now: Date
    var family: WidgetFamily
    @Environment(\.widgetRenderingMode) private var mode
    private var birds: [Glance.Bird] { glance?.birds ?? [] }
    private var date: Date { glance?.date ?? now }
    private var stale: Bool { Age(date, now: now).isStale }
    private var ink: WidgetInk { WidgetInk(mode: mode) }

    var body: some View {
        switch family {
        case .accessoryCircular, .accessoryRectangular, .accessoryInline: LockFace(birds: birds, date: date, now: now, family: family)
        default:
            if birds.isEmpty { EmptyNest(small: family == .systemSmall) }
            else if birds.count == 1 { alone(birds[0]) }
            else {
                switch family {
                case .systemSmall: small
                case .systemMedium: medium
                default: large
                }
            }
        }
    }

    // MARK: One duck fills the widget

    private func alone(_ bird: Glance.Bird) -> some View {
        let big = family != .systemSmall
        return VStack(alignment: .leading, spacing: 3) {
            HStack(alignment: .top) {
                VStack(alignment: .leading, spacing: 3) {
                    Text(bird.name).font(.system(size: big ? 24 : 19, weight: .bold, design: .rounded)).foregroundStyle(ink.ink).lineLimit(1).minimumScaleFactor(0.7)
                    HStack(spacing: 10) {
                        MoodLine(bird: bird, stale: stale, size: big ? 15 : 13)
                        if big, bird.thinker { chip("Thinker", "brain") }
                        if big, bird.call { chip("In a call", "phone.fill") }
                    }
                    if family != .systemMedium { AgeLabel(date: date, now: now) }
                }
                Spacer(minLength: 4)
                WidgetRing(percent: bird.battery, size: big ? 48 : 36)
            }
            Spacer(minLength: 0)
            if big {
                HStack(alignment: .bottom) {
                    Button(intent: StopDucks()) { WideLabel(symbol: "stop.fill", title: "Stop", color: Theme.stop, filled: true) }.buttonStyle(.plain).frame(width: 92, height: 40)
                    if family == .systemMedium { AgeLabel(date: date, now: now).padding(.leading, 4).padding(.bottom, 12) }
                    Spacer()
                }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .background(alignment: .bottomTrailing) {
            PixelDuck(shell: bird.color, bust: true).frame(height: family == .systemLarge ? 230 : big ? 86 : 78)
                .offset(x: big ? -4 : 8, y: 17).opacity(bird.online && !stale ? 1 : 0.5)
        }
        .padding(16)
        .widgetURL(bird.link)
    }
    private func chip(_ text: String, _ symbol: String) -> some View {
        Label(text, systemImage: symbol).font(.system(size: 12, weight: .semibold)).foregroundStyle(ink.tint(Theme.green))
            .padding(.horizontal, 10).padding(.vertical, 5).background(ink.tile(Theme.mint), in: .capsule)
    }

    // MARK: Several

    private var small: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack { title(14); Spacer(minLength: 2); AgeLabel(date: date, now: now) }
            let shown = birds.count > 4 ? Array(birds.prefix(3)) : birds
            LazyVGrid(columns: [.init(spacing: 8), .init()], spacing: 8) {
                ForEach(shown) { bird in
                    VStack(spacing: 3) {
                        PixelDuck(shell: bird.color).frame(height: birds.count > 2 ? 19 : 36).opacity(bird.online ? 1 : 0.4)
                        HStack(spacing: 3) {
                            Circle().fill(dot(bird)).frame(width: 5, height: 5)
                            Text(bird.name).font(.system(size: 10, weight: .semibold, design: .rounded)).foregroundStyle(ink.ink).lineLimit(1).minimumScaleFactor(0.7)
                        }
                    }
                    .padding(.horizontal, 4).frame(maxWidth: .infinity, minHeight: birds.count > 2 ? 46 : 92)
                    .background(ink.tile(bird.color.color.opacity(0.35)), in: .rect(cornerRadius: 13))
                    .accessibilityElement(children: .ignore).accessibilityLabel(bird.sentence)
                }
                if birds.count > 4 { Text("+\(birds.count - 3)").font(.system(size: 17, weight: .bold, design: .rounded)).foregroundStyle(ink.sub).frame(maxWidth: .infinity, minHeight: 46).background(ink.tile(Theme.line.opacity(0.5)), in: .rect(cornerRadius: 13)) }
            }
            Spacer(minLength: 0)
        }
        .padding(14)
        .widgetURL(WidgetLink.flock)
    }
    private func dot(_ bird: Glance.Bird) -> Color { stale || !bird.online ? ink.sub.opacity(0.6) : ink.tint(bird.warn ? Theme.amber : Theme.green) }
    private func title(_ size: CGFloat) -> some View { Text("Flock").font(.system(size: size, weight: .bold, design: .rounded)).foregroundStyle(ink.ink) }

    private var medium: some View {
        VStack(spacing: 10) {
            header
            HStack(spacing: 10) { ForEach(birds.prefix(4)) { tile($0, tall: false) } }
        }
        .padding(16)
    }
    private var large: some View {
        VStack(spacing: 12) {
            header
            if birds.count <= 4 {
                LazyVGrid(columns: [.init(spacing: 12), .init()], spacing: 12) { ForEach(birds) { tile($0, tall: true).frame(height: birds.count > 2 ? 130 : 270) } }
                Spacer(minLength: 0)
            } else {
                VStack(spacing: 0) {
                    ForEach(birds.prefix(6)) { bird in
                        Link(destination: bird.link) {
                            HStack(spacing: 10) {
                                PixelDuck(shell: bird.color).frame(width: 34, height: 24).opacity(bird.online ? 1 : 0.4)
                                Text(bird.name).font(.system(size: 15, weight: .semibold, design: .rounded)).foregroundStyle(ink.ink).lineLimit(1)
                                Spacer(minLength: 6)
                                MoodLine(bird: bird, stale: stale, size: 12)
                                WidgetRing(percent: bird.battery, size: 32)
                            }
                            .frame(maxHeight: .infinity)
                        }
                        .accessibilityLabel(bird.sentence)
                    }
                }
                if birds.count > 6 { Text("And \(birds.count - 6) more").font(.system(size: 11, weight: .medium)).foregroundStyle(ink.sub) }
            }
        }
        .padding(16)
    }
    private var header: some View {
        HStack(spacing: 8) {
            title(18)
            AgeLabel(date: date, now: now)
            Spacer(minLength: 4)
            Button(intent: StopDucks()) { WideLabel(symbol: "stop.fill", title: "Stop", color: Theme.stop, filled: true) }
                .buttonStyle(.plain).frame(width: 82, height: 30).accessibilityLabel("Stop all ducks")
        }
    }
    /// A duck looking over the edge of its own tile.
    private func tile(_ bird: Glance.Bird, tall: Bool) -> some View {
        Link(destination: bird.link) {
            VStack(alignment: .leading, spacing: 1) {
                HStack(spacing: 4) {
                    Text(bird.name).font(.system(size: tall ? 15 : 12, weight: .bold, design: .rounded)).foregroundStyle(ink.ink).lineLimit(1).minimumScaleFactor(0.7)
                    if tall { Spacer(minLength: 0); WidgetRing(percent: bird.battery, size: 30) }
                }
                MoodLine(bird: bird, stale: stale, size: tall ? 12 : 10)
                if !tall, let battery = bird.battery { Text("\(battery)%").font(.system(size: 10, weight: .bold, design: .rounded)).monospacedDigit().foregroundStyle(ink.sub) }
            }
            .padding(10).frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .background(alignment: .bottomTrailing) { PixelDuck(shell: bird.color, bust: true).frame(height: tall ? (birds.count > 2 ? 66 : 150) : birds.count > 2 ? 36 : 50).offset(x: tall || birds.count == 2 ? -8 : 2, y: 2).opacity(bird.online ? 1 : 0.4) }
            .background(ink.tile(bird.color.color.opacity(0.35)))
            .clipShape(.rect(cornerRadius: 16))
        }
        .accessibilityLabel(bird.sentence)
    }
}

/// The Lock Screen and the line above the clock.
struct LockFace: View {
    var birds: [Glance.Bird]
    var date: Date
    var now: Date
    var family: WidgetFamily
    var body: some View {
        switch family {
        case .accessoryInline: line
        case .accessoryRectangular: rectangle
        default: circle
        }
    }
    private var worst: Glance.Bird? { birds.first { !$0.online } ?? birds.first(where: \.warn) }
    private var line: some View {
        Label {
            if birds.count == 1 { Text([birds[0].name, birds[0].status, birds[0].battery.map { "\($0)%" }].compactMap { $0 }.joined(separator: " · ")) }
            else if birds.isEmpty { Text("No duck yet") }
            else { Text(worst.map { "\($0.name): \($0.status.lowercased())" } ?? "\(birds.count) ducks are fine") }
        } icon: { Image(systemName: "bird.fill") }
    }
    @ViewBuilder private var circle: some View {
        if birds.count == 1, let battery = birds[0].battery {
            Gauge(value: Double(battery), in: 0...100) { PixelDuck(shell: birds[0].color).frame(width: 15, height: 11) } currentValueLabel: { Text("\(battery)").font(.system(.title3, design: .rounded, weight: .bold)) }
                .gaugeStyle(.accessoryCircular).widgetAccentable()
                .accessibilityLabel(birds[0].sentence)
        } else {
            ZStack {
                AccessoryWidgetBackground()
                VStack(spacing: 2) {
                    PixelDuck(shell: birds.first?.color ?? .cream).frame(height: 24)
                    if !birds.isEmpty { Text("\(birds.count(where: \.online))/\(birds.count)").font(.system(size: 14, weight: .bold, design: .rounded)).monospacedDigit() }
                }
            }
            .accessibilityElement(children: .ignore).accessibilityLabel(birds.isEmpty ? "No duck yet" : "\(birds.count(where: \.online)) of \(birds.count) ducks online")
        }
    }
    @ViewBuilder private var rectangle: some View {
        if birds.count == 1 {
            let bird = birds[0]
            HStack(spacing: 9) {
                PixelDuck(shell: bird.color).frame(width: 46)
                VStack(alignment: .leading, spacing: 2) {
                    Text(bird.name).font(.system(size: 16, weight: .bold, design: .rounded)).lineLimit(1).widgetAccentable()
                    Text(bird.status).font(.system(size: 13, weight: .medium)).opacity(0.85).lineLimit(1)
                    if let battery = bird.battery { ProgressView(value: Double(battery), total: 100).progressViewStyle(.linear).tint(.white).scaleEffect(y: 1.2) }
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .accessibilityElement(children: .ignore).accessibilityLabel(bird.sentence)
        } else if birds.isEmpty {
            HStack(spacing: 9) { PixelDuck().frame(width: 44); Text("Pair Quack to see your duck").font(.system(size: 13, weight: .medium)).lineLimit(2) }.frame(maxWidth: .infinity, alignment: .leading)
        } else {
            HStack(spacing: 6) {
                ForEach(birds.prefix(4)) { bird in
                    VStack(spacing: 2) {
                        PixelDuck(shell: bird.color).frame(height: 21).opacity(bird.online ? 1 : 0.35)
                        Text(bird.name).font(.system(size: 10, weight: .semibold, design: .rounded)).lineLimit(1).minimumScaleFactor(0.6)
                        Text(bird.online ? bird.battery.map { "\($0)%" } ?? "–" : "Off").font(.system(size: 12, weight: .bold, design: .rounded)).monospacedDigit().widgetAccentable()
                    }
                    .frame(maxWidth: .infinity)
                    .accessibilityElement(children: .ignore).accessibilityLabel(bird.sentence)
                }
            }
        }
    }
}
#endif
