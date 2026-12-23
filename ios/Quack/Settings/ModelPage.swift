import QuackKit
import SwiftUI

/// Which model thinks for the agents. The key goes to the dashboard and never comes back.
struct ModelPage: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    @Environment(\.dismiss) private var dismiss
    let agent: QuackKit.Settings.Agent
    @State private var draft: ModelDraft?
    @State private var names: [String] = []
    @State private var note = ""
    @State private var error = ""
    @State private var loading = false
    @State private var saving = false
    @State private var key = ""

    var body: some View {
        Form {
            if agent.locked {
                Section { LabeledContent("Provider", value: "Local commands") } footer: { Text("The local preview always uses local commands.") }
            } else if let draft {
                Section {
                    Picker("Provider", selection: provider) { ForEach(agent.options) { Text($0.label).tag($0.id) } }.disabled(loading || saving)
                } footer: {
                    if draft.isLocal { Text("Runs on the dashboard's computer without an account. Try a status check, a sound or a gesture.") }
                }
                if !draft.isLocal { access(draft); choose(draft); tuning(draft); Section {} footer: { Text(draft.privacy) } }
                if !error.isEmpty { Section { Label(error, systemImage: "exclamationmark.triangle.fill").foregroundStyle(Theme.amberText) } }
            }
        }
        .startsAtBottomForPictures()
        .scrollContentBackground(.hidden).background(Theme.stage)
        .navigationTitle("Model").navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if !agent.locked {
                ToolbarItem(placement: .confirmationAction) {
                    if saving { ProgressView() } else { Button("Save", systemImage: "checkmark") { save() }.disabled(draft.map { $0.problem != nil || !$0.differs(from: agent) } ?? true) }
                }
            }
        }
        .onAppear { if draft == nil { draft = ModelDraft(agent) } }
        // What another model can do is asked after a short pause in typing.
        .task(id: draft?.lookup) {
            guard let lookup = draft?.lookup else { return }
            try? await Task.sleep(for: .milliseconds(300))
            guard !Task.isCancelled, let found = try? await flock.api.modelOptions(lookup), draft?.lookup == lookup else { return }
            withAnimation { draft?.found = found }
        }
    }

    private var provider: Binding<String> {
        Binding { draft?.saved.id ?? "" } set: { id in draft = ModelDraft(agent, provider: id); key = ""; forget() }
    }
    private func forget() { names = []; note = ""; error = "" }
    private func bind<T>(_ path: WritableKeyPath<ModelDraft, T>, _ fallback: T) -> Binding<T> {
        Binding { draft?[keyPath: path] ?? fallback } set: { draft?[keyPath: path] = $0 }
    }

    @ViewBuilder private func access(_ draft: ModelDraft) -> some View {
        Section {
            if draft.url != nil {
                TextField("Base URL", text: Binding { draft.url ?? "" } set: { self.draft?.url = $0; forget() }, prompt: Text("https://example.com/v1"))
                    .keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
            }
            if !draft.saved.key.isEmpty {
                SecureField("API key", text: $key, prompt: Text(draft.key == .remove ? "Removed when you save" : draft.hasSavedKey ? "Saved. Paste a new key to replace it" : draft.saved.key == "optional" ? "API key (optional)" : "API key"))
                    .textContentType(.password).textInputAutocapitalization(.never).autocorrectionDisabled()
                    .onChange(of: key) { _, now in
                        if !now.isEmpty { self.draft?.key = .new(now) } else if case .new = self.draft?.key { self.draft?.key = .keep }
                        forget()
                    }
                if draft.key == .remove { Button("Keep the saved key") { self.draft?.key = .keep } }
                else if draft.hasSavedKey, draft.key == .keep { Button("Remove the saved key", role: .destructive) { self.draft?.key = .remove; forget() }.foregroundStyle(Theme.stop) }
            }
            if draft.region != nil {
                TextField("AWS region", text: Binding { draft.region ?? "" } set: { self.draft?.region = $0; forget() }, prompt: Text("us-east-1"))
                    .textInputAutocapitalization(.never).autocorrectionDisabled()
            }
        } header: { Text("Account") } footer: { if let problem = draft.connectionProblem { Text(problem + ".") } }
    }
    private func choose(_ draft: ModelDraft) -> some View {
        Section {
            if names.isEmpty {
                TextField("Model ID", text: bind(\.model, ""), prompt: Text("Load the list or type a model ID")).textInputAutocapitalization(.never).autocorrectionDisabled()
            } else {
                NavigationLink { ModelList(names: names, model: bind(\.model, "")) } label: { LabeledContent("Model") { Text(draft.model.isEmpty ? "Choose" : draft.model).lineLimit(1).truncationMode(.middle) } }
                Button("Type a model ID") { names = [] }
            }
            Button { load() } label: { HStack { Text(loading ? "Connecting…" : names.isEmpty ? "Load models" : "Load again"); if loading { Spacer(); ProgressView() } } }
                .disabled(loading || draft.connectionProblem != nil)
        } header: { Text("Model") } footer: { if !note.isEmpty { Text(note) } }
    }
    @ViewBuilder private func tuning(_ draft: ModelDraft) -> some View {
        if let now = draft.generation {
            Section {
                Picker("Reasoning effort", selection: Binding { draft.effort ?? now.effort } set: { self.draft?.effort = $0 }) { ForEach(draft.efforts) { Text($0.label).tag($0.id) } }
                if !draft.verbosities.isEmpty {
                    Picker("Reply detail", selection: Binding { draft.verbosity ?? now.verbosity } set: { self.draft?.verbosity = $0 }) { ForEach(draft.verbosities) { Text($0.label).tag($0.id) } }
                }
            } header: { Text("How it thinks") } footer: { Text(draft.limits) }
            if !draft.tiers.isEmpty {
                Section {
                    Picker("Processing speed", selection: Binding { draft.tier ?? now.tier } set: { self.draft?.tier = $0 }) { ForEach(draft.tiers) { Text($0.label).tag($0.id) } }
                } footer: { Text("Fast applies to chat, Telegram, Thinker and camera analysis. OpenAI can fall back to Standard. Voice calls use their own model.") }
            }
        }
    }

    private func load() {
        guard let choice = draft?.choice else { return }
        loading = true; forget()
        Task {
            defer { loading = false }
            do {
                names = try await flock.api.modelNames(choice)
                note = names.isEmpty ? "Connected, but no models were listed. Type a model ID." : "Connected. \(names.count) models available."
            } catch { self.error = error.localizedDescription }
        }
    }
    private func save() {
        guard let draft, let settings = model.settings else { return }
        saving = true; error = ""
        Task {
            defer { saving = false }
            do {
                model.settings = try await flock.api.save(Preferences(settings, agent: draft.choice))
                key = ""
                model.say("The agents now use \(draft.isLocal ? "local commands" : draft.model)"); dismiss()
            } catch { self.error = error.localizedDescription }
        }
    }
}

private struct ModelList: View {
    @Environment(\.dismiss) private var dismiss
    let names: [String]
    @Binding var model: String
    @State private var query = ""
    var body: some View {
        List {
            if !model.isEmpty, !names.contains(model), query.isEmpty { row(model, "Not listed by the provider") }
            ForEach(names.filter { query.isEmpty || Finder.score(query, title: $0) != nil }, id: \.self) { row($0, nil) }
        }
        .searchable(text: $query)
        .navigationTitle("Models").navigationBarTitleDisplayMode(.inline)
    }
    private func row(_ name: String, _ detail: String?) -> some View {
        Button { model = name; dismiss() } label: {
            HStack {
                VStack(alignment: .leading) { Text(name).foregroundStyle(Theme.ink); if let detail { Text(detail).font(.caption).foregroundStyle(Theme.sub) } }
                Spacer()
                if name == model { Image(systemName: "checkmark").foregroundStyle(Theme.green).fontWeight(.semibold) }
            }
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(name == model ? .isSelected : [])
    }
}
