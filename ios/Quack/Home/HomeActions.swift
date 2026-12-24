import QuackKit
import SwiftUI

/// The person's favourite expressions, sounds, moves and combinations. The same ones as on the Drive screen.
struct HomeActions: View {
    var id: String
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    var body: some View {
        let _ = meter("actions")
        if let duck = flock.calm.duck(id) {
            let shown = model.shelf.shown(on: duck.about, sounds: model.settings?.sounds ?? [])
            HomeActionRow(duck: duck.about, pins: shown, able: Set(shown.filter { $0.isAble(duck) }.map(\.id)), playing: duck.live.control.effect).equatable()
        }
    }
}

private struct HomeActionRow: View, Equatable {
    var duck: About
    var pins: [DrivePin]
    var able: Set<String>
    var playing: String?
    @Environment(AppModel.self) private var model
    @Environment(\.dynamicTypeSize) private var type
    @State private var editing = false
    @State private var asked: DrivePin?
    static func == (a: Self, b: Self) -> Bool { a.duck == b.duck && a.pins == b.pins && a.able == b.able && a.playing == b.playing }

    var body: some View {
        HStack(alignment: .top, spacing: 8) {
            if pins.isEmpty {
                Text("Choose a few expressions, sounds and moves to have them here.").font(.subheadline).foregroundStyle(Theme.sub).padding(.leading, 20)
                Spacer(minLength: 0)
            } else if type.isAccessibilitySize {
                HomeFlow(spacing: 8) { ForEach(pins) { button($0) } }.padding(.leading, 20)
            } else {
                ScrollView(.horizontal) { HStack(spacing: 8) { ForEach(pins) { button($0) } } }
                    .scrollIndicators(.hidden).contentMargins(.leading, 20, for: .scrollContent).contentMargins(.trailing, 14, for: .scrollContent)
                    .mask { HStack(spacing: 0) { Color.black; LinearGradient(colors: [.black, .clear], startPoint: .leading, endPoint: .trailing).frame(width: 14) } }
                    .accessibilityLabel("Favourites")
            }
            Button { editing = true } label: {
                Image(systemName: "pencil").font(.body.weight(.medium)).foregroundStyle(Theme.green).frame(width: 44, height: 44).background(Theme.mint, in: .circle).contentShape(.circle)
            }
            .buttonStyle(.plain).padding(.trailing, 20)
            .accessibilityLabel("Edit favourites")
        }
        #if DEBUG
        .onAppear { if UserDefaults.standard.bool(forKey: "editing") { editing = true } }
        #endif
        .sheet(isPresented: $editing) { HomeActionEditor(duck: duck, shown: pins) }
        .confirmationDialog(asked.map { "\($0.label(on: duck))?" } ?? "", isPresented: Binding { asked != nil } set: { if !$0 { asked = nil } }, titleVisibility: .visible, presenting: asked) { pin in
            Button(pin.label(on: duck)) { play(pin) }
        } message: { pin in Text(warning(pin) ?? "") }
    }
    private func button(_ pin: DrivePin) -> some View {
        let on = playing == pin.name
        let can = able.contains(pin.id)
        return Button {
            // It says why it cannot, instead of doing nothing.
            if !can { model.say(model.flock?.whyNot ?? "\(duck.name) cannot do that now.", bad: true) } else if warning(pin) == nil { play(pin) } else { asked = pin }
        } label: {
            Label { Text(pin.label(on: duck)) } icon: { Image(systemName: pin.symbol).foregroundStyle(on ? Theme.onGreen : pin.tint) }
                .font(.subheadline.weight(.medium)).lineLimit(1)
                .foregroundStyle(on ? Theme.onGreen : Theme.ink)
                .padding(.horizontal, 14).frame(minHeight: 44)
                .background(on ? Theme.green : Theme.paper, in: .capsule)
                .overlay { Capsule().strokeBorder(Theme.line.opacity(on ? 0 : 0.7), lineWidth: 1) }
        }
        .buttonStyle(.plain)
        .opacity(can ? 1 : 0.45)
        .accessibilityHint(can ? pin.kindName : "Not possible now")
    }
    private func warning(_ pin: DrivePin) -> String? { pin.warning(on: duck, sitting: model.settings?.withPosture ?? []) }
    private func play(_ pin: DrivePin) {
        let id = duck.id
        model.send(pin.action, pin.parameters, to: { $0.id == id && pin.isAble($0) }, quiet: pin.kind == .face)
    }
}

