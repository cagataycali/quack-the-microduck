import QuackKit
import SwiftUI

/// A real duck needs a person's yes before it may move: where it stands, and its battery.
struct EnableSheet: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    @Environment(\.dismiss) private var dismiss
    let ids: [String]
    @State private var keep = true

    var body: some View {
        let ducks = flock.facts.filter { ids.contains($0.id) }, real = ducks.filter(\.isReal)
        // With an older dashboard motion ends with this connection, unless the person wants it to stay.
        let asksToKeep = ids.contains { flock.calm.duck($0)?.live.control.shared == false }
        NavigationStack {
            Form {
                Section {
                    ForEach(ducks) { duck in
                        HStack(spacing: 12) {
                            DuckBadge(color: duck.color, size: 36)
                            VStack(alignment: .leading) {
                                Text(duck.name).font(.headline)
                                if duck.controlsTone == .warn, let holder = duck.controls { Text(holder).font(.caption).foregroundStyle(Theme.amberText) }
                                if duck.versionsDiffer {
                                    Text("The robot and the dashboard speak different versions. Check Care first.").font(.caption).foregroundStyle(Theme.amberText)
                                }
                            }
                            Spacer()
                            BatteryLabel(percent: duck.battery).font(.subheadline)
                        }
                        .accessibilityElement(children: .combine)
                    }
                } footer: {
                    Text("Check that \(real.count > 1 ? "each duck" : (real.first?.name ?? "the duck")) is on a clear, level floor and in sight. Keep people and pets away."
                         + (real.count > 1 ? " They all move at the same time, so leave room between them." : ""))
                }
                Section {
                    if asksToKeep { Toggle("Keep motion on until I switch it off", isOn: $keep) }
                } footer: {
                    Text((asksToKeep && !keep ? "Stop, a closed app, a fall or a lost link switches motion off again."
                          : "Motion is one switch for everybody who is signed in, and for agents. It stays on until somebody switches it off.")
                         + " Stop ends walking. It cannot cut the motors' power or interrupt a move that already runs.")
                }
            }
            .scrollContentBackground(.hidden)
            .safeAreaBar(edge: .bottom) {
                Button {
                    model.enable(ids, keep: keep); dismiss()
                } label: { Text("Switch motion on").font(.headline).frame(maxWidth: .infinity, minHeight: 34) }
                    .buttonStyle(.glassProminent)
                    .padding(.horizontal, 20).padding(.bottom, 8)
            }
            .navigationTitle("Switch motion on?")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel", systemImage: "xmark") { dismiss() } } }
        }
        .presentationDetents([.medium, .large])
    }
}

extension AppModel {
    /// Switches motion on. With an older dashboard it first takes over politely where another of the owner's screens holds the duck.
    func enable(_ ids: [String], keep: Bool? = nil) {
        guard let flock else { return }
        attempt {
            let ducks = ids.compactMap(flock.duck)
            for duck in ducks where duck.live.control.busy && !duck.live.control.guest { _ = try await flock.api.stop([duck.id], release: true) }
            if ducks.contains(where: { $0.live.control.busy }) { await flock.nextState() }
            return try await flock.enable(keep: keep, ids: ids)
        }
    }
}
