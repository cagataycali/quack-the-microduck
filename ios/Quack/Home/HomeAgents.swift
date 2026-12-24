import QuackKit
import SwiftUI

/// Voice and the Thinker: whether they are on, and the switch.
struct HomeAgents: View {
    var id: String
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    @Environment(\.dynamicTypeSize) private var type
    @State private var info: AgentsInfo?
    @State private var trouble = ""
    @State private var busy = false
    @State private var asks = false

    private var name: String { flock.about.first { $0.id == id }?.name ?? "The duck" }
    private var thinker: ThinkerInfo? { info?.thinkers[id] }

    var body: some View {
        let _ = meter("agents")
        VStack(alignment: .leading, spacing: 12) {
            HomeTitle("Agents") { NavigationLinkButton("All agents") { model.go(.agents) } }
            let stack = type.isAccessibilitySize ? AnyLayout(VStackLayout(spacing: 12)) : AnyLayout(HStackLayout(spacing: 12))
            stack {
                tile("Voice", "waveform", voiceText, on: model.voice.isOn, live: model.voice.state == .on, enabled: model.voice.isOn || info?.locked == false && info?.voice.ready == true, open: .call) { on in
                    if on { model.voice.start(); model.go(.call) } else { model.voice.stop() }
                }
                tile("Thinker", "brain", thinkerText, on: thinker?.on == true, live: thinker?.thinking == true, enabled: !busy && thinker != nil && info?.locked == false && (info?.model == true || thinker?.on == true), open: .agents) { on in
                    if on { wantThinker() } else { switchThinker(false) }
                }
            }
            .fixedSize(horizontal: false, vertical: true)
        }
        // Agents change when somebody works or the conversation moves; a slow look catches the rest.
        .task(id: "\(id) \(flock.working) \(flock.connection == .open)") {
            while !Task.isCancelled {
                await load()
                try? await Task.sleep(for: .seconds(trouble.isEmpty ? 20 : 6))
            }
        }
        .confirmationDialog("Let \(name) think for itself?", isPresented: $asks, titleVisibility: .visible) {
            Button("Turn the Thinker on") { switchThinker(true) }
            Button("Choose its settings first") { model.go(.agents) }
        } message: { Text(costs) }
    }

    // MARK: Words

    private var voiceText: String {
        switch model.voice.state {
        case .connecting: return "Calling…"
        case .on: return model.voice.line.isEmpty ? "On a call" : model.voice.line
        case .ended(let why) where !why.isEmpty: return why
        default: break
        }
        guard let info else { return trouble.isEmpty ? "Looking…" : trouble }
        if info.locked { return "Not available in a local preview" }
        if let device = info.voice.devices.first(where: { $0.slug == id }), device.active { return "\(name) is in a call" }
        return info.voice.ready ? "Call and talk" : "Needs a voice key"
    }
    private var thinkerText: String {
        guard let info, let t = thinker else { return trouble.isEmpty ? "Looking…" : trouble }
        if info.locked { return "Not available in a local preview" }
        if !t.error.isEmpty { return t.error }
        if t.thinking { return "Thinking now" }
        if !t.on { return info.model ? "Off" : "Needs a model" }
        if !t.last.isEmpty { return t.last }
        return t.next > 0 ? "Next look at " + Date(timeIntervalSince1970: t.next).formatted(date: .omitted, time: .shortened) : "On"
    }
    private var costs: String {
        let minutes = thinker?.minutes ?? 0
        if flock.api.dashboard.isDemo { return "The demo's thoughts are written in advance. Nothing is sent or billed." }
        return (minutes == 0 ? "It looks around all the time" : "It looks around every \(minutes) minutes")
            + ", also while Quack is closed, and each look uses your paid model key. It moves only where you allowed that."
    }

    // MARK: Doing

    private func load() async {
        do { take(try await flock.api.agents()); trouble = "" } catch is CancellationError {} catch { if info == nil { trouble = error.localizedDescription } }
    }
    private func take(_ found: AgentsInfo) {
        if info != found { withAnimation(.snappy) { info = found } }
        GlanceKeeper.shared.agents = found
    }
    /// The first time, the question about the AI service also says what it costs, so there is one question and not two.
    private func wantThinker() {
        Task {
            do {
                guard let sharing = try await flock.api.unasked(.thinker) else { asks = true; return }
                if await model.allows(sharing, note: costs) { switchThinker(true) }
            } catch { model.say(error.localizedDescription, bad: true) }
        }
    }
    private func switchThinker(_ on: Bool) {
        guard var wish = thinker?.settings else { return }
        wish.on = on; busy = true
        Task {
            do { take(try await model.sharing { try await flock.api.set(thinker: wish, for: id) }) } catch is CancellationError {} catch { model.say(error.localizedDescription, bad: true) }
            busy = false
        }
    }

    private func tile(_ title: LocalizedStringKey, _ symbol: String, _ text: String, on: Bool, live: Bool, enabled: Bool, open: Screen, set: @escaping (Bool) -> Void) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Image(systemName: symbol).font(.title3.weight(.semibold)).foregroundStyle(on ? Theme.green : Theme.sub)
                    .symbolEffect(.variableColor.iterative, isActive: live)
                    .frame(minWidth: 30, minHeight: 30, alignment: .leading)
                Spacer()
                Toggle(title, isOn: Binding { on } set: { set($0) }).labelsHidden().tint(Theme.green).disabled(!enabled)
            }
            Button { model.go(open) } label: {
                VStack(alignment: .leading, spacing: 3) {
                    Text(title).font(.headline).foregroundStyle(Theme.ink)
                    Text(text).font(.footnote).foregroundStyle(Theme.sub).lineLimit(3, reservesSpace: false).multilineTextAlignment(.leading)
                    Spacer(minLength: 0)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .contentShape(.rect)
            }
            .buttonStyle(.plain)
            .accessibilityElement(children: .combine)
        }
        .padding(16)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .background(on ? Theme.mint : Theme.paper, in: .rect(cornerRadius: Theme.radius))
        .overlay { RoundedRectangle(cornerRadius: Theme.radius).strokeBorder(Theme.line.opacity(on ? 0 : 0.7), lineWidth: 1) }
    }
}

private struct NavigationLinkButton: View {
    var title: LocalizedStringKey
    var action: () -> Void
    init(_ title: LocalizedStringKey, action: @escaping () -> Void) { self.title = title; self.action = action }
    var body: some View {
        Button(action: action) {
            HStack(spacing: 4) { Text(title); Image(systemName: "chevron.right").font(.caption.weight(.bold)) }.font(.subheadline.weight(.medium)).foregroundStyle(Theme.green)
                // As tall as a finger needs it, without moving what is around it.
                .padding(.vertical, 13).padding(.horizontal, 8).contentShape(.rect)
        }
        .padding(.vertical, -13).padding(.horizontal, -8)
    }
}