/// Everything the duck can do, to choose from.
private struct HomeActionEditor: View {
    var duck: About
    var shown: [DrivePin]
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        NavigationStack {
            List {
                section("Expressions", duck.expressions.map { DrivePin(.face, $0) })
                section("Sounds", (model.settings?.sounds ?? []).map { DrivePin(.sound, $0) })
                section("Moves", duck.moves.map { DrivePin(.move, $0.name) })
                section("Your combinations", model.shelf.combos.map { DrivePin(.combo, $0.name, steps: $0.all) })
            }
            .navigationTitle("Favourites").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done", role: .confirm) { dismiss() } } }
        }
        .presentationDetents([.medium, .large])
    }
    @ViewBuilder private func section(_ title: LocalizedStringKey, _ pins: [DrivePin]) -> some View {
        if !pins.isEmpty {
            Section(title) {
                ForEach(pins) { pin in
                    let on = model.shelf.isPinned(pin, among: shown)
                    Button { model.shelf.toggle(pin, among: shown) } label: {
                        HStack {
                            Label { Text(pin.label(on: duck)).foregroundStyle(Theme.ink) } icon: { Image(systemName: pin.symbol).foregroundStyle(pin.tint) }
                            Spacer()
                            Image(systemName: on ? "checkmark.circle.fill" : "circle").foregroundStyle(on ? Theme.green : Theme.sub.opacity(0.5)).imageScale(.large)
                        }
                    }
                    .accessibilityAddTraits(on ? .isSelected : [])
                }
            }
        }
    }
}

private extension DrivePin {
    var symbol: String {
        switch kind { case .face: "face.smiling"; case .sound: "speaker.wave.2.fill"; case .move: "figure.dance"; case .combo: "list.number" }
    }
    var tint: Color { kind == .face ? Theme.amber : Theme.green }
    var kindName: LocalizedStringKey {
        switch kind { case .face: "Expression"; case .sound: "Sound"; case .move: "Move"; case .combo: "Combination" }
    }
}

/// Lays capsules out like words: as many in a line as fit.
struct HomeFlow: Layout {
    var spacing: CGFloat = 8
    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let rows = rows(proposal.width ?? .infinity, subviews)
        return CGSize(width: proposal.width ?? rows.map(\.width).max() ?? 0, height: rows.map(\.height).reduce(0, +) + spacing * CGFloat(max(0, rows.count - 1)))
    }
    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var y = bounds.minY
        for row in rows(bounds.width, subviews) {
            var x = bounds.minX
            for (i, size) in row.items {
                subviews[i].place(at: CGPoint(x: x, y: y + (row.height - size.height) / 2), proposal: ProposedViewSize(size))
                x += size.width + spacing
            }
            y += row.height + spacing
        }
    }
    private struct Row { var items: [(Int, CGSize)] = []; var width: CGFloat = 0, height: CGFloat = 0 }
    private func rows(_ width: CGFloat, _ subviews: Subviews) -> [Row] {
        var rows = [Row()]
        for (i, view) in subviews.enumerated() {
            var size = view.sizeThatFits(.unspecified)
            if size.width > width { size = view.sizeThatFits(ProposedViewSize(width: width, height: nil)) }
            if !rows[rows.count - 1].items.isEmpty, rows[rows.count - 1].width + spacing + size.width > width { rows.append(Row()) }
            let at = rows.count - 1
            rows[at].width += size.width + (rows[at].items.isEmpty ? 0 : spacing)
            rows[at].height = max(rows[at].height, size.height)
            rows[at].items.append((i, size))
        }
        return rows
    }
}
