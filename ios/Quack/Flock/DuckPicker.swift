import QuackKit
import SwiftUI

/// Chooses one duck or the whole flock. Goes in a toolbar.
struct DuckPicker: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    var body: some View {
        // The menu gets only what it shows: it would flicker if it were rebuilt with every live state.
        DuckMenu(ducks: flock.facts, focus: flock.calm.focus?.id, model: model).equatable()
    }
}

private struct DuckMenu: View, Equatable {
    let ducks: [DuckFacts]
    let focus: String?
    let model: AppModel
    nonisolated static func == (a: Self, b: Self) -> Bool { a.ducks == b.ducks && a.focus == b.focus }

    private var shown: DuckFacts? { ducks.first { $0.id == focus } }
    private var meant: Int { ducks.count(where: \.meant) }

    var body: some View {
        Menu {
            if ducks.count > 1 {
                Section {
                    Toggle(isOn: chosen(nil)) {
                        Text("All ducks")
                        if meant < ducks.count, focus == nil { Text("\(meant) of \(ducks.count) take part") }
                        Image(uiImage: Self.all)
                    }
                }
            }
            Section {
                ForEach(ducks) { duck in
                    Toggle(isOn: chosen(duck.id)) {
                        Text(duck.name)
                        Text(line(duck))
                        Image(uiImage: dot(duck.color))
                    }
                }
            }
            if ducks.count > 1, focus == nil {
                Section("Who takes part") {
                    ForEach(ducks) { duck in
                        Toggle(duck.name, isOn: Binding { duck.meant } set: { _ in model.toggle(duck.id) })
                    }
                    .menuActionDismissBehavior(.disabled)
                }
            }
            if model.tab != .flock {
                Section { Button("Manage ducks", systemImage: "slider.horizontal.3") { model.go(.flock) } }
            }
        } label: {
            HStack(spacing: 6) {
                StatusDot(online: shown?.online ?? ducks.contains { $0.online }, warn: shown?.warn ?? false)
                Text(title).font(.headline).fontDesign(.rounded).lineLimit(1)
                Image(systemName: "chevron.down").font(.caption2.weight(.bold)).foregroundStyle(Theme.sub)
            }
            .foregroundStyle(Theme.ink)
            .padding(.horizontal, 4)
        }
        .haptic(.selection, trigger: focus)
        .accessibilityLabel(shown.map { "\($0.name), \(line($0))" } ?? title)
        .accessibilityHint("Chooses which duck you see and control")
    }
    private var title: String {
        if let shown { return shown.name }
        if ducks.isEmpty { return "Ducks" }
        return meant == ducks.count ? "All ducks" : "\(meant) of \(ducks.count) ducks"
    }
    private func line(_ duck: DuckFacts) -> String {
        [duck.online && !duck.warn && !duck.doing.isEmpty ? duck.doing : duck.mood, duck.battery.map { "\($0)%" }, duck.isReal ? nil : "Simulated"]
            .compactMap(\.self).joined(separator: " · ")
    }
    private func chosen(_ id: String?) -> Binding<Bool> { Binding { focus == id } set: { _ in model.show(duck: id) } }
    /// Drawn, because in a menu VoiceOver reads the name iOS has for the symbol, “Large Grid”, instead of the words.
    private static let all: UIImage = {
        let symbol = UIImage(systemName: "square.grid.2x2.fill", withConfiguration: UIImage.SymbolConfiguration(textStyle: .body)) ?? UIImage()
        return UIGraphicsImageRenderer(size: symbol.size).image { _ in symbol.draw(at: .zero) }.withRenderingMode(.alwaysTemplate)
    }()
    /// Menus draw symbols in one colour; a finished picture keeps the duck's own.
    private func dot(_ shell: Shell) -> UIImage {
        UIGraphicsImageRenderer(size: CGSize(width: 22, height: 22)).image { _ in
            let circle = UIBezierPath(ovalIn: CGRect(x: 1.5, y: 1.5, width: 19, height: 19))
            UIColor(shell.color).setFill(); circle.fill()
            UIColor.gray.withAlphaComponent(0.6).setStroke(); circle.lineWidth = 1; circle.stroke()
        }.withRenderingMode(.alwaysOriginal)
    }
}
