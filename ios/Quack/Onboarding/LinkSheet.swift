import QuackKit
import SwiftUI
import UniformTypeIdentifiers

/// Pairing without the camera: the link from Copy link on the dashboard.
struct LinkSheet: View {
    var found: (PairingLink) -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var text = ""
    @FocusState private var typing: Bool

    private var code: ScannedCode { ScannedCode(text) }
    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField("quack://pair?…", text: $text, axis: .vertical)
                        .lineLimit(2...5).font(.body.monospaced()).focused($typing)
                        .textInputAutocapitalization(.never).autocorrectionDisabled().keyboardType(.URL)
                        .accessibilityLabel("Pairing link")
                    PasteButton(payloadType: String.self) { found in if let one = found.first { Task { @MainActor in text = one } } }
                        .buttonBorderShape(.capsule).tint(Theme.green)
                } footer: {
                    Group {
                        if !text.isEmpty, let advice = code.advice { Label(advice, systemImage: "exclamationmark.triangle.fill").foregroundStyle(Theme.amberText) }
                        else { Text("On your dashboard, open **Settings → Phones**, choose **Pair a phone** and then **Copy link**. The link works once, within five minutes.") }
                    }
                    .font(.footnote)
                }
            }
            .navigationTitle("Pairing link").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel", systemImage: "xmark") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button("Pair") { pair() }.disabled(code.advice != nil) }
            }
            .onSubmit(pair)
        }
        .presentationDetents([.medium, .large])
    }
    private func pair() {
        guard case .link(let link) = code else { return }
        dismiss()
        found(link)
    }
}
