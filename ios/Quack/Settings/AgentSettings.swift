import QuackKit
import SwiftUI

/// The parts of Settings about the agents: their model, how they speak and what they may do.
struct AgentSections: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    var body: some View {
        if let settings = model.settings {
            Section("Agent") {
                NavigationLink { if let agent = settings.agent { ModelPage(agent: agent) } } label: {
                    LabeledContent("Model") { Text(name(settings)).lineLimit(1).truncationMode(.middle) }
                }
                .disabled(settings.agent == nil)
                NavigationLink { PersonalityPage(text: settings.personality) } label: {
                    LabeledContent("Personality") { Text(settings.personality.isEmpty ? "Not set" : settings.personality).lineLimit(1) }
                }
                .disabled(isLocal(settings))
                NavigationLink(value: Screen.agents) { Text("Voice, Thinker, Telegram and memory") }
            }
            Section {
                Toggle("Gestures and sounds", isOn: permission(\.agentGestures))
                Toggle("Walking and moves", isOn: permission(\.agentMoves)).disabled(!settings.agentGestures)
                Toggle("Look through the camera", isOn: permission(\.agentCamera)).disabled(isLocal(settings))
                if settings.agentTags != nil {
                    Toggle(isOn: permission(\.answersTags)) {
                        Text("Answer NFC tags")
                        Text("Does what a tag says as soon as somebody holds it to the duck’s head, also when nobody is on the dashboard.")
                    }
                    .disabled(isLocal(settings))
                }
            } header: { Text("What agents may do") } footer: {
                Text("This is for real ducks, and only while their motion is on. Walking and moves needs gestures."
                     + (isLocal(settings) ? " The camera\(settings.agentTags == nil ? " needs" : " and NFC tags need") a model provider." : " With the camera on, frames go to the model provider by themselves."))
            }
        } else {
            Section("Agent") {
                HStack(spacing: 10) {
                    if flock.connection == .lost || flock.connection == .signedOut { Image(systemName: "wifi.slash") } else { ProgressView() }
                    Text(flock.connection == .signedOut ? "This phone is no longer paired." : flock.connection == .lost ? "The dashboard's settings are out of reach." : "Loading the dashboard's settings…").foregroundStyle(Theme.sub)
                }
                if flock.connection == .lost || flock.connection == .signedOut { ScanCodeButton() }
            }
        }
    }
    private func isLocal(_ settings: QuackKit.Settings) -> Bool { settings.agent.map { $0.locked || $0.provider == "local" } ?? true }
    private func name(_ settings: QuackKit.Settings) -> String {
        guard let now = settings.agent?.current else { return "Not available" }
        return now.model.isEmpty || now.id == "local" ? now.label : now.model
    }
    /// Switches at once and goes back when the dashboard refuses.
    private func permission(_ path: WritableKeyPath<QuackKit.Settings, Bool>) -> Binding<Bool> {
        Binding { model.settings?[keyPath: path] ?? false } set: { on in
            guard let before = model.settings else { return }
            var wanted = before
            wanted[keyPath: path] = on
            model.settings = wanted
            model.attempt(quiet: true) {
                do { model.settings = try await flock.api.save(Preferences(wanted)) } catch { model.settings = before; throw error }
                return ""
            }
        }
    }
}

/// How the ducks speak.
struct PersonalityPage: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    @Environment(\.dismiss) private var dismiss
    @State var text: String
    @State private var busy = false
    @FocusState private var writing: Bool
    var body: some View {
        Form {
            Section {
                TextField("Personality", text: $text, prompt: Text("How should your ducks speak?"), axis: .vertical).lineLimit(5...14).focused($writing)
            } footer: { Text("Every agent reads this: chat, voice, Telegram and the Thinker. For example: “Short and cheerful. Call me captain.”") }
        }
        .scrollContentBackground(.hidden).background(Theme.stage)
        .navigationTitle("Personality").navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .confirmationAction) {
                if busy { ProgressView() } else { Button("Save", systemImage: "checkmark") { save() }.disabled(text == model.settings?.personality || model.settings == nil) }
            }
        }
        .onAppear { writing = text.isEmpty }
    }
    private func save() {
        guard var wanted = model.settings else { return }
        wanted.personality = text; busy = true
        model.attempt {
            defer { busy = false }
            model.settings = try await flock.api.save(Preferences(wanted))
            dismiss()
            return "Saved"
        }
    }
}
