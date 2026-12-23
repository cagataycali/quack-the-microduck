import QuackKit
import SwiftUI

/// The agents behind the conversation: voice, the Thinker of each duck, Telegram, and the notes they share.
/// Pushed inside another tab's NavigationStack, so it has none of its own.
struct AgentsScreen: View {
    enum Page: String, Hashable, Identifiable { case voice, thinker, telegram, memory; var id: String { rawValue } }
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    @State private var agents = AgentsModel()
    @State private var page: Page?

    var body: some View {
        List {
            if let info = agents.info {
                if info.locked { locked }
                Section {
                    row(.voice, "Voice", "Talk with your voice, here or through a duck.", "waveform", Theme.green, info.voice.words, warn: !info.voice.error.isEmpty, off: info.locked)
                    row(.thinker, "Thinker", "Lets a duck look around and act by itself.", "lightbulb.fill", Theme.amber, thinkers(info), warn: info.thinkers.values.contains { !$0.error.isEmpty }, off: info.locked)
                    row(.telegram, "Telegram", "Write to the ducks from anywhere.", "paperplane.fill", Color(hex: 0x2F8FD8), info.telegram.words, warn: info.telegram.on && !info.telegram.error.isEmpty, off: info.locked)
                    row(.memory, "Memory", "Notes that all of them share.", "brain.head.profile", Color(hex: 0x8A63C9), info.notes.count == 1 ? "1 note" : "\(info.notes.count) notes", warn: false, off: false)
                } footer: { Text("They share one memory, the same tools and one conversation.") }
                Section("Model") { modelRow(info) }
            }
        }
        .waits(for: agents)
        .navigationTitle("Agents").navigationBarTitleDisplayMode(.large)
        .navigationDestination(item: $page) { page in
            switch page {
            case .voice: VoiceAgentScreen(agents: agents)
            case .thinker: ThinkerScreen(agents: agents, open: { self.page = $0 })
            case .telegram: TelegramScreen(agents: agents)
            case .memory: MemoryScreen(agents: agents)
            }
        }
        .task { await agents.watch(flock.api) }
        .task { if model.settings == nil { await model.loadSettings() } }
        #if DEBUG
        .task { if let name = UserDefaults.standard.string(forKey: "agent") { page = Page(rawValue: name) } }
        #endif
    }

    private var locked: some View {
        Section {
            Label {
                VStack(alignment: .leading, spacing: 4) {
                    Text("This is a local preview").font(.headline)
                    Text("Voice, Telegram and the Thinker run on a dashboard that is set up for good. Here you have the chat and its memory.").font(.subheadline).foregroundStyle(Theme.sub)
                }
            } icon: { Image(systemName: "lock.fill").foregroundStyle(Theme.amberText) }
        }
        .listRowBackground(Theme.cream)
    }
    private func row(_ to: Page, _ name: LocalizedStringKey, _ about: LocalizedStringKey, _ symbol: String, _ color: Color, _ state: String, warn: Bool, off: Bool) -> some View {
        Button { page = to } label: {
            HStack(spacing: 14) {
                Image(systemName: symbol).font(.body.weight(.semibold)).foregroundStyle(.white).frame(width: 40, height: 40)
                    .background(off ? Theme.sub.opacity(0.5) : color, in: .rect(cornerRadius: 11)).accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 2) {
                    Text(name).font(.headline).foregroundStyle(Theme.ink)
                    Text(about).font(.subheadline).foregroundStyle(Theme.sub)
                    Text(off ? "Not in a preview" : state).font(.subheadline.weight(.medium)).foregroundStyle(warn ? Theme.amberText : off ? Theme.sub : Theme.green)
                }
                Spacer(minLength: 0)
                Image(systemName: off ? "lock.fill" : "chevron.forward").font(.footnote.weight(.semibold)).foregroundStyle(Theme.sub.opacity(0.6)).accessibilityHidden(true)
            }
            .padding(.vertical, 4).contentShape(.rect)
        }
        .buttonStyle(.plain).disabled(off)
        .accessibilityElement(children: .combine).accessibilityAddTraits(.isButton)
    }
    private func modelRow(_ info: AgentsInfo) -> some View {
        NavigationLink(value: Screen.settings) {
            VStack(alignment: .leading, spacing: 2) {
                Text(model.settings?.agent?.current?.label ?? (info.model ? "Chosen in Settings" : "None")).font(.body)
                Text(info.model ? model.settings?.agent?.current?.model ?? "" : "Local commands answer simple requests. Choose a provider for more.").font(.subheadline).foregroundStyle(Theme.sub)
            }
        }
    }
    private func thinkers(_ info: AgentsInfo) -> String {
        let all = info.thinkers.values
        if all.contains(where: { !$0.error.isEmpty }) { return "Check setup" }
        if all.count == 1, let one = all.first { return one.words }
        let on = all.filter { $0.on || !$0.live.isEmpty }.count
        return on == 0 ? "Off" : "\(on) of \(all.count) on"
    }
}

/// Why something does not work yet, and the button that helps.
struct HintRow: View {
    @Environment(AppModel.self) private var model
    var hint: ThinkerRules.Hint
    var action: String?
    var run: () -> Void = {}
    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: 9) {
            Image(systemName: hint.fix == nil ? "info.circle" : "exclamationmark.circle.fill").foregroundStyle(hint.fix == nil ? Theme.sub : Theme.amberText).accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 8) {
                Text(hint.text).foregroundStyle(hint.fix == nil ? Theme.sub : Theme.ink)
                // A link would add its own arrow and take the whole row, so Settings opens through the model.
                if hint.fix == .settings { Button("Open Settings") { model.go(.settings) }.fontWeight(.semibold) }
                else if let action { Button(action, action: run).fontWeight(.semibold) }
            }
        }
        .font(.subheadline).buttonStyle(.borderless).tint(Theme.green)
        .alignmentGuide(.listRowSeparatorLeading) { $0[.leading] }
        .padding(.vertical, 2)
    }
}
extension View {
    /// The look of the agents' screens. Covers one that has nothing to show yet, and says why.
    func waits(for agents: AgentsModel) -> some View {
        listStyle(.insetGrouped).scrollContentBackground(.hidden).background(Theme.base).contentMargins(.top, 12, for: .scrollContent)
        .overlay {
            if agents.info == nil {
                Group {
                    if agents.problem.isEmpty { ProgressView("Loading the agents…") }
                    else { ContentUnavailableView("The agents cannot be reached", systemImage: "wifi.exclamationmark", description: Text(agents.problem)) }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity).background(Theme.base)
            }
        }
    }
}
struct ProblemSection: View {
    var text: String
    var body: some View {
        if !text.isEmpty {
            Section { Label(text, systemImage: "exclamationmark.triangle.fill").font(.subheadline).foregroundStyle(Theme.amberText) }.listRowBackground(Theme.cream)
        }
    }
}
