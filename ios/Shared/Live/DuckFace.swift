#if os(iOS)
import AppIntents
import QuackKit
import SwiftUI
import WidgetKit

/// The Duck widget: one duck, with Stop and the two actions its person chose.
struct DuckFace: View {
    var bird: Glance.Bird?
    var actions: [ActionEntity]
    var date: Date
    var now: Date
    var family: WidgetFamily
    @Environment(\.widgetRenderingMode) private var mode
    private var stale: Bool { Age(date, now: now).isStale }
    private var ink: WidgetInk { WidgetInk(mode: mode) }
    var body: some View {
        switch family {
        case .accessoryCircular, .accessoryRectangular, .accessoryInline: LockFace(birds: bird.map { [$0] } ?? [], date: date, now: now, family: family)
        default:
            if let bird { if family == .systemSmall { small(bird) } else { medium(bird) } } else { EmptyNest(small: family == .systemSmall) }
        }
    }
    private func name(_ bird: Glance.Bird, _ size: CGFloat) -> some View {
        Text(bird.name).font(.system(size: size, weight: .bold, design: .rounded)).foregroundStyle(ink.ink).lineLimit(1).minimumScaleFactor(0.7)
    }
    private func small(_ bird: Glance.Bird) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(alignment: .top, spacing: 6) {
                VStack(alignment: .leading, spacing: 2) { name(bird, 17); MoodLine(bird: bird, stale: stale, size: 12) }
                Spacer(minLength: 2)
                WidgetRing(percent: bird.battery, size: 34)
            }
            Spacer(minLength: 2)
            HStack(alignment: .bottom) {
                PixelDuck(shell: bird.color).frame(height: 33).opacity(bird.online && !stale ? 1 : 0.5)
                Spacer(minLength: 4)
                AgeLabel(date: date, now: now)
            }
            Spacer(minLength: 6)
            HStack(spacing: 0) {
                ForEach(actions.prefix(2)) { action in
                    RoundButton(symbol: action.symbol, name: action.label, action: DoAction(action, duck: bird.id)); Spacer(minLength: 4)
                }
                RoundButton(symbol: "stop.fill", name: "Stop all ducks", color: Theme.stop, filled: true, action: StopDucks())
            }
        }
        .padding(14)
        .widgetURL(bird.link)
    }
    private func medium(_ bird: Glance.Bird) -> some View {
        HStack(spacing: 14) {
            VStack(alignment: .leading, spacing: 3) {
                HStack(alignment: .top, spacing: 6) {
                    VStack(alignment: .leading, spacing: 2) { name(bird, 20); MoodLine(bird: bird, stale: stale) }
                    Spacer(minLength: 2)
                    WidgetRing(percent: bird.battery, size: 38)
                }
                Spacer(minLength: 0)
                AgeLabel(date: date, now: now)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .background(alignment: .bottomTrailing) { PixelDuck(shell: bird.color, bust: true).frame(height: 82).offset(x: 6, y: 17).opacity(bird.online && !stale ? 1 : 0.5) }
            Grid(horizontalSpacing: 8, verticalSpacing: 8) {
                GridRow {
                    ForEach(actions.prefix(2)) { action in
                        Button(intent: DoAction(action, duck: bird.id)) { tile(action.symbol, action.label, Theme.green) }.buttonStyle(.plain)
                    }
                }
                GridRow {
                    Link(destination: WidgetLink.talk) { tile("mic.fill", "Talk", Theme.green) }
                    Button(intent: StopDucks()) { tile("stop.fill", "Stop", Theme.stop, filled: true) }.buttonStyle(.plain).accessibilityLabel("Stop all ducks")
                }
            }
            .frame(maxWidth: .infinity)
        }
        .padding(16)
        .widgetURL(bird.link)
    }
    private func tile(_ symbol: String, _ title: String, _ color: Color, filled: Bool = false) -> some View {
        VStack(spacing: 4) {
            Image(systemName: symbol).font(.system(size: 17, weight: .bold)).frame(height: 20)
            Text(title).font(.system(size: 11.5, weight: .semibold, design: .rounded)).lineLimit(1).minimumScaleFactor(0.65)
        }
        .foregroundStyle(filled && ink.full ? .white : ink.tint(color)).padding(.horizontal, 4)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(filled ? ink.tile(color, 0.3) : ink.tile(color.opacity(0.13)), in: .rect(cornerRadius: 15))
    }
}

