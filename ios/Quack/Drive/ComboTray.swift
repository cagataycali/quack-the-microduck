import QuackKit
import SwiftUI

/// Chains what the duck can do into one performance: add, reorder, repeat, keep.
struct ComboTray: View {
    var deck: DriveDeck
    @Environment(Flock.self) private var flock
    @State private var naming = false
    @State private var writing = false
    @State private var text = ""

    var body: some View {
        let running = flock.calm.targets.lazy.compactMap(\.control.combo).first
        VStack(spacing: 10) {
            if let running { progress(running) } else {
                builder
                if !deck.combo.steps.isEmpty { steps } else { empty }
            }
        }
        .padding(.horizontal, 14).padding(.bottom, 10)
        .alert("Name this combo", isPresented: $naming) {
            TextField("Name", text: $text)
            Button("Save") { save() }.disabled(text.trimmingCharacters(in: .whitespaces).isEmpty)
            Button("Cancel", role: .cancel) {}
        } message: { Text("It stays on this phone. You can add it to your favourites.") }
        .alert("Write a step", isPresented: $writing) {
            TextField("turn left 45 degrees", text: $text).textInputAutocapitalization(.never).autocorrectionDisabled()
            Button("Add") { deck.combo.add(text) }
            Button("Cancel", role: .cancel) {}
        } message: { Text("In plain words, such as “walk forward 2”, “wait 1” or the name of a place on its map.") }
    }

    private var builder: some View {
        HStack(spacing: 8) {
            Menu {
                group("Moves", deck.moves.map(\.name)); group("Faces", deck.faces); group("Sounds", AppModel.shared.settings?.sounds ?? [])
                ForEach(DriveCombo.basics, id: \.title) { group($0.title, $0.steps) }
                Button("Write a step", systemImage: "keyboard") { text = ""; writing = true }
            } label: { Label("Add step", systemImage: "plus").font(.subheadline.weight(.semibold)).frame(minHeight: 32) }
                .menuOrder(.fixed).buttonStyle(.glass)
            Spacer(minLength: 0)
            if !deck.combo.steps.isEmpty {
                Menu {
                    Picker("Repeat", selection: Bindable(deck).combo.times) { ForEach(1...deck.combo.mostTimes, id: \.self) { Text($0 == 1 ? "Once" : "\($0) times").tag($0) } }
                    Button("Save", systemImage: "square.and.arrow.down") { text = deck.combo.name; naming = true }
                    Button("Clear", systemImage: "trash", role: .destructive) { withAnimation { deck.combo = DriveCombo() } }
                } label: { Label(deck.combo.times > 1 ? "×\(deck.combo.times)" : "More", systemImage: deck.combo.times > 1 ? "repeat" : "ellipsis").font(.subheadline.weight(.semibold)).frame(minHeight: 32) }
                    .buttonStyle(.glass)
                Button { deck.run(deck.combo.all) } label: { Label("Play", systemImage: "play.fill").font(.subheadline.weight(.semibold)).frame(minHeight: 32) }
                    .buttonStyle(.glassProminent).disabled(!flock.calm.targets.contains { $0.free && !$0.control.driving })
            }
        }
    }
    private func group(_ title: String, _ names: [String]) -> some View {
        Menu(LocalizedStringKey(title)) { ForEach(names, id: \.self) { name in Button(deck.stepName(name)) { withAnimation(.snappy) { deck.combo.add(name) } } } }.disabled(names.isEmpty)
    }
    private var steps: some View {
        List {
            ForEach(Array(deck.combo.steps.enumerated()), id: \.offset) { i, step in
                HStack(spacing: 12) {
                    Text("\(i + 1)").font(.footnote.weight(.semibold)).monospacedDigit().foregroundStyle(Theme.faint).frame(minWidth: 18)
                    Text(deck.stepName(step)).font(.subheadline.weight(.medium))
                }
                .listRowBackground(Color.clear).listRowInsets(.init(top: 0, leading: 4, bottom: 0, trailing: 4))
            }
            .onMove { deck.combo.move(from: $0, to: $1) }
            .onDelete { deck.combo.steps.remove(atOffsets: $0) }
        }
        .listStyle(.plain).scrollContentBackground(.hidden).environment(\.editMode, .constant(.active)).environment(\.defaultMinListRowHeight, 42)
    }
    @ViewBuilder private var empty: some View {
        if deck.shelf.combos.isEmpty {
            DriveEmpty(symbol: DriveTray.combo.symbol, text: "Chain moves, faces, sounds and steps into one performance.") { EmptyView() }
        } else {
            ScrollView {
                VStack(spacing: 8) {
                    ForEach(deck.shelf.combos) { combo in
                        let pin = DrivePin(.combo, combo.name, steps: combo.all)
                        HStack(spacing: 0) {
                            Button { withAnimation(.snappy) { deck.combo = combo } } label: {
                                VStack(alignment: .leading, spacing: 1) {
                                    Text(combo.name).font(.subheadline.weight(.semibold))
                                    Text(combo.steps.map(deck.stepName).joined(separator: ", ") + (combo.times > 1 ? " ×\(combo.times)" : "")).font(.caption).foregroundStyle(Theme.faint).lineLimit(1)
                                }
                                .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading).contentShape(.rect)
                            }
                            .buttonStyle(.plain).accessibilityHint("Opens it for changes")
                            Button { deck.run(combo.all) } label: { Image(systemName: "play.fill").foregroundStyle(Theme.green).frame(width: 44, height: 44).contentShape(.rect) }
                                .buttonStyle(.plain).disabled(!deck.canPlay(pin)).accessibilityLabel("Play \(combo.name)")
                        }
                        .padding(.leading, 14).padding(.vertical, 4)
                        .background(.primary.opacity(0.1), in: .rect(cornerRadius: 16))
                        .contextMenu {
                            DrivePinButton(deck: deck, pin: pin)
                            Button("Delete", systemImage: "trash", role: .destructive) { withAnimation { deck.shelf.remove(combo) } }
                        }
                    }
                }
            }
        }
    }
    private func progress(_ combo: Control.Combo) -> some View {
        ScrollViewReader { scroll in
            ScrollView {
                VStack(alignment: .leading, spacing: 4) {
                    ForEach(Array(combo.steps.enumerated()), id: \.offset) { i, step in
                        HStack(spacing: 12) {
                            Image(systemName: i < combo.at ? "checkmark.circle.fill" : i == combo.at ? "play.circle.fill" : "circle")
                                .foregroundStyle(i <= combo.at ? AnyShapeStyle(Theme.green) : AnyShapeStyle(Theme.faint)).symbolEffect(.pulse, isActive: i == combo.at)
                            Text(step.titled).font(.subheadline.weight(i == combo.at ? .bold : .regular)).foregroundStyle(i < combo.at ? .secondary : .primary)
                            Spacer()
                        }
                        .frame(minHeight: 34).id(i).accessibilityElement(children: .combine)
                    }
                }
            }
            .onChange(of: combo.at) { _, at in withAnimation { scroll.scrollTo(at, anchor: .center) } }
        }
        .safeAreaInset(edge: .bottom) { ProgressView(value: Double(combo.at), total: Double(max(1, combo.steps.count))).tint(Theme.green).animation(.snappy, value: combo.at) }
    }
    private func save() {
        var combo = deck.combo
        combo.name = text.trimmingCharacters(in: .whitespacesAndNewlines)
        deck.shelf.save(combo); deck.combo = combo
        AppModel.shared.say("Saved")
    }
}
