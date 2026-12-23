#if os(iOS)
import AppIntents
import QuackKit
import SwiftUI
import WidgetKit

// The widgets' faces live here and not in the extension, so that the app's debug screen can draw the real ones.
// Each takes its family as a value, because outside a widget the environment does not have one.

extension Glance.Bird {
    var status: String { !online ? "Offline" : doing.isEmpty ? mood : doing }
    /// Where a tap on this duck leads.
    var link: URL { URL(string: "quack://duck/\(id)/duck")! }
}
enum WidgetLink {
    static let ask = URL(string: "quack://open/talk")!, talk = URL(string: "quack://open/call")!, flock = URL(string: "quack://open/flock")!, pair = URL(string: "quack://open/duck")!
}

/// Colours that also work where the system paints everything in one: on a tinted or clear Home Screen, and on the Lock Screen.
struct WidgetInk {
    var mode: WidgetRenderingMode
    var full: Bool { mode == .fullColor }
    var ink: Color { full ? Theme.ink : .white }
    var sub: Color { full ? Theme.sub : .white.opacity(0.7) }
    func tile(_ color: Color, _ strength: Double = 0.16) -> Color { full ? color : .white.opacity(strength) }
    func tint(_ color: Color) -> Color { full ? color : .white }
}

/// The page behind a duck: its own colour fading into paper, with the ground it stands on.
struct NestBackground: View {
    var shell: Shell?
    @Environment(\.colorScheme) private var scheme
    var body: some View {
        let color = shell == .graphite && scheme == .dark ? Color(hex: 0x6B6D75) : shell?.color ?? Theme.mint
        LinearGradient(colors: [Theme.paper, color.opacity(scheme == .dark ? 0.32 : 0.62)], startPoint: .topLeading, endPoint: .bottomTrailing)
            .background(Theme.paper)
    }
}

/// The battery as a ring with its number. Reads well in one colour too.
struct WidgetRing: View {
    var percent: Int?
    var size: CGFloat = 38
    @Environment(\.widgetRenderingMode) private var mode
    var body: some View {
        let ink = WidgetInk(mode: mode), p = percent ?? 0
        let color = percent == nil ? ink.sub : ink.tint(p < 15 ? Theme.stop : p < 30 ? Theme.amber : Theme.green)
        ZStack {
            Circle().stroke(ink.full ? color.opacity(0.18) : .white.opacity(0.22), lineWidth: size * 0.11)
            Circle().trim(from: 0, to: CGFloat(p) / 100).stroke(color, style: .init(lineWidth: size * 0.11, lineCap: .round)).rotationEffect(.degrees(-90)).widgetAccentable()
            if let percent { Text("\(percent)").font(.system(size: size * 0.36, weight: .bold, design: .rounded)).monospacedDigit().foregroundStyle(ink.ink) }
            else { Image(systemName: "bolt.slash.fill").font(.system(size: size * 0.3)).foregroundStyle(ink.sub) }
        }
        .padding(size * 0.055).frame(width: size, height: size)
        .accessibilityElement(children: .ignore).accessibilityLabel(percent.map { "Battery \($0) percent" } ?? "Battery unknown")
    }
}

/// A round button with a symbol.
struct RoundButton<Action: AppIntent>: View {
    var symbol, name: String
    var color = Theme.green
    var filled = false
    var size: CGFloat = 38
    var action: Action
    @Environment(\.widgetRenderingMode) private var mode
    var body: some View {
        let ink = WidgetInk(mode: mode)
        Button(intent: action) {
            Image(systemName: symbol).font(.system(size: size * 0.4, weight: .bold))
                .foregroundStyle(filled && ink.full ? .white : ink.tint(color)).frame(width: size, height: size)
                .background(filled ? ink.tile(color, 0.3) : ink.tile(color.opacity(0.16)), in: .circle)
        }
        .buttonStyle(.plain).accessibilityLabel(name)
    }
}
/// A wide button with a symbol and a word.
struct WideLabel: View {
    var symbol, title: String
    var color = Theme.green
    var filled = false
    @Environment(\.widgetRenderingMode) private var mode
    var body: some View {
        let ink = WidgetInk(mode: mode)
        HStack(spacing: 6) {
            Image(systemName: symbol).font(.system(size: 14, weight: .bold))
            Text(title).font(.system(size: 13, weight: .semibold, design: .rounded)).lineLimit(1).minimumScaleFactor(0.65)
        }
        .foregroundStyle(filled && ink.full ? .white : ink.tint(color))
        .padding(.horizontal, 8).frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(filled ? ink.tile(color, 0.3) : ink.tile(color.opacity(0.14)), in: .rect(cornerRadius: 15))
    }
}

/// A dot and a word for how a duck is. Old news is grey.
struct MoodLine: View {
    var bird: Glance.Bird
    var stale = false
    var size: CGFloat = 13
    @Environment(\.widgetRenderingMode) private var mode
    var body: some View {
        let ink = WidgetInk(mode: mode)
        HStack(spacing: 5) {
            Circle().fill(stale || !bird.online ? ink.sub.opacity(0.6) : ink.tint(bird.warn ? Theme.amber : Theme.green)).frame(width: size * 0.55, height: size * 0.55)
            Text(bird.status).font(.system(size: size, weight: .medium)).foregroundStyle(ink.sub).lineLimit(1).minimumScaleFactor(0.8)
        }
    }
}
struct AgeLabel: View {
    var date: Date, now: Date
    @Environment(\.widgetRenderingMode) private var mode
    var body: some View {
        let age = Age(date, now: now), ink = WidgetInk(mode: mode)
        HStack(spacing: 3) {
            Image(systemName: age.isStale ? "clock.badge.exclamationmark" : "clock").imageScale(.small)
            Text(age.text).monospacedDigit()
        }
        .font(.system(size: 11, weight: .medium)).foregroundStyle(age.isStale ? ink.tint(Theme.amberText) : ink.sub).lineLimit(1).fixedSize()
        .accessibilityElement(children: .ignore).accessibilityLabel("Checked \(age.text.lowercased())")
    }
}
/// Before a dashboard is paired, or when it has no ducks.
struct EmptyNest: View {
    var small = true
    @Environment(\.widgetRenderingMode) private var mode
    var body: some View {
        let ink = WidgetInk(mode: mode)
        VStack(alignment: .leading, spacing: 4) {
            Text("No duck here yet").font(.system(size: 16, weight: .bold, design: .rounded)).foregroundStyle(ink.ink)
            Text(small ? "Pair it in Quack." : "Open Quack to pair your dashboard.").font(.system(size: 12)).foregroundStyle(ink.sub)
            Spacer(minLength: 0)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .overlay(alignment: .bottomTrailing) { PixelDuck(bust: true).frame(height: small ? 80 : 104).offset(x: 6, y: 16) }
        .padding(16)
    }
}
#endif
