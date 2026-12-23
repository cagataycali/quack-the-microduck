import QuackKit
import SwiftUI

/// What goes where, in the app itself: the answers about AI services, which can be changed here, and the whole policy.
struct PrivacyPage: View {
    /// The text that is also on the web. `AppStore/privacy-policy.md` is its only copy.
    static let policy: String = {
        let text = Bundle.main.url(forResource: "privacy-policy", withExtension: "md").flatMap { try? String(contentsOf: $0, encoding: .utf8) } ?? ""
        // The page has a title of its own.
        return text.split(separator: "\n", maxSplits: 1).last.map(String.init) ?? ""
    }()
    @Environment(AppModel.self) private var model
    var body: some View {
        List {
            if let flock = model.flock { SharingSection(api: flock.api) }
            Section("Privacy policy") {
                if Self.policy.isEmpty { Text("Read it on the web page below.") } else { MarkdownText(Self.policy).font(.subheadline).foregroundStyle(Theme.ink).padding(.vertical, 6) }
            }
            Section {
                Link(destination: Links.privacy) { Label("This policy on the web", systemImage: "safari") }
                Link(destination: Links.support) { Label("Help and contact", systemImage: "questionmark.circle") }
            }
        }
        .scrollContentBackground(.hidden).background(Theme.stage)
        .navigationTitle("Privacy").navigationBarTitleDisplayMode(.inline)
    }
}

/// One switch for each kind of thing that can go to an AI service with this dashboard.
private struct SharingSection: View {
    var api: API
    @Environment(AppModel.self) private var model
    @State private var found: [SharedKind: Sharing]?
    @State private var grants: Consent.Grants = [:]
    @State private var trouble = ""

    var body: some View {
        Section {
            if api.dashboard.isDemo { Text("The demo sends nothing. The AI model it shows is part of the simulation.") }
            else if let found {
                if found.isEmpty { Text("This dashboard sends nothing to an AI service.") }
                ForEach(SharedKind.allCases) { kind in if let sharing = found[kind] { row(sharing) } }
            } else if trouble.isEmpty { ProgressView() } else { Text(trouble).foregroundStyle(Theme.amberText) }
        } header: { Text("AI services") } footer: {
            if found?.isEmpty == false {
                Text("What you allow goes from your dashboard to that service, for every way you use Quack on this phone and your watch. A Thinker that runs already goes on until you turn it off under Agents.")
            }
        }
        .task { await load() }
    }
    private func row(_ sharing: Sharing) -> some View {
        Toggle(isOn: Binding { allowed(sharing) } set: { $0 ? allow(sharing) : revoke(sharing.kind) }) {
            VStack(alignment: .leading, spacing: 2) {
                Text(sharing.kind.label).foregroundStyle(Theme.ink)
                Text("To \(sharing.names)").font(.subheadline).foregroundStyle(Theme.sub)
            }
        }
        .tint(Theme.green)
    }
    private func allowed(_ sharing: Sharing) -> Bool { Set(sharing.services.map(\.id)).isSubset(of: grants[sharing.kind.rawValue]?.services ?? []) }
    /// The question says what goes out; the switch alone does not.
    private func allow(_ sharing: Sharing) { Task { _ = await model.allows(sharing); look() } }
    private func revoke(_ kind: SharedKind) {
        api.consent.revoke(kind, at: api.dashboard)
        switch kind {
        case .messages: model.chat.cancel()
        case .voice: model.voice.stop()
        case .live: model.session.stop()
        case .thinker: break
        }
        look()
    }
    private func look() { withAnimation { grants = api.consent.grants(at: api.dashboard) } }
    private func load() async {
        look()
        guard !api.dashboard.isDemo else { return }
        do {
            var all: [SharedKind: Sharing] = [:]
            for kind in SharedKind.allCases { all[kind] = try await api.sharing(kind) }
            // A live session needs a model of OpenAI, so without any model there is nothing to ask about.
            if all[.messages] == nil { all[.live] = nil }
            found = all
        } catch is CancellationError {} catch { trouble = error.localizedDescription }
    }
}
private extension SharedKind {
    var label: LocalizedStringKey {
        switch self {
        case .messages: "Messages and notes"
        case .voice: "Voice calls"
        case .live: "Live sessions"
        case .thinker: "The Thinker"
        }
    }
}
