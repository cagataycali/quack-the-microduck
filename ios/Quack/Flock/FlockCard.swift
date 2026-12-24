import QuackKit
import SwiftUI

/// What a card or the group row asks the screen to do.
enum FlockRequest: Hashable {
    case open(String), stop([String]), enable([String]), release([String]), edit(String), care(String), telemetry(String)
}

/// One duck in the control room: how it is, who holds it, what its agents do, and Stop.
struct FlockCard: View {
    @Environment(Flock.self) private var flock
    let id: String
    var several: Bool
    var agents: AgentsInfo?
    @Binding var watched: String?
    let ask: (FlockRequest) -> Void
    var body: some View {
        if let facts = flock.facts(id) {
            CardFace(facts: facts, several: several, watching: watched == id, thinker: thinker,
                     call: agents?.voice.devices.contains { $0.slug == id && $0.active } == true, watched: $watched, ask: ask).equatable()
        }
    }
    private var thinker: String? {
        guard let t = agents?.thinkers[id], t.on || t.listening || !t.live.isEmpty else { return nil }
        return !t.error.isEmpty ? "Thinker needs a look" : t.thinking ? "Thinking" : "Thinker on"
    }
}

private struct CardFace: View, Equatable {
    @Environment(AppModel.self) private var model
    @Environment(\.dynamicTypeSize) private var type
    let facts: DuckFacts
    let several, watching: Bool
    let thinker: String?
    let call: Bool
    @Binding var watched: String?
    let ask: (FlockRequest) -> Void
    nonisolated static func == (a: Self, b: Self) -> Bool {
        a.facts == b.facts && a.several == b.several && a.watching == b.watching && a.thinker == b.thinker && a.call == b.call
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            if watching {
                CardPicture(id: facts.id, name: facts.name) { withAnimation(.snappy) { watched = nil } }
                    .transition(.opacity)
            }
            VStack(alignment: .leading, spacing: 12) {
                header
                if hasChips { chips }
                actions
            }
            .padding(14)
        }
        .background(Theme.paper)
        .clipShape(.rect(cornerRadius: Theme.radius))
        .overlay {
            RoundedRectangle(cornerRadius: Theme.radius)
                .strokeBorder(several && facts.meant ? Theme.green.opacity(0.75) : Theme.line, lineWidth: several && facts.meant ? 1.5 : 1)
        }
        .contextMenu { menu }
        .haptic(.selection, trigger: facts.meant)
        .accessibilityElement(children: .contain)
        .accessibilityLabel(facts.name)
    }

    private var header: some View {
        HStack(alignment: type.isAccessibilitySize ? .top : .center, spacing: 12) {
            Button { ask(.open(facts.id)) } label: {
                HStack(spacing: 12) {
                    DuckBadge(color: facts.color, size: 46)
                        .overlay(alignment: .bottomTrailing) {
                            StatusDot(online: facts.online, warn: facts.warn).padding(3).background(Theme.paper, in: .circle)
                        }
                    VStack(alignment: .leading, spacing: 2) {
                        FlowRow(spacing: 6) {
                            Text(facts.name).font(.title3.weight(.semibold)).fontDesign(.rounded).foregroundStyle(Theme.ink).multilineTextAlignment(.leading)
                            Text(facts.isReal ? "Real" : "Simulated")
                                .font(.caption2.weight(.semibold))
                                .foregroundStyle(facts.isReal ? Theme.amberText : Theme.sub)
                                .padding(.horizontal, 7).padding(.vertical, 3)
                                .background(facts.isReal ? Theme.cream : Theme.base, in: .capsule)
                                .padding(.top, 2)
                        }
                        Text(facts.status)
                            .font(.subheadline)
                            .foregroundStyle(facts.warn ? Theme.amberText : Theme.sub)
                            .lineLimit(type.isAccessibilitySize ? 4 : 2)
                            .multilineTextAlignment(.leading)
                            .contentTransition(.opacity)
                    }
                    Spacer(minLength: 0)
                }
                .contentShape(.rect)
            }
            .buttonStyle(.plain)
            .accessibilityLabel("\(facts.name), \(facts.isReal ? "real" : "simulated") duck, \(facts.status)")
            .accessibilityHint("Opens \(facts.name) in the Duck tab")
            VStack(alignment: .trailing, spacing: 6) {
                if several {
                    Button { withAnimation(.snappy) { model.toggle(facts.id) } } label: {
                        Image(systemName: facts.meant ? "checkmark.circle.fill" : "circle")
                            .font(.title2)
                            .foregroundStyle(facts.meant ? Theme.green : Theme.sub.opacity(0.6))
                            .contentTransition(.symbolEffect(.replace))
                            .frame(minWidth: 44, minHeight: 32, alignment: .trailing)
                            .contentShape(.rect)
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("Commands go to \(facts.name)")
                    .accessibilityAddTraits(facts.meant ? [.isToggle, .isSelected] : .isToggle)
                }
                BatteryLabel(percent: facts.battery).font(.caption.weight(.medium)).labelStyle(.titleAndIcon).fixedSize()
            }
        }
    }

    private var hasChips: Bool { facts.controls != nil || thinker != nil || call || facts.versionsDiffer }
    private var chips: some View {
        FlowRow {
            if let controls = facts.controls {
                FactChip(text: controls, symbol: facts.controlsTone == .warn ? "person.fill" : "power", tone: facts.controlsTone)
            }
            if let thinker { FactChip(text: thinker, symbol: "brain", tone: thinker.hasSuffix("look") ? .warn : .good) }
            if call { FactChip(text: "In a call", symbol: "phone.fill", tone: .good) }
            if facts.versionsDiffer { FactChip(text: "Versions differ", symbol: "exclamationmark.triangle.fill", tone: .warn) }
        }
    }

    private var actions: some View {
        FlowRow(spacing: 8) {
            if facts.canTake {
                Button(facts.controlsTone == .warn ? "Take over" : "Switch motion on", systemImage: "power") { ask(.enable([facts.id])) }
                    .accessibilityLabel(facts.controlsTone == .warn ? "Take over the controls of \(facts.name)" : "Switch motion on for \(facts.name)")
            } else if facts.online {
                Button("Drive", systemImage: "gamecontroller.fill") { model.show(duck: facts.id); model.go(.drive) }
                    .accessibilityLabel("Drive \(facts.name)")
            }
            if !watching, facts.online {
                Button("Look", systemImage: "video.fill") { withAnimation(.snappy) { watched = facts.id } }
                    .accessibilityLabel("Show what \(facts.name) sees")
            }
            Menu { menu } label: { Image(systemName: "ellipsis").frame(minHeight: 20) }
                .accessibilityLabel("More for \(facts.name)")
            // The bar below stops every duck at any time. This one comes last: when it goes, no other button takes its place under a finger.
            if facts.moves {
                Button("Stop", systemImage: "stop.fill") { ask(.stop([facts.id])) }
                    .tint(Theme.stop)
                    .accessibilityLabel("Stop \(facts.name)")
            }
        }
        .font(.subheadline.weight(.medium))
        .buttonStyle(.bordered)
        .buttonBorderShape(.capsule)
        .tint(Theme.green)
    }

    @ViewBuilder private var menu: some View {
        Button("Stop \(facts.name)", systemImage: "stop.fill", role: .destructive) { ask(.stop([facts.id])) }
        if facts.canRelease { Button("Switch motion off", systemImage: "power") { ask(.release([facts.id])) } }
        Divider()
        Button("Open \(facts.name)", systemImage: "bird") { ask(.open(facts.id)) }
        Button("Care", systemImage: "heart") { ask(.care(facts.id)) }
        Button("Telemetry", systemImage: "waveform.path.ecg") { ask(.telemetry(facts.id)) }
        Divider()
        Button("Duck settings", systemImage: "slider.horizontal.3") { ask(.edit(facts.id)) }
    }
}

