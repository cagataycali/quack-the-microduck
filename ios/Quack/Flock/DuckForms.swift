import QuackKit
import SwiftUI

/// The form of one duck: name, colour and, for a real one, how the dashboard reaches it.
struct DuckForms: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    let id: String?
    let book: DuckBook?
    let close: () -> Void
    @State private var form: DuckForm
    @State private var busy = false
    @State private var error = ""
    @State private var removing = false
    @State private var scanning = false
    @State private var added: String?
    @FocusState private var field: Field?
    private enum Field { case name, host, setup }

    init(id: String?, book: DuckBook?, close: @escaping () -> Void) {
        self.id = id; self.book = book; self.close = close
        let old = book?.ducks.first { $0.id == id }
        var fresh = DuckForm.suggested(beside: book?.ducks ?? [])
        fresh.name = ""; fresh.mode = .robot
        _form = State(initialValue: old.map(DuckForm.init) ?? fresh)
    }
    private var old: DuckRecord? { book?.ducks.first { $0.id == id } }
    private var problem: String? { book.flatMap { form.problem(in: $0, id: id) } }
    private var preview: Bool { model.settings?.preview == true }

    var body: some View {
        if let added { NewDuckStatus(id: added, name: form.name, hasAddress: !form.host.isEmpty, close: close) } else { editor }
    }

    private var editor: some View {
        Form {
            Section {
                VStack(spacing: 16) {
                    DuckBadge(color: form.color, size: 92).animation(.snappy, value: form.color)
                    ShellPicker(color: $form.color)
                }
                .frame(maxWidth: .infinity)
                .listRowBackground(Color.clear)
            }
            Section {
                TextField("Name", text: $form.name, prompt: Text("What you call it"))
                    .focused($field, equals: .name)
                    .submitLabel(.done)
                    .onChange(of: form.name) { _, now in if now.count > 32 { form.name = String(now.prefix(32)) } }
            } header: { Text("Name") } footer: { Text("People and agents call it by this name.") }
            if let old, old.locked { locked(old) } else if preview {
                Section("Kind") { LabeledContent("Simulated", value: "Local preview") }
            } else {
                if id != nil {
                    Section {
                        Picker("Kind", selection: $form.mode) {
                            Text("Real MicroDuck").tag(Mode.robot)
                            Text("Simulated").tag(Mode.sim)
                        }
                    }
                }
                if form.mode == .robot { connection }
            }
            if !error.isEmpty {
                Section { Label(error, systemImage: "exclamationmark.triangle.fill").foregroundStyle(Theme.amberText) }
            }
            if let old, !old.locked {
                Section {
                    Button("Remove \(old.name)", role: .destructive) { removing = true }
                        .foregroundStyle(Theme.stop)
                        .disabled(busy || (book?.ducks.count ?? 0) < 2)
                } footer: {
                    if (book?.ducks.count ?? 0) < 2 { Text("Add another duck before you remove this one.") }
                }
                .confirmationDialog("Remove \(old.name)?", isPresented: $removing, titleVisibility: .visible) {
                    Button("Remove", role: .destructive) { Task { await remove(old) } }
                } message: { Text("Its recordings and learned moves go too. This cannot be undone.") }
            }
        }
        .navigationTitle(id == nil ? "Real duck" : "Duck settings")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .confirmationAction) {
                if busy { ProgressView() } else {
                    Button(id == nil ? "Add" : "Save", systemImage: "checkmark") { Task { await save() } }.disabled(problem != nil || form == old.map(DuckForm.init))
                }
            }
        }
        .sheet(isPresented: $scanning) { SetupScanner { form.setup = $0; scanning = false; model.say("Setup code filled in") } }
        .interactiveDismissDisabled(busy)
    }

    @ViewBuilder private var connection: some View {
        Section {
            TextField("Address", text: $form.host, prompt: Text("duck-2.local or its IP address"))
                .focused($field, equals: .host)
                .textInputAutocapitalization(.never).autocorrectionDisabled().keyboardType(.URL)
        } header: { Text("Address on your network") } footer: {
            if book?.bluetooth == true { Text("Leave it empty to set the duck up over Bluetooth. Then open Wi-Fi in Care.") }
        }
        Section {
            SecureField("Setup code", text: $form.setup, prompt: Text(old?.hasSetup == true ? "Saved. Paste a new code to replace it" : "md1:…"))
                .focused($field, equals: .setup)
                .textContentType(.oneTimeCode)
            Button("Scan the code on its card", systemImage: "qrcode.viewfinder") { field = nil; scanning = true }
        } header: { Text("Setup code") } footer: {
            Text("The code stays on the dashboard and is never shown again." + (problem.map { "\n\($0)." } ?? "").replacingOccurrences(of: "..", with: "."))
        }
        Section {
            Toggle("Allow movement", isOn: $form.allow_motion)
        } footer: { Text("Switch it off for a duck you only watch. Even when on, it moves only after you enable its controls.") }
    }
    private func locked(_ old: DuckRecord) -> some View {
        Section {
            LabeledContent("Kind", value: old.mode == .robot ? "Real MicroDuck" : "Simulated")
            if !old.host.isEmpty { LabeledContent("Address", value: old.host) }
            if !old.robotID.isEmpty { LabeledContent("Robot", value: old.robotID) }
            LabeledContent("Movement", value: old.allowMotion ? "Allowed" : "Only watching")
        } header: { Label("Connection", systemImage: "lock.fill") } footer: {
            Text("This duck's connection is set in the server's environment, so it can only be changed or removed there.")
        }
    }

    private func save() async {
        field = nil; busy = true; error = ""
        defer { busy = false }
        var sent = form
        sent.setup = form.mode == .robot ? SetupCode.find(in: form.setup) ?? "" : ""
        do {
            if let id {
                _ = try await flock.api.change(id, sent)
                model.say("Saved \(form.name)"); close()
            } else {
                let new = try await flock.api.addDuck(sent)
                form.setup = ""
                withAnimation { added = new }
            }
        } catch { self.error = error.localizedDescription }
    }
    private func remove(_ old: DuckRecord) async {
        busy = true; error = ""
        defer { busy = false }
        do {
            _ = try await flock.api.remove(duck: old.id)
            if flock.open == old.id { model.show(duck: nil) }
            model.say("\(old.name) left the flock"); close()
        } catch { self.error = error.localizedDescription }
    }
}

