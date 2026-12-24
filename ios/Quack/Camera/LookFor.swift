import QuackKit
import SwiftUI

/// Opens `lookFor`, where the dashboard has a finder for typed words. In a menu, or as a button on the picture.
struct LookForButton: View {
    /// Without its readings is enough.
    var duck: Duck
    @Binding var looksFor: Bool
    var onPicture = false
    @Environment(AppModel.self) private var model
    var body: some View {
        if let found = duck.live.found {
            Button {
                // The sheet comes over the sticks.
                model.drive?.release()
                looksFor = true
            } label: {
                if onPicture {
                    Image(systemName: "magnifyingglass").font(.system(size: 17, weight: .semibold)).foregroundStyle(found.words.isEmpty ? AnyShapeStyle(.white) : AnyShapeStyle(Theme.green))
                        .frame(width: 44, height: 44).glassEffect(.regular, in: .circle).contentShape(.circle)
                } else {
                    Text("Look for…")
                    if !found.words.isEmpty { Text(found.words.joined(separator: ", ")) }
                    Image(systemName: "magnifyingglass")
                }
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Look for…").accessibilityValue(found.words.joined(separator: ", "))
        }
    }
}

extension View {
    /// Not inside a camera view: that is always dark, and the sheet would be too.
    func lookFor(_ id: String, isPresented: Binding<Bool>) -> some View { modifier(LookFor(id: id, isPresented: isPresented)) }
}
private struct LookFor: ViewModifier {
    var id: String
    @Binding var isPresented: Bool
    /// Kept outside the sheet: iOS makes its content anew to measure it, and that must not call the keyboard back.
    @State private var opens = true
    func body(content: Content) -> some View {
        content.sheet(isPresented: $isPresented) { opens = true } content: { LookForSheet(id: id, opens: $opens) }
            #if DEBUG
            // -lookFor YES opens it, for pictures.
            .task {
                guard UserDefaults.standard.bool(forKey: "lookFor") else { return }
                try? await Task.sleep(for: .seconds(1))
                isPresented = true
            }
            #endif
    }
}

/// Names the things to find in the camera picture. Low, so that the picture stays in sight above it.
private struct LookForSheet: View {
    var id: String
    @Binding var opens: Bool
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    @Environment(\.dismiss) private var dismiss
    @Environment(\.dynamicTypeSize) private var type
    /// What stands in the field, and what the duck looks for as far as this knows. The answer to a change comes before the
    /// duck's next state, so the state alone would empty the field for a moment.
    @State private var text = ""
    @State private var kept = ""
    @State private var height = 240.0
    @AppStorage(CameraSights.key) private var things = true
    @FocusState private var typing: Bool

    var body: some View {
        let now = flock.calm.duck(id)?.live.found?.words ?? []
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                HStack {
                    Text("Look for").font(.title3.bold()).fontDesign(.rounded).accessibilityAddTraits(.isHeader)
                    Spacer()
                    Button("Done") { dismiss() }.font(.body.weight(.semibold)).foregroundStyle(Theme.green).buttonStyle(.plain).frame(minWidth: 44, minHeight: 44).contentShape(.rect)
                }
                let line = type.isAccessibilitySize ? AnyLayout(VStackLayout(alignment: .leading, spacing: 8)) : AnyLayout(HStackLayout(spacing: 8))
                line {
                    TextField("Look for", text: $text, prompt: Text("Everything, or type: sock"))
                        .focused($typing).submitLabel(.search).autocorrectionDisabled().textInputAutocapitalization(.never)
                        .onSubmit { look(text) }
                        .accessibilityLabel("Look for")
                        .padding(.horizontal, 14).frame(minHeight: 44).background(Theme.base, in: .rect(cornerRadius: 14))
                    if text.trimmingCharacters(in: .whitespaces) != kept { Button("Look") { look(text) }.buttonStyle(.glassProminent) }
                    else if !kept.isEmpty { Button("Clear") { look("") }.buttonStyle(.glass).accessibilityHint("Back to everything") }
                }
                .font(.body)
                Finding(id: id)
                Text("Put a comma between things.").font(.footnote).foregroundStyle(Theme.sub)
                // This covers the Stop bar.
                StopButton().dynamicTypeSize(...DynamicTypeSize.xxLarge).frame(maxWidth: .infinity)
            }
            .foregroundStyle(Theme.ink)
            .padding(.horizontal, 20).padding(.top, 14).padding(.bottom, 10)
            .onGeometryChange(for: Double.self) { $0.size.height } action: { height = $0 }
        }
        .scrollBounceBehavior(.basedOnSize)
        .background(Theme.paper)
        .presentationDetents([.height(height)])
        // The picture stays bright once the keyboard is gone: its frames show what was found.
        .presentationBackgroundInteraction(.enabled)
        .onAppear {
            keep(now)
            if opens { opens = false; typing = now.isEmpty }
        }
        // Somebody else can change it too.
        .onChange(of: now) { keep(now) }
        .onChange(of: text) { if text.count > Found.longest { text = String(text.prefix(Found.longest)) } }
    }
    private func look(_ words: String) {
        typing = false
        // What it finds is worth nothing unseen.
        if !Found.words(in: words).isEmpty { things = true }
        model.attempt(quiet: true) {
            let found = try await flock.api.look(id, for: Found.words(in: words))
            text = kept; keep(found.words)
            return ""
        }
    }
    /// Leaves alone what is being typed.
    private func keep(_ words: [String]) {
        let new = words.joined(separator: ", ")
        if text == kept { text = new }
        kept = new
    }
    /// What it found, by itself, because it follows the duck.
    private struct Finding: View {
        var id: String
        @Environment(Flock.self) private var flock
        var body: some View {
            Text(flock.duck(id)?.live.found?.finding ?? "").font(.subheadline).foregroundStyle(Theme.sub).fixedSize(horizontal: false, vertical: true)
                .accessibilityAddTraits(.updatesFrequently)
        }
    }
}
