import QuackKit
import SwiftUI

/// A real duck needs a person's yes before it may move: where it stands, its battery, and whether the controls stay on.
struct EnableSheet: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    @Environment(\.dismiss) private var dismiss
    let ids: [String]
    @State private var keep = true

    var body: some View {
        let ducks = flock.facts.filter { ids.contains($0.id) }, real = ducks.filter(\.isReal)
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
                    Toggle("Keep controls on until I release them", isOn: $keep)
                } footer: {
                    Text((keep ? "You and the agents keep control through Stop, a closed app, a short loss of signal or a fall. Commands wait while the duck is unsafe or out of touch."
                          : "Stop, a closed app, a fall or a lost link turns the controls off until you enable them again.")
                         + " Stop ends walking. It cannot cut the motors' power or interrupt a move that already runs.")
                }
            }
            .scrollContentBackground(.hidden)
            .safeAreaBar(edge: .bottom) {
                Button {
                    model.enable(ids, keep: keep); dismiss()
                } label: { Text("Enable controls").font(.headline).frame(maxWidth: .infinity, minHeight: 34) }
                    .buttonStyle(.glassProminent)
                    .padding(.horizontal, 20).padding(.bottom, 8)
            }
            .navigationTitle(ducks.count == 1 ? "Enable \(ducks[0].name)?" : "Enable \(ducks.count) ducks?")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel", systemImage: "xmark") { dismiss() } } }
        }
        .presentationDetents([.medium, .large])
    }
}

extension AppModel {
    /// Switches the controls on, and takes them over politely where another of the owner's screens holds them.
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