/// The four shells a duck can wear.
private struct ShellPicker: View {
    @Binding var color: Shell
    var body: some View {
        FlowRow(spacing: 10) {
            ForEach(Shell.allCases) { shell in
                Button { color = shell } label: {
                    VStack(spacing: 6) {
                        Circle().fill(shell.color.gradient).frame(width: 40, height: 40)
                            .overlay { Circle().strokeBorder(Theme.line) }
                            .padding(4)
                            .overlay { Circle().strokeBorder(color == shell ? Theme.green : .clear, lineWidth: 2.5) }
                        Text(shell.name).font(.caption.weight(color == shell ? .semibold : .regular)).foregroundStyle(color == shell ? Theme.ink : Theme.sub)
                    }
                    .frame(minWidth: 68)
                    .contentShape(.rect)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(shell.name)
                .accessibilityAddTraits(color == shell ? .isSelected : [])
            }
        }
        .haptic(.selection, trigger: color)
        .accessibilityElement(children: .contain)
        .accessibilityLabel("Shell colour")
    }
}

/// After adding a real duck: waits until it answers and says what to check meanwhile.
private struct NewDuckStatus: View {
    @Environment(Flock.self) private var flock
    let id, name: String
    let hasAddress: Bool
    let close: () -> Void
    @State private var changing = false
    var body: some View {
        let facts = flock.facts(id), online = facts?.online == true
        if changing { ChangeConnection(id: id, close: close) } else {
            VStack(spacing: 18) {
                Spacer()
                DuckBadge(color: facts?.color ?? .cream, size: 110)
                    .overlay(alignment: .bottomTrailing) {
                        if online { Image(systemName: "checkmark.circle.fill").font(.title).foregroundStyle(.white, Theme.green).transition(.scale) } else { ProgressView().padding(8).background(Theme.paper, in: .circle) }
                    }
                Text(online ? "\(name) is connected" : "Connecting to \(name)").font(.title2.bold()).fontDesign(.rounded)
                Group {
                    if online { BatteryLabel(percent: facts?.battery) } else {
                        Text([facts?.trouble ?? "", hasAddress ? "Check that the duck is powered on and on the same network as the dashboard." : "Open Wi-Fi in Care to finish the setup over Bluetooth."].filter { !$0.isEmpty }.joined(separator: "\n\n"))
                    }
                }
                .multilineTextAlignment(.center).foregroundStyle(Theme.sub)
                Spacer()
                if !online { Button("Change connection") { changing = true } }
                Button { close() } label: { Text("Done").font(.headline).frame(maxWidth: .infinity, minHeight: 34) }.buttonStyle(.glassProminent)
            }
            .padding(24)
            .animation(.snappy, value: online)
            .haptic(.success, trigger: online) { _, now in now }
            .navigationTitle("Real duck").navigationBarTitleDisplayMode(.inline).navigationBarBackButtonHidden()
            .accessibilityElement(children: .contain)
        }
    }
}

private struct ChangeConnection: View {
    @Environment(Flock.self) private var flock
    let id: String
    let close: () -> Void
    @State private var book: DuckBook?
    var body: some View {
        if let book { DuckForms(id: id, book: book, close: close) } else { ProgressView().task { book = try? await flock.api.duckBook() } }
    }
}
