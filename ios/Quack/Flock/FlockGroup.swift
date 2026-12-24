import QuackKit
import SwiftUI

/// Commands for all chosen ducks at once. Everything in it comes from the ducks and the dashboard.
struct FlockGroup: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    let ask: (FlockRequest) -> Void
    var body: some View {
        let targets = flock.calm.targets, able = targets.filter(\.ready)
        GroupFace(state: .init(
            ducks: flock.facts, able: able.count, blocked: able.isEmpty,
            canSit: able.contains { $0.live.seat == false }, canStand: able.contains { $0.live.seat == true },
            expressions: Self.unique(able.flatMap(\.about.expressions)), moves: Self.unique(able.flatMap { $0.about.moves.map(\.name) }),
            sounds: model.settings?.sounds ?? [], posture: model.settings?.withPosture ?? []), ask: ask).equatable()
    }
    /// Each once, in the order they came.
    static func unique(_ all: [String]) -> [String] { var seen = Set<String>(); return all.filter { seen.insert($0).inserted } }
}

private struct GroupFace: View, Equatable {
    struct Facts: Equatable {
        var ducks: [DuckFacts]
        var able: Int
        var blocked, canSit, canStand: Bool
        var expressions, moves, sounds, posture: [String]
        var meant: [DuckFacts] { ducks.filter(\.meant) }
    }
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    let state: Facts
    let ask: (FlockRequest) -> Void
    @State private var sitting: String?
    @State private var risky: Move?
    nonisolated static func == (a: Self, b: Self) -> Bool { a.state == b.state }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(alignment: .firstTextBaseline) {
                VStack(alignment: .leading, spacing: 2) {
                    Text("Together").font(.headline).fontDesign(.rounded)
                    Text(summary).font(.subheadline).foregroundStyle(Theme.sub).fixedSize(horizontal: false, vertical: true)
                }
                Spacer(minLength: 8)
                Menu {
                    Button("Every duck", systemImage: "checkmark.circle") { choose { _ in true } }
                    if state.ducks.contains(where: \.isReal), state.ducks.contains(where: { !$0.isReal }) {
                        Button("Real ducks", systemImage: "bird") { choose(\.isReal) }
                        Button("Simulated ducks", systemImage: "cube") { choose { !$0.isReal } }
                    }
                    Button("Ducks that are online", systemImage: "wifi") { choose(\.online) }
                    Button("None", systemImage: "circle") { choose { _ in false } }
                    let held = state.meant.filter(\.canRelease).map(\.id)
                    if !held.isEmpty {
                        Divider()
                        Button("Switch motion off for \(names(held))", systemImage: "power") { ask(.release(held)) }
                    }
                } label: { Text("Choose").font(.subheadline.weight(.medium)) }
            }
            ScrollView(.horizontal) {
                HStack(spacing: 8) { commands }
                    .font(.subheadline.weight(.medium))
                    .buttonStyle(.bordered).buttonBorderShape(.capsule).tint(Theme.green)
                    .padding(.horizontal, 16)
            }
            .scrollIndicators(.hidden)
            .padding(.horizontal, -16)
            if state.blocked, !state.meant.isEmpty { ControlsNotice() }
        }
        .padding(16)
        .background(Theme.paper, in: .rect(cornerRadius: Theme.radius))
        .overlay { RoundedRectangle(cornerRadius: Theme.radius).strokeBorder(Theme.line) }
        .clipShape(.rect(cornerRadius: Theme.radius))
        .confirmationDialog("“\(sitting?.titled ?? "")” also makes them sit down", isPresented: .init { sitting != nil } set: { if !$0 { sitting = nil } }, titleVisibility: .visible) {
            Button("Play it") { if let sitting { express(sitting) } }
        } message: { Text("Check the space around \(names) first.") }
        .confirmationDialog("\(risky?.label ?? "This move") fell over in its rehearsal", isPresented: .init { risky != nil } set: { if !$0 { risky = nil } }, titleVisibility: .visible) {
            Button("Run it anyway", role: .destructive) { if let risky { run(risky.name) } }
        } message: { Text("Keep a hand near \(names).") }
    }

    @ViewBuilder private var commands: some View {
        // The bar below stops every duck. This one is for a part of them.
        if !state.meant.isEmpty, state.meant.count < state.ducks.count {
            Button(state.meant.count == 1 ? "Stop \(state.meant[0].name)" : "Stop \(state.meant.count)", systemImage: "stop.fill") { ask(.stop(state.meant.map(\.id))) }.tint(Theme.stop)
        }
        // With nobody able to move, the notice below has this button.
        let off = state.meant.filter(\.canTake).map(\.id)
        if !off.isEmpty, !state.blocked { Button(off.count == 1 ? "Switch motion on" : "Switch motion on for \(off.count)", systemImage: "power") { ask(.enable(off)) }.accessibilityLabel("Switch motion on for \(names(off))") }
        Group {
            Button("Drive", systemImage: "gamecontroller.fill") { model.go(.drive) }
            if state.canSit { Button("Sit", systemImage: "arrow.down.to.line") { model.send("seat", ["name": "sit"]) { $0.ready && $0.live.seat == false } } }
            if state.canStand { Button("Stand", systemImage: "arrow.up.to.line") { model.send("seat", ["name": "stand"]) { $0.ready && $0.live.seat == true } } }
            if !state.expressions.isEmpty {
                Menu("Expression", systemImage: "face.smiling") {
                    ForEach(state.expressions, id: \.self) { name in
                        Button(name.titled) { if state.posture.contains(name) { sitting = name } else { express(name) } }
                    }
                }
            }
            if !state.moves.isEmpty {
                Menu("Move", systemImage: "figure.dance") {
                    ForEach(state.moves, id: \.self) { name in Button(move(name)?.label ?? name.titled) { play(name) } }
                }
            }
            if !state.sounds.isEmpty {
                Menu("Sound", systemImage: "speaker.wave.2.fill") {
                    ForEach(state.sounds, id: \.self) { name in Button(name.titled) { model.send("sound", ["name": .string(name)]) } }
                }
            }
        }
        .disabled(state.blocked)
    }
    private var summary: String {
        let meant = state.meant
        if meant.isEmpty { return "Tick the ducks you want to control." }
        if meant.count == state.ducks.count { return "Commands go to all \(meant.count) ducks." }
        return "Commands go to \(names)."
    }
    private func names(_ ids: [String]) -> String { state.meant.filter { ids.contains($0.id) }.map(\.name).formatted(.list(type: .and)) }
    private var names: String { state.meant.map(\.name).formatted(.list(type: .and)) }
    private func choose(_ which: (DuckFacts) -> Bool) { withAnimation(.snappy) { model.mean(Set(state.ducks.filter(which).map(\.id))) } }
    private func express(_ name: String) { model.send("express", ["name": .string(name)]) { $0.free && $0.about.expressions.contains(name) } }
    private func move(_ name: String) -> Move? { flock.calm.targets.lazy.compactMap { $0.about.moves.first { $0.name == name } }.first }
    private func play(_ name: String) {
        // A simulated duck may fall as often as it likes.
        let doubt = flock.targets.filter { $0.isReal && $0.ready }.compactMap { $0.about.moves.first { $0.name == name && !$0.trusted } }.first
        if let doubt { risky = doubt } else { run(name) }
    }
    private func run(_ name: String) { model.send("move", ["name": .string(name)]) { d in d.ready && d.about.moves.contains { $0.name == name } } }
}
