import QuackKit
import SwiftUI

/// Names a place, or takes its name away. Only agents can do either, so this writes to the agent and shows what it did.
struct NamingSheet: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    @Environment(\.dismiss) private var dismiss
    var id: String
    var job: NamingJob
    var state: MapState
    @State private var name = ""
    @State private var answer = ""
    @State private var failure: String?
    @State private var asking: Task<Void, Never>?
    @FocusState private var typing: Bool

    private var duckName: String { flock.about.first { $0.id == id }?.name ?? "The duck" }
    /// The preview's own command reader cannot name places, so asking it would do nothing.
    private var noModel: Bool { model.settings?.agent?.current?.id == "local" }
    private var removing: Bool { if case .remove = job { true } else { false } }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    switch job {
                    case .name(let spot):
                        TextField("Kitchen door", text: $name).font(.system(.title3, design: .rounded, weight: .semibold)).focused($typing).submitLabel(.send).onSubmit(ask)
                            .onChange(of: name) { _, new in if new.count > 40 { name = String(new.prefix(40)) } }
                        LabeledContent("Spot", value: MapLength.coordinates(spot) + " m").monospacedDigit()
                    case .remove(let place):
                        LabeledContent(place.name, value: MapLength.coordinates(place.spot) + " m").monospacedDigit()
                    }
                } footer: {
                    Text(removing ? "Only the name goes away. The map stays." : "Afterwards anyone can say “go to \(MapTrip.clean(name).isEmpty ? "kitchen door" : MapTrip.clean(name))”.")
                }
                Section {
                    Button(action: ask) {
                        HStack {
                            Label(removing ? "Ask the agent to remove it" : "Ask the agent to name it", systemImage: "sparkles")
                            if asking != nil { Spacer(); ProgressView() }
                        }
                    }
                    .disabled(asking != nil || noModel || (!removing && MapTrip.clean(name).isEmpty))
                    if !answer.isEmpty { Text(answer).font(.subheadline).foregroundStyle(Theme.sub) }
                    if let failure { Label(failure, systemImage: "exclamationmark.triangle.fill").font(.subheadline).foregroundStyle(Theme.amberText) }
                } footer: {
                    Text(noModel ? "This dashboard has no agent model yet. Choose one under Flock → Settings." :
                        "The dashboard lets only its agent name places, so this sends it a message. You find it in Talk, and it uses your model.")
                }
            }
            .navigationTitle(removing ? "Remove the name" : "Name this place").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark") { dismiss() } } }
        }
        .presentationDetents([.medium, .large])
        .onAppear { typing = !removing && !noModel }
        .onDisappear { asking?.cancel() }
        .onChange(of: done) { _, done in if done { finish() } }
    }

    /// The map itself says whether it worked, not the agent's words.
    private var done: Bool {
        guard asking != nil || !answer.isEmpty else { return false }
        let places = flock.duck(id)?.live.map?.places ?? []
        switch job {
        case .name(let spot): return places.contains { $0.name.lowercased() == MapTrip.clean(name).lowercased() && $0.spot.distance(to: spot) < 0.05 }
        case .remove(let place): return flock.duck(id)?.live.map != nil && !places.contains { $0.name == place.name }
        }
    }
    private func finish() {
        if case .name = job, let place = flock.duck(id)?.live.map?.places.first(where: { $0.name.lowercased() == MapTrip.clean(name).lowercased() }) {
            state.picked = .place(place); model.say("Named \(place.name)")
        } else { state.picked = nil; model.say("The name is gone") }
        dismiss()
    }
    private func ask() {
        guard asking == nil, !noModel else { return }
        let words: String
        switch job {
        case .name(let spot):
            guard !MapTrip.clean(name).isEmpty else { return }
            words = MapTrip.name(spot, name, duck: duckName)
        case .remove(let place): words = MapTrip.forget(place, duck: duckName)
        }
        typing = false; answer = ""; failure = nil
        asking = Task {
            defer { asking = nil }
            do {
                try await model.sharing { try await flock.api.permit(.messages) }
                var parts: [Part] = []
                for try await part in flock.api.ask(words, peer: flock.peer) {
                    Part.add(part, to: &parts)
                    answer = parts.compactMap { if case .text(let t) = $0 { t } else { nil } }.joined(separator: "\n")
                }
                try await Task.sleep(for: .seconds(1.5))
                if !done { failure = "The map did not change. The agent’s answer says why." }
            } catch is CancellationError {} catch { failure = error.localizedDescription }
        }
    }
}

/// Everything on the map as a list: names without room on the map, and how long ago things were seen.
struct MapList: View {
    @Environment(Flock.self) private var flock
    @Environment(\.dismiss) private var dismiss
    var id: String
    var state: MapState
    var body: some View {
        let map = flock.duck(id)?.live.map, here = flock.duck(id).flatMap { MapStatus.pose($0, grid: flock.grids[id])?.spot }
        let groups = SightingGroup.groups(map?.sightings ?? [], within: 0.35)
        NavigationStack {
            List {
                Section("Places") {
                    if map?.places.isEmpty != false { Text("No names yet. Tap a spot on the map to name it.").font(.subheadline).foregroundStyle(Theme.sub) }
                    ForEach(map?.places ?? []) { place in
                        row(place.name, away(here, place.spot) ?? MapLength.coordinates(place.spot), "mappin") { show(.place(place), place.spot) }
                    }
                }
                Section {
                    if groups.isEmpty { Text("Nothing in the last half hour.").font(.subheadline).foregroundStyle(Theme.sub) }
                    ForEach(groups) { g in
                        row(g.title, [MapAge.words(Date.now.timeIntervalSince1970 - g.newest.last), away(here, g.newest.spot)].compactMap { $0 }.joined(separator: " · "),
                            SightingIcon.symbol(g.newest.label)) { show(.sighting(g), g.newest.spot) }
                    }
                } header: { Text("Seen by its camera") } footer: {
                    Text("A real duck’s camera recognises people, animals and things while agents may use it. The map keeps the last half hour.")
                }
            }
            .navigationTitle("On the map").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done", systemImage: "checkmark") { dismiss() } } }
        }
        .presentationDetents([.medium, .large])
    }
    private func away(_ here: MapSpot?, _ spot: MapSpot) -> String? { here.map { MapLength.words($0.distance(to: spot)) + " away" } }
    private func show(_ picked: Picked, _ spot: MapSpot) {
        dismiss()
        state.framing = .free
        withAnimation(.smooth(duration: 0.5)) { state.camera = MapCamera(x: spot.x, y: spot.y, scale: max(state.camera.scale, 120)); state.picked = picked }
    }
    private func row(_ title: String, _ detail: String, _ symbol: String, _ act: @escaping () -> Void) -> some View {
        Button(action: act) {
            Label {
                VStack(alignment: .leading, spacing: 1) {
                    Text(title).foregroundStyle(Theme.ink)
                    Text(detail).font(.caption).foregroundStyle(Theme.sub).monospacedDigit()
                }
            } icon: { Image(systemName: symbol).foregroundStyle(symbol == "mappin" ? Theme.green : Theme.amberText) }
        }
    }
}
