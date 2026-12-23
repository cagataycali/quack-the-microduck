import QuackKit
import SwiftUI

/// Which runs an export or a sync is about: one, or everything on the dashboard that fits a duck and an outcome.
struct RunScope {
    var run = "", duck = "", outcome = ""
    var count = 1
    /// The dashboard cannot filter by who started a run or by words, so those filters do not count here.
    var wider = false
    init(_ run: Run) { self.run = run.id }
    @MainActor init(_ shelf: RunShelf) { duck = shelf.filter.duck; outcome = shelf.filter.outcome; count = shelf.info?.count ?? 0; wider = shelf.filter.isLocal }
    @MainActor func words(_ model: AppModel) -> String {
        if !run.isEmpty { return "This run" }
        let parts = [duck.isEmpty ? nil : "of \(model.flock?.duck(duck)?.name ?? duck)", outcome.isEmpty ? nil : "rated \(RunRating(outcome).title.lowercased())"].compactMap { $0 }
        return "\(count) \(count == 1 ? "run" : "runs")" + (parts.isEmpty ? "" : " " + parts.joined(separator: ", "))
    }
}

/// Fetches the ZIP and hands it to the share sheet.
struct ExportSheet: View {
    let api: API
    let scope: RunScope
    @State private var bytes = 0.0
    @State private var file: URL?
    @State private var trouble: String?
    @State private var job: Task<Void, Never>?
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 20) {
                    Image(systemName: file == nil ? "doc.zipper" : "checkmark.circle.fill").font(.system(size: 52)).foregroundStyle(Theme.green).symbolEffect(.pulse, isActive: job != nil).contentTransition(.symbolEffect(.replace)).padding(.top, 12)
                    VStack(spacing: 6) {
                        Text(scope.words(model)).font(.title3.bold()).fontDesign(.rounded)
                        Text(job != nil ? bytes > 0 ? "\(CareWords.size(bytes)) so far" : "The dashboard packs it…" : file != nil ? "\(CareWords.size(bytes)), ready to share" : "One ZIP with commands, measurements and your ratings, and the pictures, sound and text you share for training.")
                            .foregroundStyle(Theme.sub).multilineTextAlignment(.center).monospacedDigit().contentTransition(.numericText())
                        if scope.wider, job == nil, file == nil { Text("Search words and who started a run do not narrow an export.").font(.footnote).foregroundStyle(Theme.amberText).multilineTextAlignment(.center) }
                    }
                    if let trouble { Label(trouble, systemImage: "exclamationmark.triangle.fill").foregroundStyle(Theme.amberText).multilineTextAlignment(.center) }
                    if let file { ShareLink(item: file) { Text("Share").font(.headline).frame(maxWidth: .infinity, minHeight: 34) }.buttonStyle(.glassProminent).tint(Theme.green).foregroundStyle(Theme.onGreen) }
                    else if job != nil { ProgressView().controlSize(.large) }
                    else { Button { fetch() } label: { Text(trouble == nil ? "Make the file" : "Try again").font(.headline).frame(maxWidth: .infinity, minHeight: 34) }.buttonStyle(.glassProminent).tint(Theme.green).foregroundStyle(Theme.onGreen) }
                    Text("Pictures, sound and chats can show people and private things. Look before you share.").font(.footnote).foregroundStyle(Theme.sub).multilineTextAlignment(.center)
                }
                .padding(24)
            }
            .scrollBounceBehavior(.basedOnSize)
            .navigationTitle("Export").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button(file == nil ? "Cancel" : "Done") { dismiss() } } }
        }
        .presentationDetents([.medium, .large])
        .onDisappear { job?.cancel() }
    }
    private func fetch() {
        trouble = nil; bytes = 0
        let query = scope.run.isEmpty ? ["duck": scope.duck, "outcome": scope.outcome] : ["id": scope.run]
        job = Task {
            defer { job = nil }
            do {
                file = try await api.save("/api/runs/export", query: query, as: scope.run.isEmpty ? "quack-runs.zip" : "quack-run-\(scope.run).zip") { so, _ in Task { @MainActor in withAnimation { bytes = Double(so) } } }
                if let size = try? file?.resourceValues(forKeys: [.fileSizeKey]).fileSize { bytes = Double(size) }
            } catch is CancellationError {} catch { trouble = error.localizedDescription }
        }
    }
}

