import SwiftUI

/// A question before something that cannot be taken back or that moves the duck: what will happen, in words.
struct Sure: Identifiable {
    let id = UUID()
    var symbol = "exclamationmark.triangle.fill"
    var title, text: String
    /// Something the person has to do first, such as holding the duck. The button waits until they say they did.
    var first: String?
    var button: String
    var danger = true
    var act: () -> Void
}

extension View {
    func sure(_ item: Binding<Sure?>) -> some View { sheet(item: item) { SureSheet(sure: $0) } }
}

private struct SureSheet: View {
    let sure: Sure
    @State private var ready = false
    @State private var height: CGFloat = 380
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        ScrollView {
            VStack(spacing: 18) {
                Image(systemName: sure.symbol).font(.system(size: 40)).foregroundStyle(sure.danger ? Theme.stop : Theme.green).padding(.top, 8).accessibilityHidden(true)
                Text(sure.title).font(.title2.bold()).fontDesign(.rounded).multilineTextAlignment(.center).accessibilityAddTraits(.isHeader)
                Text(sure.text).foregroundStyle(Theme.sub).multilineTextAlignment(.center)
                if let first = sure.first {
                    Toggle(first, isOn: $ready.animation(.snappy)).font(.body.weight(.medium)).tint(Theme.green)
                        .padding(16).background(Theme.base, in: .rect(cornerRadius: Theme.radius))
                }
                VStack(spacing: 10) {
                    Button(role: sure.danger ? .destructive : nil) { dismiss(); sure.act() } label: { Text(sure.button).font(.headline).frame(maxWidth: .infinity, minHeight: 34) }
                        .buttonStyle(.glassProminent).tint(sure.danger ? Theme.stop : Theme.green)
                        .disabled(sure.first != nil && !ready)
                    Button { dismiss() } label: { Text("Cancel").font(.headline).frame(maxWidth: .infinity, minHeight: 34) }.buttonStyle(.glass)
                }
                .controlSize(.large)
            }
            .padding(24)
            .onGeometryChange(for: CGFloat.self, of: \.size.height) { height = $0 }
        }
        .scrollBounceBehavior(.basedOnSize)
        .presentationDetents([.height(height), .large])
        .presentationDragIndicator(.visible)
        .haptic(.warning, trigger: sure.id)
    }
}
