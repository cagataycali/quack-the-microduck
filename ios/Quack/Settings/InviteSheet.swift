import CoreImage.CIFilterBuiltins
import QuackKit
import SwiftUI

/// Makes an invitation and hands the link over: share it, copy it or let the friend scan it.
struct InviteSheet: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    @Environment(\.dismiss) private var dismiss
    @State private var name = ""
    @State private var chosen: Set<String>?
    @State private var control = true
    @State private var supervised = true
    @State private var hours = 24
    @State private var busy = false
    @State private var error = ""
    @State private var link: URL?
    /// The lengths the dashboard accepts.
    private static let lengths: [(hours: Int, name: LocalizedStringKey)] = [(1, "1 hour"), (24, "1 day"), (168, "1 week"), (720, "30 days")]

    private var picked: Set<String> { chosen ?? Set(flock.targets.map(\.id)) }

    var body: some View {
        NavigationStack {
            Group { if let link { ready(link) } else { form } }
                .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark") { dismiss() } } }
        }
        .interactiveDismissDisabled(link != nil)
        #if DEBUG
        .task { if let text = UserDefaults.standard.string(forKey: "inviteLink") { name = "Ada"; link = URL(string: text) } }
        #endif
    }

    private var form: some View {
        Form {
            Section { TextField("Name", text: $name, prompt: Text("Ada")).textContentType(.givenName).onChange(of: name) { _, now in if now.count > 40 { name = String(now.prefix(40)) } } } header: { Text("Who") } footer: {
                Text("They open the link in a browser and need no account. They cannot chat, add moves or change settings.")
            }
            Section("Ducks") {
                ForEach(flock.about) { duck in
                    Toggle(isOn: Binding { picked.contains(duck.id) } set: { on in chosen = on ? picked.union([duck.id]) : picked.subtracting([duck.id]) }) {
                        HStack(spacing: 12) { DuckBadge(color: duck.color, size: 30); Text(duck.name) }
                    }
                }
            }
            Section {
                Picker("They may", selection: $control.animation()) { Text("Drive").tag(true); Text("Only watch").tag(false) }.pickerStyle(.segmented)
                if control { Toggle("Only while I am here", isOn: $supervised) }
                Picker("For", selection: $hours) { ForEach(Self.lengths, id: \.hours) { Text($0.name).tag($0.hours) } }
            } header: { Text("They may") } footer: {
                if control { Text(supervised ? "When you close Quack and every dashboard page, their controls pause." : "They can drive even while you are away.") }
            }
            if !error.isEmpty { Section { Label(error, systemImage: "exclamationmark.triangle.fill").foregroundStyle(Theme.amberText) } }
        }
        .navigationTitle("Invite a friend").navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .confirmationAction) {
                if busy { ProgressView() } else { Button("Create", systemImage: "checkmark") { Task { await create() } }.disabled(name.trimmingCharacters(in: .whitespaces).isEmpty || picked.isEmpty) }
            }
        }
    }

    private func ready(_ link: URL) -> some View {
        ScrollView {
            VStack(spacing: 20) {
                if let code = InviteCode.image(link.absoluteString) {
                    Image(uiImage: code).interpolation(.none).resizable().scaledToFit().frame(maxWidth: 240)
                        .padding(18).background(.white, in: .rect(cornerRadius: 28))
                        .overlay { RoundedRectangle(cornerRadius: 28).strokeBorder(Theme.line) }
                        .accessibilityLabel("QR code of the invitation")
                }
                VStack(spacing: 6) {
                    Text("Invitation for \(name)").font(.title2.bold()).fontDesign(.rounded).multilineTextAlignment(.center)
                    Text("Send the link or let \(name) scan it. It opens once, within a day, and then stays in that browser.").font(.subheadline).foregroundStyle(Theme.sub).multilineTextAlignment(.center)
                }
                ShareLink(item: link, subject: Text("Drive my ducks"), message: Text("Come and play with my ducks")) { Label("Share the link", systemImage: "square.and.arrow.up").font(.headline).frame(maxWidth: .infinity, minHeight: 34) }
                    .buttonStyle(.glassProminent)
                Button { UIPasteboard.general.url = link; model.say("Link copied") } label: { Label("Copy", systemImage: "doc.on.doc").font(.headline).frame(maxWidth: .infinity, minHeight: 34) }.buttonStyle(.glass)
                Button("Invite someone else") { withAnimation { self.link = nil; name = "" } }.font(.subheadline)
            }
            .padding(24)
        }
        .navigationTitle("Ready").navigationBarTitleDisplayMode(.inline)
    }

    private func create() async {
        busy = true; error = ""
        defer { busy = false }
        do {
            guard let made = try await flock.api.invite(name: name, ducks: Array(picked), control: control, supervised: supervised, hours: hours) else { error = "The dashboard sent no link. Try again."; return }
            withAnimation { link = made }
        } catch { self.error = error.localizedDescription }
    }
}

/// Black squares on white, one point each; the view scales them up sharp.
private enum InviteCode {
    static func image(_ text: String) -> UIImage? {
        let filter = CIFilter.qrCodeGenerator()
        filter.message = Data(text.utf8); filter.correctionLevel = "M"
        return filter.outputImage.flatMap { CIContext().createCGImage($0, from: $0.extent) }.map { UIImage(cgImage: $0) }
    }
}