/// Sends runs to a dataset on Hugging Face. The dashboard does the work, so it goes on when this closes.
struct SyncSheet: View {
    let api: API
    let scope: RunScope
    @State private var form = RunSync.Form(repo: UserDefaults.standard.string(forKey: "runsDataset") ?? "")
    @State private var now: RunSync?
    @State private var trouble: String?
    @State private var starting = false
    @State private var round = 0
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        NavigationStack {
            Form {
                if let now, !now.repo.isEmpty {
                    Section(now.running ? "Going on now" : "Last time") {
                        VStack(alignment: .leading, spacing: 8) {
                            HStack { Text(now.repo).font(.headline); Spacer(minLength: 8); if now.running { ProgressView() } }
                            ProgressView(value: now.part).tint(now.error.isEmpty ? Theme.green : Theme.amber)
                            Text("\(now.checked) of \(now.total) checked · \(now.changed) sent").font(.footnote).monospacedDigit().foregroundStyle(Theme.sub)
                            if !now.error.isEmpty { Label(now.error, systemImage: "exclamationmark.triangle.fill").font(.footnote).foregroundStyle(Theme.amberText) }
                        }
                        .accessibilityElement(children: .combine)
                        if let page = now.page { Link("Open the dataset", destination: page) }
                    }
                }
                Section {
                    TextField("owner/dataset", text: $form.repo).textInputAutocapitalization(.never).autocorrectionDisabled().keyboardType(.URL).onChange(of: form.repo) { form.open = false }
                    SecureField("Write token, hf_…", text: $form.token).textInputAutocapitalization(.never).autocorrectionDisabled()
                    Link("Make a write token", destination: URL(string: "https://huggingface.co/settings/tokens")!)
                } header: { Text("Where to") } footer: { Text("The token is used for this one time. Quack does not keep it.") }
                Section {
                    Toggle("Make the dataset if it is missing", isOn: $form.create).tint(Theme.green)
                    Toggle("Allow a public dataset", isOn: $form.open).tint(Theme.amber)
                } footer: {
                    if form.open { Text("Anyone could download these runs, with faces and private text in them.").foregroundStyle(Theme.amberText) } else { Text("A new dataset is private.") }
                }
                if let trouble { Section { Label(trouble, systemImage: "exclamationmark.triangle.fill").foregroundStyle(Theme.amberText) } }
                Section {
                    Button { start() } label: { Text(now?.running == true || starting ? "Sending…" : "Send \(scope.words(model).lowercasedFirst)").font(.headline).frame(maxWidth: .infinity) }
                        .disabled(starting || now?.running == true || form.dataset == nil || form.key == nil || scope.count == 0)
                } footer: { Text("Ratings, measurements and commands go along, and the pictures, sound and text you share for training. Deleting a run here does not delete it there." + (scope.wider ? " Search words and who started a run do not narrow this." : "")) }
            }
            .scrollContentBackground(.hidden).background(Theme.stage)
            .navigationTitle("Hugging Face").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close") { dismiss() } } }
            .task(id: round) {
                while !Task.isCancelled {
                    do { let new = try await api.syncProgress(); withAnimation { now = new }; if !new.running { return } } catch is CancellationError { return } catch { trouble = error.localizedDescription }
                    try? await Task.sleep(for: .seconds(1.5))
                }
            }
        }
    }
    private func start() {
        starting = true; trouble = nil
        Task {
            defer { starting = false }
            do {
                let new = try await api.sync(form, count: scope.count, run: scope.run, duck: scope.duck, outcome: scope.outcome)
                now = new; form.token = ""; form.open = false; form.repo = new.repo; round += 1
                UserDefaults.standard.set(new.repo, forKey: "runsDataset")
            } catch { trouble = error.localizedDescription }
        }
    }
}
private extension String { var lowercasedFirst: String { prefix(1).lowercased() + dropFirst() } }

/// What is recorded, and what leaves the dashboard in exports and syncs.
struct RunSettings: View {
    let shelf: RunShelf
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        NavigationStack {
            Form {
                if let info = shelf.info {
                    Section { toggle("Record runs", info.enabled) { try await shelf.set(enabled: $0) } } footer: {
                        Text("Each run keeps commands, joints, balance, map, depth and what was recognised, ten times a second, with the camera, the microphone and the text of the request. It covers every duck, and friends who drive them.")
                    }
                    Section {
                        toggle("Camera pictures and video", info.camera) { try await shelf.set(camera: $0) }
                        toggle("Microphone sound", info.audio) { try await shelf.set(audio: $0) }
                        toggle("Agents' words and thoughts", info.text) { try await shelf.set(text: $0) }
                    } header: { Text("Share for training") } footer: { Text("Exports and Hugging Face leave out what is off here. It is still kept on the dashboard.") }
                    Section("Storage") {
                        FactRow("Used by runs", CareWords.size(info.bytes))
                        FactRow("Free on the dashboard's computer", CareWords.size(info.free))
                    }
                } else { Text(shelf.trouble ?? "Not connected.").foregroundStyle(Theme.sub) }
            }
            .scrollContentBackground(.hidden).background(Theme.stage)
            .navigationTitle("Recording").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } } }
        }
        .presentationDetents([.large])
    }
    private func toggle(_ title: String, _ on: Bool, _ set: @escaping (Bool) async throws -> Void) -> some View {
        Toggle(title, isOn: Binding { on } set: { value in model.attempt(quiet: true) { try await set(value); return "" } }).tint(Theme.green)
    }
}
