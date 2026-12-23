import QuackKit
import SwiftUI

/// Which voice the ducks have, and calls through a real duck's own microphone and speaker.
struct VoiceAgentScreen: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    var agents: AgentsModel
    @State private var provider: String?
    @State private var name = ""
    @State private var voice = ""
    @State private var key = ""
    /// A duck whose call or pairing waits for a yes.
    @State private var calling: DuckAudio?
    @State private var parting: DuckAudio?
    /// A new pairing key. The dashboard shows it once.
    @State private var pairing: (duck: DuckAudio, key: String)?

    var body: some View {
        List {
            ProblemSection(text: agents.problem.isEmpty ? agents.info?.voice.error ?? "" : agents.problem)
            if let info = agents.info?.voice {
                Section {
                    NavigationLink(value: Screen.call) {
                        Label { Text("Call from this device") } icon: { Image(systemName: "waveform").foregroundStyle(Theme.green) }
                    }
                } footer: { Text(flock.api.dashboard.isDemo ? "The demo plays an example call. Nothing is sent or billed." : info.ready ? "Sound goes to \(info.current?.label ?? "the provider") while a call runs, and is billed until you end it." : "Add an API key below first.") }
                ducks(info)
                setup(info)
            }
        }
        .scrollDismissesKeyboard(.interactively)
        .waits(for: agents)
        .navigationTitle("Voice").navigationBarTitleDisplayMode(.inline)
        .confirmationDialog("Call through \(calling?.name ?? "this duck")?", isPresented: .init { calling != nil } set: { if !$0 { calling = nil } }, titleVisibility: .visible, presenting: calling) { duck in
            Button("Start the call") {
                // The shared session, so the Stop bar and the call screen know about it.
                model.voice.start(through: .duck(duck.slug)); model.go(.call)
            }
            Button("Cancel", role: .cancel) {}
        } message: { duck in
            Text("Anyone near \(duck.name) can talk to it and ask for anything you can, also to move. \(flock.api.dashboard.isDemo ? "In the demo nothing is sent or billed." : "The call is billed until it ends.") It ends when you leave Quack or lock this device.")
        }
        .confirmationDialog("Unpair \(parting?.name ?? "this duck")?", isPresented: .init { parting != nil } set: { if !$0 { parting = nil } }, titleVisibility: .visible, presenting: parting) { duck in
            Button("Unpair", role: .destructive) { agents.act { try await flock.api.unpairAudio(duck.slug) } }
        } message: { _ in Text("This ends any call, and its pairing key stops working.") }
    }

    @ViewBuilder private func ducks(_ info: VoiceInfo) -> some View {
        Section {
            if info.devices.isEmpty { Text("A simulated duck has no microphone. Add a real duck to talk through it.").font(.subheadline).foregroundStyle(Theme.sub) }
            ForEach(info.devices) { duck in
                VStack(alignment: .leading, spacing: 10) {
                    HStack(spacing: 12) {
                        Image(systemName: duck.hears ? "mic.fill" : duck.connected ? "mic" : "mic.slash").foregroundStyle(duck.hears ? Theme.stop : duck.connected ? Theme.green : Theme.sub).frame(width: 24)
                        VStack(alignment: .leading, spacing: 1) { Text(duck.name).font(.headline); Text(duck.words).font(.subheadline).foregroundStyle(Theme.sub) }
                        Spacer(minLength: 0)
                    }
                    if !duck.error.isEmpty { Label(duck.error, systemImage: "exclamationmark.triangle.fill").font(.subheadline).foregroundStyle(Theme.amberText) }
                    if let pairing, pairing.duck.slug == duck.slug, !duck.connected { keyCard(pairing.key, duck) }
                    HStack(spacing: 10) {
                        if duck.active { Button("End call") { end(duck) }.buttonStyle(.borderedProminent) }
                        else if duck.connected { Button("Talk through \(duck.name)") { calling = duck }.buttonStyle(.borderedProminent).disabled(!info.ready || flock.peer.isEmpty || model.voice.isOn) }
                        if duck.paired || pairing?.duck.slug == duck.slug { Button("Unpair", role: .destructive) { parting = duck }.buttonStyle(.bordered) }
                        else { Button("Pair") { pair(duck) }.buttonStyle(.bordered) }
                    }
                    .font(.subheadline.weight(.semibold)).disabled(agents.busy)
                }
                .padding(.vertical, 4)
            }
        } header: { Text("A duck’s own microphone") } footer: {
            if info.devices.contains(where: { !$0.connected }) { Text("The duck needs the dashboard’s audio bridge. The dashboard’s guide “Speech to speech on the duck” shows how to install it.") }
        }
    }
    private func keyCard(_ key: String, _ duck: DuckAudio) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("Its key, shown only now").font(.subheadline.weight(.semibold))
            Text(key).font(.footnote.monospaced()).textSelection(.enabled).privacySensitive()
            Text("On \(duck.name)’s own computer, run this and paste the key when it asks:").font(.footnote).foregroundStyle(Theme.sub)
            Text(bridge(duck)).font(.footnote.monospaced()).textSelection(.enabled)
            HStack(spacing: 18) {
                Button("Copy key") {
                    // Gone from the clipboard after two minutes, and never on another device.
                    UIPasteboard.general.setItems([["public.utf8-plain-text": key]], options: [.localOnly: true, .expirationDate: Date.now.addingTimeInterval(120)])
                    model.say("Copied for two minutes")
                }
                Button("Copy command") { UIPasteboard.general.string = bridge(duck); model.say("Copied") }
            }
            .buttonStyle(.borderless).font(.subheadline.weight(.semibold))
        }
        .padding(12).frame(maxWidth: .infinity, alignment: .leading).background(Theme.cream, in: .rect(cornerRadius: 12))
    }
    private func bridge(_ duck: DuckAudio) -> String { flock.api.audioBridge(for: duck.slug) }
    private func end(_ duck: DuckAudio) {
        // A call that somebody else started is not in this phone's session, but anyone may hang up.
        if model.voice.isOn, model.voice.through == .duck(duck.slug) { model.voice.stop() }
        else { agents.act { try await flock.api.stopDuckCall(duck.slug) } }
    }
    @ViewBuilder private func setup(_ info: VoiceInfo) -> some View {
        if let option = info.options.first(where: { $0.id == provider ?? info.provider }) ?? info.options.first {
            let mine = provider != nil
            Section {
                Picker("Provider", selection: .init { option.id } set: { id in if let o = info.options.first(where: { $0.id == id }) { pick(o) } }) {
                    ForEach(info.options) { Text($0.label).tag($0.id) }
                }
                Picker("Voice", selection: .init { mine ? voice : option.voice } set: { new in if !mine { pick(option) }; voice = new }) {
                    ForEach(option.voices, id: \.self) { Text($0.titled).tag($0) }
                }
                LabeledContent("Model") {
                    TextField("Model", text: .init { mine ? name : option.model } set: { new in if !mine { pick(option) }; name = new })
                        .multilineTextAlignment(.trailing).textInputAutocapitalization(.never).autocorrectionDisabled()
                }
                if option.key {
                    SecureField(option.hasKey ? "Key saved. Paste a new one to replace it" : "\(option.label) API key", text: $key).privacySensitive()
                }
                Button("Save") { save(option, mine) }.disabled(agents.busy || !mine && key.isEmpty)
            } header: { Text("Setup") } footer: {
                Text(option.key ? "The key goes to your dashboard and never comes back to this device." : "Uses the AWS credentials on the dashboard’s computer. A Bedrock API key does not work for voice.")
            }
        }
    }
    private func pick(_ o: VoiceOption) { provider = o.id; name = o.model; voice = o.voice; key = "" }
    private func save(_ option: VoiceOption, _ mine: Bool) {
        let model = mine ? name : option.model, voice = mine ? voice : option.voice, new = key.trimmingCharacters(in: .whitespacesAndNewlines)
        Task {
            if await agents.change({ try await flock.api.set(voice: option.id, model: model, voice: voice, apiKey: new.isEmpty ? nil : new) }) {
                provider = nil; key = ""; self.model.say("Voice saved")
            }
        }
    }
    private func pair(_ duck: DuckAudio) {
        agents.act { let key = try await flock.api.pairAudio(duck.slug); pairing = (duck, key); return try await flock.api.agents() }
    }
}
