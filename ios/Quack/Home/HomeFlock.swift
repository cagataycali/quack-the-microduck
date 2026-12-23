import QuackKit
import SwiftUI

/// All ducks at once, on one floor. A tap opens one.
struct HomeFlock: View {
    @Environment(Flock.self) private var flock
    @Environment(\.dynamicTypeSize) private var type
    var body: some View {
        ScrollView {
            HomeStack(spacing: 20) {
                HomeArena()
                Group {
                    ControlsNotice()
                    VStack(spacing: 0) {
                        ForEach(flock.about) { duck in
                            HomeBird(id: duck.id)
                            if duck.id != flock.about.last?.id { Divider().padding(.leading, 56) }
                        }
                    }
                    .background(Theme.paper, in: .rect(cornerRadius: Theme.radius))
                    if type.isAccessibilitySize { AskBar().padding(.horizontal, -12) }
                }
                .padding(.horizontal, 20)
            }
            .frame(maxWidth: 760)
            .frame(maxWidth: .infinity)
            .padding(.bottom, 20)
        }
        .ignoresSafeArea(edges: .top)
        .scrollIndicators(.hidden)
        .scrollDismissesKeyboard(.interactively)
        .safeAreaInset(edge: .bottom, spacing: 0) { if !type.isAccessibilitySize { HomeAsk() } }
    }
}

private struct HomeArena: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    var body: some View {
        let _ = meter("arena")
        ArenaView(ducks: flock.ducks, meant: Set(flock.calm.targets.map(\.id)), headroom: 100) { model.show(duck: $0) }
            .containerRelativeFrame(.vertical) { height, _ in min(680, max(320, height * 0.6)) }
            .overlay(alignment: .bottom) { HomeFade() }
    }
}

/// One duck in the list: how it is, whether it takes part, and the way to it.
private struct HomeBird: View {
    var id: String
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    var body: some View {
        if let duck = flock.duck(id) {
            let doing = duck.doings(calls: flock.calls, working: flock.working).first
            Line(id: id, name: duck.name, color: duck.about.color, real: duck.isReal, mood: duck.mood.text, warn: duck.mood.warn, battery: duck.live.online ? duck.battery : nil,
                 doing: doing.map { $0.detail.isEmpty ? $0.title : $0.title + " · " + $0.detail } ?? "", meant: !flock.left.contains(id)).equatable()
        }
    }
    private struct Line: View, Equatable {
        var id, name: String
        var color: Shell
        var real: Bool
        var mood: String
        var warn: Bool
        var battery: Int?
        var doing: String
        var meant: Bool
        @Environment(AppModel.self) private var model
        @Environment(Flock.self) private var flock
        @Environment(\.dynamicTypeSize) private var type
        static func == (a: Self, b: Self) -> Bool {
            a.id == b.id && a.name == b.name && a.color == b.color && a.real == b.real && a.mood == b.mood && a.warn == b.warn
                && a.battery == b.battery && a.doing == b.doing && a.meant == b.meant
        }
        var body: some View {
            HStack(spacing: 14) {
                Button { withAnimation(.snappy) { flock.toggle(id) } } label: {
                    Image(systemName: meant ? "checkmark.circle.fill" : "circle").font(.title3).foregroundStyle(meant ? Theme.green : Theme.sub.opacity(0.6))
                        .frame(minWidth: 44, minHeight: 44).contentShape(.rect)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(meant ? "\(name) takes part" : "\(name) is left out")
                .accessibilityHint("Commands for all ducks go to those who take part")
                Button { model.show(duck: id) } label: {
                    HStack(spacing: 10) {
                        VStack(alignment: .leading, spacing: 2) {
                            HStack(spacing: 7) {
                                Text(name).font(.headline).foregroundStyle(Theme.ink).lineLimit(1)
                                Circle().fill(color.color).stroke(Theme.ink.opacity(0.25), lineWidth: 0.5).frame(width: 11, height: 11)
                                if real { Text("Real").fixedSize().font(.caption2.weight(.semibold)).padding(.horizontal, 7).padding(.vertical, 2).background(Theme.amber.opacity(0.22), in: .capsule).foregroundStyle(Theme.ink) }
                            }
                            Text(doing.isEmpty ? mood : doing).font(.subheadline).foregroundStyle(warn ? Theme.amberText : Theme.sub).lineLimit(type.isAccessibilitySize ? 3 : 1).multilineTextAlignment(.leading)
                            if type.isAccessibilitySize { BatteryLabel(percent: battery).font(.footnote) }
                        }
                        Spacer(minLength: 4)
                        if !type.isAccessibilitySize { BatteryLabel(percent: battery).font(.footnote) }
                        Image(systemName: "chevron.right").font(.footnote.weight(.bold)).foregroundStyle(Theme.sub.opacity(0.6))
                    }
                    .contentShape(.rect)
                }
                .buttonStyle(.plain)
                .accessibilityElement(children: .combine)
                .accessibilityHint("Opens this duck")
            }
            .padding(.leading, 6).padding(.trailing, 16).padding(.vertical, 10)
        }
    }
}