/// The live picture of the one watched duck: its camera, or its 3D twin when it has no picture.
private struct CardPicture: View {
    @Environment(Flock.self) private var flock
    let id, name: String
    let close: () -> Void
    var body: some View {
        if let duck = flock.duck(id) {
            ZStack {
                if duck.live.camera { CameraView(duck: duck, boxes: false) } else { TwinView(duck: duck, interactive: false) }
            }
            .frame(maxWidth: .infinity)
            .aspectRatio(16 / 10, contentMode: .fit)
            .clipped()
            .allowsHitTesting(false)
            .overlay(alignment: .topLeading) {
                Label(!duck.live.online ? "Offline" : duck.live.camera ? (duck.isReal ? "Live" : "Simulation") : "Twin", systemImage: duck.live.camera ? "video.fill" : "cube.fill")
                    .font(.caption.weight(.semibold))
                    .padding(.horizontal, 10).padding(.vertical, 6)
                    .glassEffect(.regular, in: .capsule)
                    .padding(10)
            }
            .overlay(alignment: .topTrailing) {
                Button(action: close) { Image(systemName: "xmark").font(.caption.weight(.bold)).frame(width: 32, height: 32).contentShape(.circle) }
                    .buttonStyle(.plain)
                    .glassEffect(.regular.interactive(), in: .circle)
                    .padding(8)
                    .accessibilityLabel("Close the picture of \(name)")
            }
        }
    }
}