/// "Ask" and "Talk": one tap to the chat, or into a call.
struct LaunchFace: View {
    var talk: Bool
    var bird: Glance.Bird?
    var family: WidgetFamily
    @Environment(\.widgetRenderingMode) private var mode
    @Environment(\.colorScheme) private var scheme
    private var ink: WidgetInk { WidgetInk(mode: mode) }
    private var name: String { bird?.name ?? "your duck" }
    var body: some View {
        Group {
            switch family {
            case .accessoryCircular:
                ZStack {
                    AccessoryWidgetBackground()
                    VStack(spacing: 3) {
                        PixelDuck(shell: bird?.color ?? .cream).frame(height: 21)
                        Image(systemName: talk ? "mic.fill" : "text.bubble.fill").font(.system(size: 14, weight: .bold)).widgetAccentable()
                    }
                }
            case .accessoryInline: Label(talk ? "Talk to \(name)" : "Ask \(name)", systemImage: talk ? "mic.fill" : "text.bubble.fill")
            case .systemMedium: bar
            default: if talk { call } else { bubble }
            }
        }
        .widgetURL(talk ? WidgetLink.talk : WidgetLink.ask)
        .accessibilityElement(children: family == .systemMedium ? .contain : .ignore)
        .accessibilityLabel(talk ? "Talk to \(name)" : "Ask \(name)")
    }
    /// A duck with a speech bubble that waits for words.
    private var bubble: some View {
        VStack(alignment: .leading, spacing: 0) {
            VStack(alignment: .leading, spacing: 2) {
                Text("Ask \(name)").font(.system(size: 15, weight: .bold, design: .rounded)).foregroundStyle(ink.ink).lineLimit(1).minimumScaleFactor(0.7)
                Text("anything…").font(.system(size: 14, weight: .medium)).foregroundStyle(ink.sub)
            }
            .padding(.horizontal, 13).padding(.vertical, 10).frame(maxWidth: .infinity, alignment: .leading)
            // Paper on paper would not show at night.
            .background(scheme == .dark ? .white.opacity(0.12) : ink.tile(Theme.paper), in: .rect(topLeadingRadius: 18, bottomLeadingRadius: 18, bottomTrailingRadius: 5, topTrailingRadius: 18))
            Spacer(minLength: 0)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .background(alignment: .bottomTrailing) { duck(78).offset(x: 6, y: 15) }
        .padding(14)
    }
    /// A duck behind a round green button.
    private var call: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text("Talk").font(.system(size: 19, weight: .bold, design: .rounded)).foregroundStyle(ink.ink)
            Text("to \(name)").font(.system(size: 13, weight: .medium)).foregroundStyle(ink.sub).lineLimit(1).minimumScaleFactor(0.7)
            Spacer(minLength: 0)
            mic(50)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .background(alignment: .bottomTrailing) { duck(80).offset(x: 8, y: 17) }
        .padding(16)
    }
    private var bar: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text("What should \(name) do?").font(.system(size: 18, weight: .bold, design: .rounded)).foregroundStyle(ink.ink).lineLimit(2).minimumScaleFactor(0.8)
                .frame(maxWidth: 210, alignment: .leading)
            Spacer(minLength: 0)
            HStack(spacing: 10) {
                Link(destination: WidgetLink.ask) {
                    HStack { Text("Ask \(name)…").font(.system(size: 15, weight: .medium)).foregroundStyle(ink.sub).lineLimit(1); Spacer(minLength: 0) }
                        .padding(.horizontal, 16).frame(height: 48).background(scheme == .dark ? .white.opacity(0.12) : ink.tile(Theme.paper), in: .capsule)
                }
                .accessibilityLabel("Ask \(name)")
                Link(destination: WidgetLink.talk) { mic(48) }.accessibilityLabel("Talk to \(name)")
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .background(alignment: .topTrailing) { PixelDuck(shell: bird?.color ?? .cream).frame(height: 60).padding(.trailing, 6).padding(.top, 2) }
        .padding(16)
    }
    private func duck(_ height: CGFloat) -> some View { PixelDuck(shell: bird?.color ?? .cream, bust: true).frame(height: height) }
    private func mic(_ size: CGFloat) -> some View {
        Image(systemName: "mic.fill").font(.system(size: size * 0.42, weight: .bold)).foregroundStyle(ink.full ? Theme.onGreen : .white)
            .frame(width: size, height: size).background(ink.tile(Theme.green, 0.3), in: .circle).widgetAccentable()
    }
}

/// The last camera picture. Shown only when its person switched it on in the widget's settings.
struct PictureFace: View {
    var name: String
    var picture: Image?
    var on: Bool
    var date: Date?
    var now: Date
    var family: WidgetFamily
    @Environment(\.widgetRenderingMode) private var mode
    var body: some View {
        if on, let picture, let date {
            Color.clear.overlay { picture.resizable().widgetAccentedRenderingMode(.desaturated).scaledToFill() }.clipped()
                .overlay(alignment: .bottom) {
                    HStack(alignment: .firstTextBaseline) {
                        Text(name).font(.system(size: 15, weight: .bold, design: .rounded)).lineLimit(1)
                        Spacer(minLength: 4)
                        Text(Age(date, now: now).text).font(.system(size: 12, weight: .semibold)).monospacedDigit().lineLimit(1).fixedSize()
                    }
                    .foregroundStyle(.white).padding(.horizontal, 16).padding(.bottom, 14).padding(.top, 34)
                    .background { if mode == .fullColor { LinearGradient(colors: [.clear, .black.opacity(0.65)], startPoint: .top, endPoint: .bottom) } }
                }
                .privacySensitive()
                .accessibilityElement(children: .ignore).accessibilityLabel("What \(name) saw \(Age(date, now: now).text.lowercased())")
        } else {
            let ink = WidgetInk(mode: mode)
            VStack(alignment: .leading, spacing: 4) {
                Image(systemName: on ? "camera.fill" : "eye.slash.fill").font(.system(size: 18, weight: .semibold)).foregroundStyle(ink.tint(Theme.green))
                Text(on ? "No picture yet" : "The camera is off here").font(.system(size: 15, weight: .bold, design: .rounded)).foregroundStyle(ink.ink)
                Text(on ? "\(name) sent none." : "Hold this widget, choose Edit Widget and switch it on.").font(.system(size: 12)).foregroundStyle(ink.sub)
                    .fixedSize(horizontal: false, vertical: true).frame(maxWidth: family == .systemSmall ? .infinity : 200, alignment: .leading)
                Spacer(minLength: 0)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .background(alignment: .bottomTrailing) { if family != .systemSmall { PixelDuck(bust: true).frame(height: 104).offset(x: 4, y: 17) } }
            .padding(16)
        }
    }
}
#endif
